package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Actor;
import com.tomato.live.testkit.Api.Response;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Dispatch behaviour, one scenario per test, against real Postgres and Redis. */
class DispatchTest extends IntegrationTest {

    private record World(Actor customer, Actor restaurant, List<Actor> riders) {
    }

    /** Eval actors are scattered randomly; put every rider within ~100 m of the restaurant so tests are deterministic. */
    private World world(int riders) {
        JsonNode a = api.actors(riders, 1, 1, 12.9716, 77.5946);
        List<Actor> rs = new ArrayList<>();
        a.get("riders").forEach(n -> rs.add(Api.actor(n)));
        Actor restaurant = Api.actor(a.get("restaurants").get(0));
        double[] at = jdbc.sql("SELECT lat, lng FROM users WHERE id = :id").param("id", restaurant.id())
                .query((r, n) -> new double[]{r.getDouble(1), r.getDouble(2)}).single();
        for (int i = 0; i < rs.size(); i++) {
            Actor r = rs.get(i);
            Api.require(api.post("/api/riders/" + r.id() + "/location", r.token(),
                    Map.of("lat", at[0] + (i + 1) * 10 / 111320d, "lng", at[1])), 202);
        }
        return new World(Api.actor(a.get("customers").get(0)), restaurant, rs);
    }

    private JsonNode offersOf(Actor rider) {
        return api.get("/api/riders/" + rider.id() + "/offers", rider.token()).body().get("offers");
    }

