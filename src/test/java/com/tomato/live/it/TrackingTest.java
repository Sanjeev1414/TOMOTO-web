package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Actor;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class TrackingTest extends IntegrationTest {

    private record Event(String name, JsonNode data) {
    }

    /** Opens GET /track and turns the SSE text stream into Event objects in a queue. */
    private BlockingQueue<Event> subscribe(String orderId, String token) throws Exception {
        BlockingQueue<Event> events = new LinkedBlockingQueue<>();
        HttpRequest req = HttpRequest.newBuilder(URI.create(api.base() + "/api/orders/" + orderId + "/track"))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "text/event-stream")
                .build();
        HttpResponse<Stream<String>> res = api.http().send(req, HttpResponse.BodyHandlers.ofLines());
        assertThat(res.statusCode()).isEqualTo(200);
        Thread.ofVirtual().start(() -> {
            String[] name = {null};
            res.body().forEach(line -> {
                if (line.startsWith("event:")) {
                    name[0] = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    events.add(new Event(name[0], json.readTree(line.substring(5).trim())));
                }
            });
        });
        return events;
    }

    private Event next(BlockingQueue<Event> q, String wantedName) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) {
            Event e = q.poll(200, TimeUnit.MILLISECONDS);
            if (e != null && e.name().equals(wantedName)) {
                return e;
            }
        }
        throw new AssertionError("no '" + wantedName + "' event");
    }

    @Test
    void snapshotFirstThenStatusAndLocationWithFallingEta() throws Exception {
        JsonNode a = api.actors(1, 1, 2, 12.9716, 77.5946);
        Actor customer = Api.actor(a.get("customers").get(0));
        Actor restaurant = Api.actor(a.get("restaurants").get(0));
        Actor rider = Api.actor(a.get("riders").get(0));
        String orderId = api.readyOrder(customer, restaurant);

        BlockingQueue<Event> stream = subscribe(orderId, customer.token());
        Event first = stream.poll(5, TimeUnit.SECONDS);
        assertThat(first).isNotNull();
        assertThat(first.name()).isEqualTo("snapshot");
        assertThat(first.data().get("status").asString()).isEqualTo("READY");
        assertThat(first.data().get("eta_note").asString()).contains("Estimate");

        // Rider accepts -> rider_assigned event
        JsonNode offer = null;
        for (int i = 0; i < 50 && offer == null; i++) {
            JsonNode offers = api.get("/api/riders/" + rider.id() + "/offers", rider.token()).body().get("offers");
            offer = offers.isEmpty() ? null : offers.get(0);
            OrderFlowTest.sleep(100);
        }
        assertThat(offer).isNotNull();
        Api.require(api.post("/api/riders/" + rider.id() + "/offers/" + offer.get("offer_id").asString() + "/accept",
                rider.token(), Map.of()), 200);
        assertThat(next(stream, "rider_assigned").data().get("rider_id").asString()).isEqualTo(rider.id().toString());

        Api.require(api.setStatus(rider, orderId, "PICKED_UP"), 200);
        assertThat(next(stream, "status").data().get("status").asString()).isEqualTo("PICKED_UP");

        // Rider moves towards the customer: ETA must fall.
        JsonNode drop = api.get("/api/orders/" + orderId, customer.token()).body().get("dropoff");
        double dLat = drop.get("lat").asDouble();
        double dLng = drop.get("lng").asDouble();
        api.post("/api/riders/" + rider.id() + "/location", rider.token(), Map.of("lat", dLat + 0.03, "lng", dLng));
        long farEta = next(stream, "location").data().get("eta_seconds").asLong();
        api.post("/api/riders/" + rider.id() + "/location", rider.token(), Map.of("lat", dLat + 0.005, "lng", dLng));
        Event closer = next(stream, "location");
        assertThat(closer.data().get("eta_seconds").asLong()).isLessThan(farEta);
        assertThat(closer.data().get("rider_location").get("lat").asDouble()).isEqualTo(dLat + 0.005);

        Api.require(api.setStatus(rider, orderId, "DELIVERED"), 200);
        assertThat(next(stream, "status").data().get("status").asString()).isEqualTo("DELIVERED");
    }

    @Test
    void anotherCustomerGets403() throws Exception {
        JsonNode a = api.actors(0, 1, 2, 12.9716, 77.5946);
        Actor owner = Api.actor(a.get("customers").get(0));
        Actor stranger = Api.actor(a.get("customers").get(1));
        String orderId = api.createOrder(owner, Api.actor(a.get("restaurants").get(0)).id(), "k").text("id");
        HttpRequest req = HttpRequest.newBuilder(URI.create(api.base() + "/api/orders/" + orderId + "/track"))
                .header("Authorization", "Bearer " + stranger.token())
                .header("Accept", "text/event-stream")
                .build();
        HttpResponse<String> res = api.http().send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(403);
        assertThat(json.readTree(res.body()).path("error").path("code").asString()).isEqualTo("FORBIDDEN");
    }

    @Test
    void tokenMayBePassedAsQueryParameterForBrowsers() throws Exception {
        JsonNode a = api.actors(0, 1, 1, 12.9716, 77.5946);
        Actor owner = Api.actor(a.get("customers").get(0));
        String orderId = api.createOrder(owner, Api.actor(a.get("restaurants").get(0)).id(), "k").text("id");
        HttpRequest req = HttpRequest.newBuilder(URI.create(api.base() + "/api/orders/" + orderId + "/track?access_token=" + owner.token()))
                .header("Accept", "text/event-stream").build();
        HttpResponse<Stream<String>> res = api.http().send(req, HttpResponse.BodyHandlers.ofLines());
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.body().filter(l -> l.startsWith("event:")).findFirst().orElse("")).contains("snapshot");
    }
}
