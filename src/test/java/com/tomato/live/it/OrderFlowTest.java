package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Actor;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class OrderFlowTest extends IntegrationTest {

    private Actor customer;
    private Actor otherCustomer;
    private Actor restaurant;
    private Actor otherRestaurant;
    private Actor rider;

    @BeforeEach
    void actors() {
        JsonNode a = api.actors(1, 2, 2, 12.97, 77.59);
        customer = Api.actor(a.get("customers").get(0));
        otherCustomer = Api.actor(a.get("customers").get(1));
        restaurant = Api.actor(a.get("restaurants").get(0));
        otherRestaurant = Api.actor(a.get("restaurants").get(1));
        rider = Api.actor(a.get("riders").get(0));
    }

    @Test
    void twentyParallelRequestsWithOneKeyCreateExactlyOneOrder() throws Exception {
        String key = "same-key-" + UUID.randomUUID();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Response>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(20)) {
            for (int i = 0; i < 20; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return api.createOrder(customer, restaurant.id(), key);
                }));
            }
            start.countDown();
            List<String> ids = new ArrayList<>();
            int created = 0;
            for (Future<Response> f : results) {
                Response r = f.get();
                assertThat(r.status()).isIn(200, 201);
                created += r.status() == 201 ? 1 : 0;
                ids.add(r.text("id"));
            }
            assertThat(created).isEqualTo(1);
            assertThat(ids).allMatch(ids.get(0)::equals);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM orders").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void sameKeyDifferentBodyIs409AndMissingKeyIs400() {
        Response first = api.createOrder(customer, restaurant.id(), "k-1");
        assertThat(first.status()).isEqualTo(201);
        assertThat(first.body().has("total")).isTrue();
        assertThat(first.text("status")).isEqualTo("PLACED");

        Response differentBody = api.createOrder(customer, otherRestaurant.id(), "k-1");
        assertThat(differentBody.status()).isEqualTo(409);
        assertThat(differentBody.errorCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED");

        Response noKey = api.post("/api/orders", customer.token(), Map.of("restaurant_id", restaurant.id().toString()));
        assertThat(noKey.status()).isEqualTo(400);

        // The same key is fine for a DIFFERENT customer: keys are per customer.
        assertThat(api.createOrder(otherCustomer, restaurant.id(), "k-1").status()).isEqualTo(201);
    }

    @Test
    void serverCalculatesTheTotalAndIgnoresClientPrices() {
        Response r = api.post("/api/orders", customer.token(), Map.of("restaurant_id", restaurant.id().toString(),
                        "items", List.of(Map.of("name", "Masala Dosa", "quantity", 2, "price", 1))),
                Map.of("Idempotency-Key", "price-test"));
        assertThat(r.body().get("total").decimalValue()).isEqualByComparingTo("258.00");
    }

    @Test
    void fullLegalJourney() {
        String orderId = api.readyOrder(customer, restaurant);
        assertThat(waitForOfferAndAccept()).isEqualTo(orderId);
        assertThat(api.setStatus(rider, orderId, "PICKED_UP").text("status")).isEqualTo("PICKED_UP");
        assertThat(api.setStatus(rider, orderId, "DELIVERED").text("status")).isEqualTo("DELIVERED");
        assertThat(jdbc.sql("SELECT load FROM riders WHERE id = :id").param("id", rider.id()).query(Integer.class).single())
                .isZero();
        List<String> events = jdbc.sql("SELECT to_status FROM order_events WHERE order_id = :o ORDER BY id")
                .param("o", UUID.fromString(orderId)).query(String.class).list();
        assertThat(events).containsSubsequence("PLACED", "PAID", "ACCEPTED", "READY", "RIDER_ASSIGNED", "PICKED_UP", "DELIVERED");
    }

    @Test
    void illegalTransitionsAre409() {
        String orderId = api.createOrder(customer, restaurant.id(), "k").text("id");
        Response skip = api.setStatus(restaurant, orderId, "READY");
        assertThat(skip.status()).isEqualTo(409);
        assertThat(skip.errorCode()).isEqualTo("ILLEGAL_TRANSITION");
        assertThat(api.setStatus(restaurant, orderId, "DELIVERED").status()).isEqualTo(409);
        assertThat(api.setStatus(restaurant, orderId, "PLACED").status()).isEqualTo(409);
        assertThat(api.setStatus(restaurant, orderId, "FLYING").status()).isEqualTo(400);
    }

    @Test
    void acceptNeedsPayment() {
        Response created = api.createOrder(customer, restaurant.id(), "k");
        String orderId = created.text("id");
        Response unpaid = api.setStatus(restaurant, orderId, "ACCEPTED");
        assertThat(unpaid.status()).isEqualTo(409);
        assertThat(unpaid.errorCode()).isEqualTo("PAYMENT_REQUIRED");
        api.pay(orderId, created.body().get("total").asString());
        assertThat(api.setStatus(restaurant, orderId, "ACCEPTED").status()).isEqualTo(200);
    }

    @Test
    void wrongRoleOrWrongOwnerIs403() {
        Response created = api.createOrder(customer, restaurant.id(), "k");
        String orderId = created.text("id");
        api.pay(orderId, created.body().get("total").asString());

        Response customerAccepts = api.setStatus(customer, orderId, "ACCEPTED");
        assertThat(customerAccepts.status()).isEqualTo(403);
        assertThat(customerAccepts.errorCode()).isEqualTo("ROLE_NOT_ALLOWED");

        assertThat(api.setStatus(otherRestaurant, orderId, "ACCEPTED").status()).isEqualTo(403);
        assertThat(api.get("/api/orders/" + orderId, otherCustomer.token()).status()).isEqualTo(403);
        assertThat(api.get("/api/orders/" + orderId, otherRestaurant.token()).status()).isEqualTo(403);
        assertThat(api.get("/api/orders/" + UUID.randomUUID(), customer.token()).status()).isEqualTo(404);

        api.setStatus(restaurant, orderId, "ACCEPTED");
        api.setStatus(restaurant, orderId, "READY");
        // A rider who was never assigned cannot pick it up.
        Response stranger = api.setStatus(rider, orderId, "PICKED_UP");
        assertThat(stranger.status()).isEqualTo(403);
    }

    @Test
    void cancellationRules() {
        // Customer may cancel while PLACED.
        String placed = api.createOrder(customer, restaurant.id(), "c1").text("id");
        assertThat(api.setStatus(customer, placed, "CANCELLED").status()).isEqualTo(200);

        // Customer may NOT cancel once ACCEPTED; the restaurant may.
        Response created = api.createOrder(customer, restaurant.id(), "c2");
        String accepted = created.text("id");
        api.pay(accepted, created.body().get("total").asString());
        api.setStatus(restaurant, accepted, "ACCEPTED");
        assertThat(api.setStatus(customer, accepted, "CANCELLED").status()).isEqualTo(403);
        assertThat(api.setStatus(restaurant, accepted, "CANCELLED").status()).isEqualTo(200);

        // Nobody cancels after PICKED_UP.
        String orderId = api.readyOrder(customer, restaurant);
        waitForOfferAndAccept();
        api.setStatus(rider, orderId, "PICKED_UP");
        assertThat(api.setStatus(restaurant, orderId, "CANCELLED").status()).isEqualTo(409);
    }

    private String waitForOfferAndAccept() {
        for (int i = 0; i < 50; i++) {
            JsonNode offers = api.get("/api/riders/" + rider.id() + "/offers", rider.token()).body().get("offers");
            if (offers != null && !offers.isEmpty()) {
                JsonNode offer = offers.get(0);
                Api.require(api.post("/api/riders/" + rider.id() + "/offers/" + offer.get("offer_id").asString() + "/accept",
                        rider.token(), Map.of()), 200);
                return offer.get("order_id").asString();
            }
            sleep(100);
        }
        throw new AssertionError("no offer arrived");
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
