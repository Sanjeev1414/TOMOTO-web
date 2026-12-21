package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Admin dashboard API: admin only, and it reflects real orders. */
class AdminTest extends IntegrationTest {

    private String adminToken() {
        return api.post("/api/auth/login", null, Map.of("email", "admin@tomato.local", "password", "test-admin-password")).text("token");
    }

    @Test
    void adminSeesStatsOrdersAndOrderDetails() {
        JsonNode a = api.actors(1, 1, 1, 12.9719, 77.6412);
        String orderId = api.readyOrder(Api.actor(a.get("customers").get(0)), Api.actor(a.get("restaurants").get(0)));
        String admin = adminToken();

        JsonNode stats = api.get("/api/admin/stats?include_test=true", admin).body();
        assertThat(stats.get("today").get("orders_today").asLong()).isEqualTo(1);
        assertThat(stats.get("safety").get("ok").asBoolean()).isTrue();
        assertThat(stats.get("orders_per_hour")).isNotEmpty();

        JsonNode orders = api.get("/api/admin/orders?include_test=true&status=READY", admin).body().get("orders");
        assertThat(orders).hasSize(1);
        assertThat(api.get("/api/admin/orders?status=READY", admin).body().get("orders")).isEmpty(); // test actors hidden by default

        JsonNode detail = api.get("/api/admin/orders/" + orderId, admin).body();
        assertThat(detail.get("order").get("status").asString()).isEqualTo("READY");
        assertThat(detail.get("timeline")).isNotEmpty();
        assertThat(detail.get("payments")).hasSize(1);

        assertThat(api.get("/api/admin/riders?include_test=true", admin).body().get("riders")).hasSize(1);
        assertThat(api.get("/api/admin/restaurants?include_test=true", admin).body().get("restaurants")).hasSize(1);
        assertThat(api.get("/api/admin/customers?include_test=true", admin).body().get("customers")).hasSize(1);
        assertThat(api.get("/api/admin/payments", admin).body().get("payments")).hasSize(1);
    }

    @Test
    void nonAdminsAreRefused() {
        JsonNode a = api.actors(0, 0, 1, 12.97, 77.6);
        Response r = api.get("/api/admin/stats", Api.actor(a.get("customers").get(0)).token());
        assertThat(r.status()).isEqualTo(403);
        assertThat(api.get("/api/admin/orders", null).status()).isEqualTo(401);
        assertThat(api.get("/api/admin/orders?status=BOGUS", adminToken()).status()).isEqualTo(400);
    }
}
