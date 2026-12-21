package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Actor;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Step 12: public catalog + the demo / real rider separation. */
class CatalogTest extends IntegrationTest {

    private static final double LAT = 12.9719;
    private static final double LNG = 77.6412;

    /** Eval restaurants are hidden from the public catalog; this makes one "public" at a known spot. */
    private void makePublic(UUID restaurantId, double northM, String cuisine) {
        jdbc.sql("UPDATE users SET batch_id = NULL, lat = :lat, lng = :lng WHERE id = :id")
                .param("lat", LAT + northM / 111320d).param("lng", LNG).param("id", restaurantId).update();
        jdbc.sql("UPDATE restaurants SET cuisine = :c WHERE id = :id").param("c", cuisine).param("id", restaurantId).update();
    }

    private List<Actor> restaurants(int n) {
        JsonNode a = api.actors(0, n, 0, LAT, LNG);
        List<Actor> list = new ArrayList<>();
        a.get("restaurants").forEach(r -> list.add(Api.actor(r)));
        return list;
    }

    @Test
    void listIsPublicNearestFirstAndHidesTestActors() {
        List<Actor> rs = restaurants(3);
        makePublic(rs.get(0).id(), 2000, "Italian");
        makePublic(rs.get(1).id(), 300, "South Indian");
        // rs.get(2) stays a test actor (batch_id set): must not be listed

        Response r = api.get("/api/restaurants?lat=" + LAT + "&lng=" + LNG, null); // no token needed
        assertThat(r.status()).isEqualTo(200);
        JsonNode list = r.body().get("restaurants");
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("id").asString()).isEqualTo(rs.get(1).id().toString());
        assertThat(list.get(0).get("distance_m").asLong()).isBetween(250L, 350L);
        assertThat(list.get(1).get("id").asString()).isEqualTo(rs.get(0).id().toString());
        assertThat(list.get(0).get("delivery_minutes").asInt()).isLessThan(list.get(1).get("delivery_minutes").asInt());
    }

    @Test
    void cuisineAndVegFilters() {
        List<Actor> rs = restaurants(2);
        makePublic(rs.get(0).id(), 500, "Italian");
        makePublic(rs.get(1).id(), 800, "Chinese");
        jdbc.sql("UPDATE menu_items SET is_veg = false WHERE restaurant_id = :id AND name = 'Margherita Pizza'")
                .param("id", rs.get(0).id()).update();

        JsonNode chinese = api.get("/api/restaurants?cuisine=chinese", null).body().get("restaurants");
        assertThat(chinese).hasSize(1);
        assertThat(chinese.get(0).get("id").asString()).isEqualTo(rs.get(1).id().toString());

        JsonNode veg = api.get("/api/restaurants?veg_only=true", null).body().get("restaurants");
        assertThat(veg).hasSize(1);
        assertThat(veg.get(0).get("pure_veg").asBoolean()).isTrue();
    }

    @Test
    void detailGroupsTheMenuByCategoryAndHidesUnavailableItems() {
        Actor restaurant = restaurants(1).get(0);
        jdbc.sql("UPDATE menu_items SET available = false WHERE restaurant_id = :id AND name = 'Margherita Pizza'")
                .param("id", restaurant.id()).update();

        JsonNode detail = api.get("/api/restaurants/" + restaurant.id(), null).body();
        JsonNode menu = detail.get("menu");
        assertThat(menu.get(0).get("category").asString()).isEqualTo("Breakfast");
        assertThat(menu.get(0).get("items").get(0).get("name").asString()).isEqualTo("Masala Dosa");
        assertThat(menu.get(1).get("category").asString()).isEqualTo("Mains");
        assertThat(menu.get(1).get("items")).hasSize(1); // the pizza is unavailable
        assertThat(detail.get("restaurant").get("name").asString()).isNotBlank();
    }

    @Test
    void badInputAndUnknownIds() {
        assertThat(api.get("/api/restaurants/" + UUID.randomUUID(), null).status()).isEqualTo(404);
        assertThat(api.get("/api/restaurants?lat=123&lng=77", null).status()).isEqualTo(400);
        assertThat(api.get("/api/restaurants?limit=500", null).status()).isEqualTo(400);
    }

    @Test
    void demoRidersNeverTakeRealOrdersAndRealRidersNeverTakeDemoOrders() {
        JsonNode a = api.actors(2, 1, 1, LAT, LNG);
        Actor customer = Api.actor(a.get("customers").get(0));
        Actor restaurant = Api.actor(a.get("restaurants").get(0));
        Actor demoRider = Api.actor(a.get("riders").get(0));
        Actor realRider = Api.actor(a.get("riders").get(1));
        jdbc.sql("UPDATE riders SET is_demo = true WHERE id = :id").param("id", demoRider.id()).update();

        double[] at = jdbc.sql("SELECT lat, lng FROM users WHERE id = :id").param("id", restaurant.id())
                .query((rs, n) -> new double[]{rs.getDouble(1), rs.getDouble(2)}).single();
        // The demo rider is closer, so plain "nearest first" would pick it.
        api.post("/api/riders/" + demoRider.id() + "/location", demoRider.token(), Map.of("lat", at[0] + 0.0001, "lng", at[1]));
        api.post("/api/riders/" + realRider.id() + "/location", realRider.token(), Map.of("lat", at[0] + 0.005, "lng", at[1]));

        String realOrder = api.readyOrder(customer, restaurant);
        assertThat(offerFor(realRider)).isEqualTo(realOrder);
        assertThat(offersOf(demoRider)).isEmpty();

        jdbc.sql("UPDATE restaurants SET is_demo = true WHERE id = :id").param("id", restaurant.id()).update();
        String demoOrder = api.readyOrder(customer, restaurant);
        assertThat(offerFor(demoRider)).isEqualTo(demoOrder);
        assertThat(offersOf(realRider)).hasSize(1); // still only the real order
    }

    private JsonNode offersOf(Actor rider) {
        return api.get("/api/riders/" + rider.id() + "/offers", rider.token()).body().get("offers");
    }

    private String offerFor(Actor rider) {
        for (int i = 0; i < 50; i++) {
            JsonNode offers = offersOf(rider);
            if (!offers.isEmpty()) {
                return offers.get(offers.size() - 1).get("order_id").asString();
            }
            OrderFlowTest.sleep(100);
        }
        return null;
    }
}
