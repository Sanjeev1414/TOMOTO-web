package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Actor;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentWebhookTest extends IntegrationTest {

    private Actor restaurant;
    private String orderId;
    private String total;

    @BeforeEach
    void order() {
        JsonNode a = api.actors(0, 1, 1, 12.97, 77.59);
        restaurant = Api.actor(a.get("restaurants").get(0));
        Actor customer = Api.actor(a.get("customers").get(0));
        Response created = api.createOrder(customer, restaurant.id(), "k");
        orderId = created.text("id");
        total = created.body().get("total").asString();
    }

    private String event(String eventId, String amount) {
        return "{\"id\":\"" + eventId + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId
                + "\",\"amount\":" + amount + "}}";
    }

    private long now() {
        return Instant.now().getEpochSecond();
    }

    private boolean paid() {
        return jdbc.sql("SELECT paid FROM orders WHERE id = :id").param("id", UUID.fromString(orderId))
                .query(Boolean.class).single();
    }

    @Test
    void validSignatureMarksPaidButDoesNotMoveStatus() {
        String body = event("evt_ok", total);
        Response r = api.webhook(body, Api.signature(body, now(), Api.WEBHOOK_SECRET));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("outcome")).isEqualTo("paid");
        assertThat(paid()).isTrue();
        assertThat(jdbc.sql("SELECT status FROM orders WHERE id = :id").param("id", UUID.fromString(orderId))
                .query(String.class).single()).isEqualTo("PLACED");
    }

    @Test
    void forgedWebhooksAreRejected() {
        String body = event("evt_forged", total);
        assertThat(api.webhook(body, Api.signature(body, now(), "whsec_wrong")).status()).isEqualTo(401);

        String signedFor = event("evt_x", total);
        String changed = event("evt_x", "1.00");
        assertThat(api.webhook(changed, Api.signature(signedFor, now(), Api.WEBHOOK_SECRET)).status()).isEqualTo(401);

        assertThat(api.webhook(body, null).status()).isEqualTo(401);
        assertThat(api.webhook(body, "garbage").status()).isEqualTo(401);
        assertThat(paid()).isFalse();
    }

    @Test
    void oldTimestampIsRejectedAsReplay() {
        String body = event("evt_old", total);
        Response r = api.webhook(body, Api.signature(body, now() - 600, Api.WEBHOOK_SECRET));
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.errorCode()).isEqualTo("SIGNATURE_EXPIRED");
        assertThat(paid()).isFalse();
    }

    @Test
    void sameEventTenTimesInParallelIsProcessedOnce() throws Exception {
        String body = event("evt_dup", total);
        String sig = Api.signature(body, now(), Api.WEBHOOK_SECRET);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Response>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return api.webhook(body, sig);
                }));
            }
            start.countDown();
            int paidCount = 0;
            for (Future<Response> f : futures) {
                Response r = f.get();
                assertThat(r.status()).isEqualTo(200);
                paidCount += "paid".equals(r.text("outcome")) ? 1 : 0;
            }
            assertThat(paidCount).isEqualTo(1);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM payment_events").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM order_events WHERE to_status = 'PAID'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void wrongAmountNeverMarksPaid() {
        String body = event("evt_amount", "1.00");
        Response r = api.webhook(body, Api.signature(body, now(), Api.WEBHOOK_SECRET));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.errorCode()).isEqualTo("AMOUNT_MISMATCH");
        assertThat(paid()).isFalse();
    }

    @Test
    void unknownOrderIs404() {
        String body = "{\"id\":\"evt_u\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + UUID.randomUUID()
                + "\",\"amount\":10}}";
        assertThat(api.webhook(body, Api.signature(body, now(), Api.WEBHOOK_SECRET)).status()).isEqualTo(404);
    }

    @Test
    void acceptFailsBeforePaymentAndWorksAfter() {
        assertThat(api.setStatus(restaurant, orderId, "ACCEPTED").errorCode()).isEqualTo("PAYMENT_REQUIRED");
        String body = event("evt_then_accept", total);
        api.webhook(body, Api.signature(body, now(), Api.WEBHOOK_SECRET));
        assertThat(api.setStatus(restaurant, orderId, "ACCEPTED").status()).isEqualTo(200);
    }
}
