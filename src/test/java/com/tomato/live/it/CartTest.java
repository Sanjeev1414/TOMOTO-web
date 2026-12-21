package com.tomato.live.it;

import com.tomato.live.testkit.Api;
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

/** Cart -> coupon -> checkout (place order) -> pay, the customer journey. */
class CartTest extends IntegrationTest {

    private String token;
    private List<String> menuA;   // item ids of restaurant A
    private List<String> menuB;

    @BeforeEach
    void customerAndRestaurants() {
        String phone = "9100000" + String.format("%03d", (int) (Math.random() * 1000));
        String otp = api.post("/api/auth/otp/request", null, Map.of("phone", phone)).text("dev_otp");
        token = api.post("/api/auth/otp/verify", null, Map.of("phone", phone, "otp", otp)).text("token");
        api.send("PUT", "/api/me/profile", token, Map.of("name", "Asha",
                "address", Map.of("line", "Flat 1, 2nd Cross", "area", "Indiranagar")), Map.of());
        JsonNode a = api.actors(0, 2, 0, 12.9719, 77.6412);
        menuA = menu(Api.actor(a.get("restaurants").get(0)).id());
        menuB = menu(Api.actor(a.get("restaurants").get(1)).id());
    }

    private List<String> menu(UUID restaurantId) {
        List<String> ids = new ArrayList<>();
        api.get("/api/restaurants/" + restaurantId, null).body().get("menu")
                .forEach(s -> s.get("items").forEach(i -> ids.add(i.get("id").asString())));
        return ids;
    }

    private Response set(String itemId, int qty, boolean replace) {
        return api.send("PUT", "/api/cart/items", token, Map.of("menu_item_id", itemId, "quantity", qty, "replace", replace), Map.of());
    }

    @Test
    void addChangeAndRemoveItems() {
        set(menuA.get(0), 2, false);                               // Masala Dosa 129 x2
        Response cart = set(menuA.get(1), 1, false);               // Paneer Butter Masala 219
        assertThat(cart.body().get("item_count").asInt()).isEqualTo(3);
        assertThat(cart.body().get("bill").get("subtotal").decimalValue()).isEqualByComparingTo("477");
        assertThat(cart.body().get("can_checkout").asBoolean()).isTrue();

        cart = set(menuA.get(0), 0, false);                        // remove dosa
        assertThat(cart.body().get("items")).hasSize(1);
        cart = set(menuA.get(1), 0, false);                        // last item -> empty cart
        assertThat(cart.body().get("item_count").asInt()).isZero();
    }

    @Test
    void oneRestaurantAtATime() {
        set(menuA.get(0), 1, false);
        Response other = set(menuB.get(0), 1, false);
        assertThat(other.status()).isEqualTo(409);
        assertThat(other.errorCode()).isEqualTo("CART_OTHER_RESTAURANT");
        Response replaced = set(menuB.get(0), 1, true);
        assertThat(replaced.body().get("items")).hasSize(1);
        assertThat(replaced.body().get("items").get(0).get("menu_item_id").asString()).isEqualTo(menuB.get(0));
    }

    @Test
    void couponsApplyOnlyWhenEligible() {
        set(menuA.get(0), 1, false);                               // 129 < 399
        Response flat = api.send("PUT", "/api/cart/coupon", token, Map.of("code", "flat75"), Map.of());
        assertThat(flat.status()).isEqualTo(409);
        assertThat(flat.errorCode()).isEqualTo("COUPON_NOT_APPLICABLE");
        assertThat(api.send("PUT", "/api/cart/coupon", token, Map.of("code", "NOPE"), Map.of()).errorCode())
                .isEqualTo("INVALID_COUPON");

        set(menuA.get(2), 2, false);                               // + pizza 249 x2 -> 627
        Response welcome = api.send("PUT", "/api/cart/coupon", token, Map.of("code", "WELCOME50"), Map.of());
        JsonNode bill = welcome.body().get("bill");
        assertThat(bill.get("discount").decimalValue()).isEqualByComparingTo("100");
        assertThat(bill.get("coupon").get("applied").asBoolean()).isTrue();
    }

    @Test
    void checkoutPlacesOneOrderEvenOnADoubleTap() throws Exception {
        set(menuA.get(2), 2, false);                               // 498
        api.send("PUT", "/api/cart/coupon", token, Map.of("code", "FLAT75"), Map.of());
        String total = api.get("/api/cart", token).body().get("bill").get("total").asString();

        CountDownLatch go = new CountDownLatch(1);
        List<Future<Response>> taps = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(5)) {
            for (int i = 0; i < 5; i++) {
                taps.add(pool.submit(() -> {
                    go.await();
                    return api.post("/api/cart/checkout", token, null, Map.of("Idempotency-Key", "tap-1"));
                }));
            }
            go.countDown();
            List<String> ids = new ArrayList<>();
            for (Future<Response> f : taps) {
                Response r = f.get();
                assertThat(r.status()).isIn(200, 201);
                ids.add(r.text("id"));
            }
            assertThat(ids).allMatch(ids.get(0)::equals);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM orders").query(Long.class).single()).isEqualTo(1);

        JsonNode placed = jdbc.sql("SELECT id FROM orders").query(String.class).list().stream()
                .map(id -> api.get("/api/orders/" + id, token).body()).findFirst().orElseThrow();
        assertThat(placed.get("status").asString()).isEqualTo("PLACED");
        assertThat(placed.get("total").decimalValue()).isEqualByComparingTo(total);
        assertThat(placed.get("discount").decimalValue()).isEqualByComparingTo("75");
        assertThat(placed.get("coupon_code").asString()).isEqualTo("FLAT75");
        assertThat(api.get("/api/cart", token).body().get("item_count").asInt()).isZero(); // cart emptied

        // The normal signed webhook pays the bill total.
        assertThat(api.pay(placed.get("id").asString(), placed.get("total").asString()).text("outcome")).isEqualTo("paid");
    }

    @Test
    void emptyCartCannotCheckoutAndOthersCannotUseTheCart() {
        Response empty = api.post("/api/cart/checkout", token, null, Map.of("Idempotency-Key", "k"));
        assertThat(empty.errorCode()).isEqualTo("CART_EMPTY");
        JsonNode a = api.actors(1, 0, 0, 12.97, 77.6);
        assertThat(api.get("/api/cart", Api.actor(a.get("riders").get(0)).token()).status()).isEqualTo(403);
    }
}