    /** Waits until some rider in the list has an offer; returns [rider index, offer json]. */
    private Object[] awaitOffer(List<Actor> riders, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            for (int i = 0; i < riders.size(); i++) {
                JsonNode offers = offersOf(riders.get(i));
                if (!offers.isEmpty()) {
                    return new Object[]{i, offers.get(0)};
                }
            }
            OrderFlowTest.sleep(100);
        }
        return null;
    }

    private int load(Actor rider) {
        return jdbc.sql("SELECT load FROM riders WHERE id = :id").param("id", rider.id()).query(Integer.class).single();
    }

    private Response accept(Actor rider, JsonNode offer) {
        return api.post("/api/riders/" + rider.id() + "/offers/" + offer.get("offer_id").asString() + "/accept", rider.token(), Map.of());
    }

    @Test
    void readyOrderIsOfferedToTheNearestRider() {
        World w = world(3);
        // Put rider 2 right at the restaurant, the others far away.
        var restaurantRow = jdbc.sql("SELECT lat, lng FROM users WHERE id = :id").param("id", w.restaurant().id())
                .query((rs, n) -> new double[]{rs.getDouble(1), rs.getDouble(2)}).single();
        for (int i = 0; i < 3; i++) {
            double north = i == 2 ? 10 : 2500;
            Actor r = w.riders().get(i);
            api.post("/api/riders/" + r.id() + "/location", r.token(),
                    Map.of("lat", restaurantRow[0] + north / 111320d, "lng", restaurantRow[1]));
        }
        api.readyOrder(w.customer(), w.restaurant());
        Object[] got = awaitOffer(w.riders(), Duration.ofSeconds(5));
        assertThat(got).isNotNull();
        assertThat(got[0]).isEqualTo(2);
        assertThat(load(w.riders().get(2))).isEqualTo(1); // a pending offer reserves a slot
    }

    @Test
    void fiftyParallelAcceptsOfOneOfferAssignOnce() throws Exception {
        World w = world(1);
        Actor rider = w.riders().get(0);
        String orderId = api.readyOrder(w.customer(), w.restaurant());
        JsonNode offer = (JsonNode) awaitOffer(w.riders(), Duration.ofSeconds(5))[1];

        CountDownLatch start = new CountDownLatch(1);
        List<Future<Response>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(50)) {
            for (int i = 0; i < 50; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return accept(rider, offer);
                }));
            }
            start.countDown();
            int firstTimeWins = 0;
            for (Future<Response> f : results) {
                Response r = f.get();
                assertThat(r.status()).isEqualTo(200);
                firstTimeWins += r.body().get("already_accepted").asBoolean() ? 0 : 1;
            }
            assertThat(firstTimeWins).isEqualTo(1);
        }
        assertThat(jdbc.sql("SELECT rider_id FROM orders WHERE id = :id").param("id", UUID.fromString(orderId))
                .query(UUID.class).single()).isEqualTo(rider.id());
        assertThat(load(rider)).isEqualTo(1);
    }

    @Test
    void acceptAfterTimeoutIs409() {
        tuning.setOfferTtlSeconds(2);
        World w = world(1);
        api.readyOrder(w.customer(), w.restaurant());
        JsonNode offer = (JsonNode) awaitOffer(w.riders(), Duration.ofSeconds(5))[1];
        OrderFlowTest.sleep(2500);
        Response late = accept(w.riders().get(0), offer);
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.errorCode()).isEqualTo("OFFER_EXPIRED");
    }

    @Test
    void noAnswerMovesTheOrderToTheNextRider() {
        tuning.setOfferTtlSeconds(2);
        World w = world(2);
        api.readyOrder(w.customer(), w.restaurant());
        Object[] first = awaitOffer(w.riders(), Duration.ofSeconds(5));
        int firstIndex = (int) first[0];
        Actor other = w.riders().get(1 - firstIndex);
        Object[] second = awaitOffer(List.of(other), Duration.ofSeconds(8));
        assertThat(second).as("second rider gets the offer after the first one times out").isNotNull();
        assertThat(offersOf(w.riders().get(firstIndex))).isEmpty();
        assertThat(load(w.riders().get(firstIndex))).isZero(); // slot given back on expiry
        assertThat(load(other)).isEqualTo(1);
    }

    @Test
    void cancelWhileOfferIsOpenFreesTheSlot() {
        World w = world(1);
        String orderId = api.readyOrder(w.customer(), w.restaurant());
        JsonNode offer = (JsonNode) awaitOffer(w.riders(), Duration.ofSeconds(5))[1];
        assertThat(load(w.riders().get(0))).isEqualTo(1);
        Api.require(api.setStatus(w.restaurant(), orderId, "CANCELLED"), 200);
        assertThat(load(w.riders().get(0))).isZero();
        assertThat(offersOf(w.riders().get(0))).isEmpty();
        assertThat(accept(w.riders().get(0), offer).status()).isEqualTo(409);
    }

    @Test
    void cancelAfterAcceptFreesTheSlotOnce() {
        World w = world(1);
        String orderId = api.readyOrder(w.customer(), w.restaurant());
        JsonNode offer = (JsonNode) awaitOffer(w.riders(), Duration.ofSeconds(5))[1];
        Api.require(accept(w.riders().get(0), offer), 200);
        Api.require(api.setStatus(w.restaurant(), orderId, "CANCELLED"), 200);
        assertThat(load(w.riders().get(0))).isZero();
    }

    @Test
    void riderAtCapacityGetsNoMoreOffers() {
        World w = world(1); // capacity 2
        for (int i = 0; i < 3; i++) {
            api.readyOrder(w.customer(), w.restaurant());
        }
        OrderFlowTest.sleep(1500);
        assertThat(offersOf(w.riders().get(0))).hasSize(2);
        assertThat(load(w.riders().get(0))).isEqualTo(2);
    }

    @Test
    void offlineRiderIsNotOffered() {
        World w = world(1);
        clock.advance(Duration.ofSeconds(61)); // the rider has been silent for 61 s
        api.readyOrder(w.customer(), w.restaurant());
        OrderFlowTest.sleep(1500);
        assertThat(offersOf(w.riders().get(0))).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM dispatch_decisions WHERE outcome = 'NO_RIDER_AVAILABLE'")
                .query(Long.class).single()).isPositive();
    }

    @Test
    void openJobsSurviveARestart() {
        World w = world(1);
        worker.stop();
        try {
            api.readyOrder(w.customer(), w.restaurant());
            OrderFlowTest.sleep(800);
            assertThat(offersOf(w.riders().get(0))).as("no worker, no offer").isEmpty();
            assertThat(jdbc.sql("SELECT count(*) FROM dispatch_jobs").query(Long.class).single()).isEqualTo(1);
        } finally {
            worker.start(); // loads open jobs from the table at startup
        }
        assertThat(awaitOffer(w.riders(), Duration.ofSeconds(5))).isNotNull();
    }

    @Test
    void decisionLogExplainsTheChoice() {
        World w = world(2);
        String orderId = api.readyOrder(w.customer(), w.restaurant());
        awaitOffer(w.riders(), Duration.ofSeconds(5));
        String admin = api.post("/api/auth/login", null, Map.of("email", "admin@tomato.local", "password", "test-admin-password"))
                .text("token");
        JsonNode decisions = api.get("/api/ops/decisions?order_id=" + orderId, admin).body().get("decisions");
        assertThat(decisions).isNotEmpty();
        JsonNode first = decisions.get(0);
        assertThat(first.get("outcome").asString()).isEqualTo("OFFERED");
        assertThat(first.path("detail").path("candidates")).hasSize(2);
        assertThat(first.path("detail").path("candidates").toString()).contains("chosen");
    }
}
