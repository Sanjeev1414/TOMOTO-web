package com.tomato.live.it;

import com.tomato.live.demo.DemoAutomation;
import com.tomato.live.demo.DemoRepository;
import com.tomato.live.dispatch.OfferService;
import com.tomato.live.location.LocationService;
import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.order.OrderService;
import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole customer journey: OTP -> profile -> cart -> place order -> Pay -> demo kitchen and rider
 * -> DELIVERED. The automation is driven tick by tick with the test clock moved forward, so the
 * "minutes" of cooking and riding take a few seconds of test time.
 */
class DemoJourneyTest extends IntegrationTest {

    @Autowired DemoRepository demoRepository;
    @Autowired OrderService orderService;
    @Autowired OfferService offerService;
    @Autowired LocationService locationService;
    @Autowired RiderLocationStore store;

    @Test
    void placePayAndWatchTheDemoDeliverIt() throws Exception {
        // A demo restaurant and a demo rider (the seeded demo world is truncated in tests, so make one).
        JsonNode a = api.actors(1, 1, 0, 12.9719, 77.6412);
        UUID restaurant = Api.actor(a.get("restaurants").get(0)).id();
        UUID rider = Api.actor(a.get("riders").get(0)).id();
        jdbc.sql("UPDATE restaurants SET is_demo = true WHERE id = :id").param("id", restaurant).update();
        jdbc.sql("UPDATE riders SET is_demo = true, automated = true WHERE id = :id").param("id", rider).update();
        jdbc.sql("UPDATE users SET batch_id = NULL WHERE id IN (:r, :d)").param("r", restaurant).param("d", rider).update();

        String token = customerWithProfile();
        String item = api.get("/api/restaurants/" + restaurant, null).body().get("menu").get(0).get("items").get(0).get("id").asString();
        api.send("PUT", "/api/cart/items", token, Map.of("menu_item_id", item, "quantity", 2), Map.of());
        Response placed = api.post("/api/cart/checkout", token, null, Map.of("Idempotency-Key", "journey"));
        assertThat(placed.status()).isEqualTo(201);
        String orderId = placed.text("id");

        Response paid = api.post("/api/payments/mock/" + orderId + "/pay", token, null);
        assertThat(paid.text("outcome")).isEqualTo("paid");
        assertThat(api.post("/api/payments/mock/" + orderId + "/pay", token, null).errorCode()).isEqualTo("ALREADY_PAID");

        DemoAutomation automation = new DemoAutomation(true, demoRepository, orderService, offerService,
                locationService, store, clock);
        automation.wake();
        List<String> seen = new ArrayList<>(List.of(api.get("/api/orders/" + orderId, token).text("status")));
        for (int i = 0; i < 400 && !seen.contains("DELIVERED"); i++) {
            clock.advance(Duration.ofSeconds(5));
            automation.tick();
            String status = api.get("/api/orders/" + orderId, token).text("status");
            if (seen.isEmpty() || !seen.get(seen.size() - 1).equals(status)) {
                seen.add(status);
            }
            Thread.sleep(30);
        }
        assertThat(seen).containsSubsequence("PLACED", "ACCEPTED", "READY", "PICKED_UP", "DELIVERED");

        JsonNode mine = api.get("/api/orders/mine", token).body().get("orders");
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).get("status").asString()).isEqualTo("DELIVERED");
        assertThat(mine.get(0).get("item_summary").asString()).contains("2 x");
        assertThat(api.get("/api/ops/invariants", null).body().get("ok").asBoolean()).isTrue();
    }

    @Test
    void onlyTheOwnerCanPay() {
        String owner = customerWithProfile();
        String stranger = customerWithProfile();
        JsonNode a = api.actors(0, 1, 0, 12.9719, 77.6412);
        UUID restaurant = Api.actor(a.get("restaurants").get(0)).id();
        String item = api.get("/api/restaurants/" + restaurant, null).body().get("menu").get(0).get("items").get(0).get("id").asString();
        api.send("PUT", "/api/cart/items", owner, Map.of("menu_item_id", item, "quantity", 1), Map.of());
        String orderId = api.post("/api/cart/checkout", owner, null, Map.of("Idempotency-Key", "k")).text("id");
        assertThat(api.post("/api/payments/mock/" + orderId + "/pay", stranger, null).status()).isEqualTo(404);
    }

    private String customerWithProfile() {
        String phone = "93" + String.format("%08d", (long) (Math.random() * 1e8));
        String otp = api.post("/api/auth/otp/request", null, Map.of("phone", phone)).text("dev_otp");
        String token = api.post("/api/auth/otp/verify", null, Map.of("phone", phone, "otp", otp)).text("token");
        api.send("PUT", "/api/me/profile", token, Map.of("name", "Ravi",
                "address", Map.of("line", "Flat 2, 1st Cross", "area", "Indiranagar")), Map.of());
        return token;
    }
}
