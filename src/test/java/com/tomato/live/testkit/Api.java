package com.tomato.live.testkit;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** A tiny HTTP client for tests: real requests to the running app, JSON in and out. */
public class Api {

    public static final String WEBHOOK_SECRET = "whsec_aiopen_r2_test";

    public record Response(int status, JsonNode body, Map<String, String> headers) {
        public String text(String field) {
            JsonNode node = body.get(field);
            return node == null || node.isNull() ? null : node.asString();
        }

        public String errorCode() {
            return body.path("error").path("code").asString();
        }
    }

    /** Actors from POST /api/eval/actors. */
    public record Actor(UUID id, String token) {
    }

    private final String base;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public Api(String base, ObjectMapper json) {
        this.base = base;
        this.json = json;
    }

    public String base() {
        return base;
    }

    public HttpClient http() {
        return http;
    }

    public Response get(String path, String token) {
        return send("GET", path, token, null, Map.of());
    }

    public Response post(String path, String token, Object body) {
        return send("POST", path, token, body, Map.of());
    }

    public Response post(String path, String token, Object body, Map<String, String> headers) {
        return send("POST", path, token, body, headers);
    }

    public Response send(String method, String path, String token, Object body, Map<String, String> headers) {
        try {
            String raw = body == null ? null : body instanceof String s ? s : json.writeValueAsString(body);
            HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(base + path))
                    .timeout(Duration.ofSeconds(30))
                    .method(method, raw == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(raw, StandardCharsets.UTF_8))
                    .header("Content-Type", "application/json");
            if (token != null) {
                req.header("Authorization", "Bearer " + token);
            }
            headers.forEach(req::header);
            HttpResponse<String> res = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode node = res.body() == null || res.body().isBlank() ? json.createObjectNode() : json.readTree(res.body());
            Map<String, String> h = new LinkedHashMap<>();
            res.headers().map().forEach((k, v) -> h.put(k.toLowerCase(), String.join(",", v)));
            return new Response(res.statusCode(), node, h);
        } catch (Exception e) {
            throw new IllegalStateException(method + " " + path + " failed", e);
        }
    }

    // ---- helpers for common flows ----

    public JsonNode actors(int riders, int restaurants, int customers, double lat, double lng) {
        Response r = post("/api/eval/actors", null, Map.of("riders", riders, "restaurants", restaurants,
                "customers", customers, "near", Map.of("lat", lat, "lng", lng), "rider_capacity", 2));
        if (r.status() != 201) {
            throw new IllegalStateException("eval actors failed: " + r.status() + " " + r.body());
        }
        return r.body();
    }

    public static Actor actor(JsonNode node) {
        return new Actor(UUID.fromString(node.get("id").asString()), node.get("token").asString());
    }

    public Response createOrder(Actor customer, UUID restaurantId, String key) {
        return post("/api/orders", customer.token(),
                Map.of("restaurant_id", restaurantId.toString(), "items", java.util.List.of(Map.of("name", "Masala Dosa", "quantity", 1))),
                Map.of("Idempotency-Key", key));
    }

    public Response setStatus(Actor actor, String orderId, String status) {
        return post("/api/orders/" + orderId + "/status", actor.token(), Map.of("status", status));
    }

    public Response pay(String orderId, String amount) {
        String body = "{\"id\":\"evt_" + UUID.randomUUID() + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                + orderId + "\",\"amount\":" + amount + "}}";
        return webhook(body, signature(body, Instant.now().getEpochSecond(), WEBHOOK_SECRET));
    }

    public Response webhook(String rawBody, String signatureHeader) {
        Map<String, String> headers = signatureHeader == null ? Map.of() : Map.of("X-Signature", signatureHeader);
        return post("/api/payments/webhook", null, rawBody, headers);
    }

    public static String signature(String rawBody, long t, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] sig = mac.doFinal((t + "." + rawBody).getBytes(StandardCharsets.UTF_8));
            return "t=" + t + ",v1=" + HexFormat.of().formatHex(sig);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** PLACED -> paid -> ACCEPTED -> READY. Returns the order id. */
    public String readyOrder(Actor customer, Actor restaurant) {
        Response created = createOrder(customer, restaurant.id(), UUID.randomUUID().toString());
        String orderId = created.text("id");
        require(pay(orderId, created.body().get("total").asString()), 200);
        require(setStatus(restaurant, orderId, "ACCEPTED"), 200);
        require(setStatus(restaurant, orderId, "READY"), 200);
        return orderId;
    }

    public static Response require(Response r, int status) {
        if (r.status() != status) {
            throw new IllegalStateException("expected " + status + " but got " + r.status() + ": " + r.body());
        }
        return r;
    }
}
