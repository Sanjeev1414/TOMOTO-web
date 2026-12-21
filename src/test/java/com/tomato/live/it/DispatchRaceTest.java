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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * G1: the graders' scenario. 100 riders (capacity 2), 300 orders, 8 dispatch workers, all over HTTP.
 * Riders poll and accept in parallel (and double-tap accept), 10% ignore offers so they expire and move on.
 * Afterwards: every order delivered exactly once, no order with two riders, no rider over capacity,
 * and every rider's load equals their real live offers.
 */
class DispatchRaceTest extends IntegrationTest {

    private static final int RIDERS = 100;
    private static final int ORDERS = 300;

    @Test
    void threeHundredOrdersHundredRidersNoDoubleAssignment() throws Exception {
        tuning.setOfferTtlSeconds(3); // ignored offers expire quickly so the test stays short
        JsonNode a = api.actors(RIDERS, 10, 50, 12.9716, 77.5946);
        List<Actor> riders = new ArrayList<>();
        a.get("riders").forEach(n -> riders.add(Api.actor(n)));
        List<Actor> restaurants = new ArrayList<>();
        a.get("restaurants").forEach(n -> restaurants.add(Api.actor(n)));
        List<Actor> customers = new ArrayList<>();
        a.get("customers").forEach(n -> customers.add(Api.actor(n)));

        Map<String, Set<UUID>> winnersByOrder = new ConcurrentHashMap<>();
        AtomicInteger delivered = new AtomicInteger();
        long deadline = System.currentTimeMillis() + 120_000;

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            // Riders: 10 of them never answer; the rest accept (twice, in parallel) and deliver.
            List<Future<?>> riderLoops = new ArrayList<>();
            for (int i = 0; i < RIDERS; i++) {
                Actor rider = riders.get(i);
                boolean ignoresOffers = i < 10;
                riderLoops.add(pool.submit(() -> riderLoop(rider, ignoresOffers, pool, winnersByOrder, delivered, deadline)));
            }
            // Orders: placed, paid, accepted and made READY, 32 flows in parallel at any moment.
            List<Future<?>> orderFlows = new ArrayList<>();
            try (ExecutorService orderPool = Executors.newFixedThreadPool(32)) {
                for (int i = 0; i < ORDERS; i++) {
                    Actor customer = customers.get(i % customers.size());
                    Actor restaurant = restaurants.get(i % restaurants.size());
                    orderFlows.add(orderPool.submit(() -> api.readyOrder(customer, restaurant)));
                }
                for (Future<?> f : orderFlows) {
                    f.get();
                }
            }
            for (Future<?> f : riderLoops) {
                f.get();
            }
        }

        assertThat(delivered.get()).as("all orders delivered").isEqualTo(ORDERS);
        assertThat(winnersByOrder).hasSize(ORDERS);
        assertThat(winnersByOrder.values()).as("no order accepted by two riders").allMatch(s -> s.size() == 1);

        JsonNode inv = api.get("/api/ops/invariants", null).body();
        assertThat(inv.get("ok").asBoolean()).as(inv.toString()).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM riders WHERE load <> 0").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM orders WHERE status = 'DELIVERED'").query(Long.class).single())
                .isEqualTo(ORDERS);
    }

    private void riderLoop(Actor rider, boolean ignoresOffers, ExecutorService pool, Map<String, Set<UUID>> winners,
                           AtomicInteger delivered, long deadline) {
        while (delivered.get() < ORDERS && System.currentTimeMillis() < deadline) {
            JsonNode offers = api.get("/api/riders/" + rider.id() + "/offers", rider.token()).body().get("offers");
            for (JsonNode offer : offers) {
                if (ignoresOffers) {
                    continue;
                }
                String orderId = offer.get("order_id").asString();
                String path = "/api/riders/" + rider.id() + "/offers/" + offer.get("offer_id").asString() + "/accept";
                try {
                    // Double tap: two accepts of the same offer at the same moment.
                    Future<Response> second = pool.submit(() -> api.post(path, rider.token(), Map.of()));
                    Response first = api.post(path, rider.token(), Map.of());
                    Response other = second.get();
                    if (first.status() == 200 || other.status() == 200) {
                        winners.computeIfAbsent(orderId, k -> ConcurrentHashMap.newKeySet()).add(rider.id());
                        Api.require(api.post("/api/orders/" + orderId + "/status", rider.token(), Map.of("status", "PICKED_UP")), 200);
                        Api.require(api.post("/api/orders/" + orderId + "/status", rider.token(), Map.of("status", "DELIVERED")), 200);
                        delivered.incrementAndGet();
                    }
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
            OrderFlowTest.sleep(50 + ThreadLocalRandom.current().nextInt(100));
        }
    }
}
