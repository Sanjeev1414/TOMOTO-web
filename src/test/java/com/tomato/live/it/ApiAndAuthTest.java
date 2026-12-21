package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ApiAndAuthTest extends IntegrationTest {

    @Test
    void unknownUrlUsesTheErrorFormat() {
        Response r = api.get("/definitely/not/here", null);
        assertThat(r.status()).isEqualTo(404);
        assertErrorShape(r, "NOT_FOUND");
    }

    @Test
    void missingAndBadTokensAre401InOurFormat() {
        Response none = api.get("/api/orders/" + UUID.randomUUID(), null);
        assertThat(none.status()).isEqualTo(401);
        assertErrorShape(none, "UNAUTHORIZED");

        Response bad = api.get("/api/orders/" + UUID.randomUUID(), "not.a.jwt");
        assertThat(bad.status()).isEqualTo(401);
        assertErrorShape(bad, "INVALID_TOKEN");
    }

    @Test
    void wrongRoleIs403InOurFormat() {
        JsonNode actors = api.actors(0, 1, 0, 12.97, 77.59);
        Api.Actor restaurant = Api.actor(actors.get("restaurants").get(0));
        Response r = api.post("/api/orders", restaurant.token(), Map.of("restaurant_id", restaurant.id().toString()),
                Map.of("Idempotency-Key", "k1"));
        assertThat(r.status()).isEqualTo(403);
        assertErrorShape(r, "FORBIDDEN");
    }

    @Test
    void healthAndDocsArePublic() {
        assertThat(api.get("/health", null).text("status")).isEqualTo("ok");
        assertThat(api.get("/v3/api-docs", null).status()).isEqualTo(200);
    }

    @Test
    void registerLoginAndAdminLogin() {
        Response reg = api.post("/api/auth/register", null, Map.of("email", "Asha@Example.com", "password", "secret-123",
                "name", "Asha", "role", "customer"));
        assertThat(reg.status()).isEqualTo(201);
        assertThat(reg.text("role")).isEqualTo("customer");

        Response dup = api.post("/api/auth/register", null, Map.of("email", "asha@example.com", "password", "secret-123",
                "name", "Asha", "role", "customer"));
        assertThat(dup.status()).isEqualTo(409);

        Response ok = api.post("/api/auth/login", null, Map.of("email", "asha@example.com", "password", "secret-123"));
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.text("token")).isNotBlank();

        Response wrong = api.post("/api/auth/login", null, Map.of("email", "asha@example.com", "password", "wrong-pass"));
        assertThat(wrong.status()).isEqualTo(401);
        assertThat(wrong.errorCode()).isEqualTo("INVALID_CREDENTIALS");

        Response admin = api.post("/api/auth/login", null, Map.of("email", "admin@tomato.local", "password", "test-admin-password"));
        assertThat(admin.text("role")).isEqualTo("admin");
        assertThat(api.get("/api/ops/delays", admin.text("token")).status()).isEqualTo(200);
        assertThat(api.get("/api/ops/delays", ok.text("token")).status()).isEqualTo(403);
    }

    @Test
    void adminCannotRegisterThroughTheApi() {
        Response r = api.post("/api/auth/register", null, Map.of("email", "x@y.z", "password", "secret-123",
                "name", "X", "role", "admin"));
        assertThat(r.status()).isEqualTo(400);
        assertErrorShape(r, "VALIDATION_ERROR");
        assertThat(r.body().path("error").path("details").path("fields").has("role")).isTrue();
    }

    @Test
    void evalActorsMatchTheGradersContract() {
        JsonNode body = api.actors(3, 2, 4, 12.97, 77.59);
        assertThat(body.get("riders")).hasSize(3);
        assertThat(body.get("riders").get(0).has("id")).isTrue();
        assertThat(body.get("riders").get(0).has("token")).isTrue();
        assertThat(body.get("riders").get(0).get("capacity").asInt()).isEqualTo(2);
        assertThat(body.get("restaurants")).hasSize(2);
        assertThat(body.get("customers")).hasSize(4);
        Long riderRows = jdbc.sql("SELECT count(*) FROM riders").query(Long.class).single();
        assertThat(riderRows).isEqualTo(3);
        assertThat(redis.opsForZSet().zCard("riders:seen")).isEqualTo(3); // eval riders start online
    }

    private static void assertErrorShape(Response r, String code) {
        JsonNode error = r.body().get("error");
        assertThat(error).as("error object").isNotNull();
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(error.get("message").asString()).isNotBlank();
        assertThat(error.has("details")).isTrue();
        assertThat(error.get("request_id").asString()).isNotBlank();
    }
}
