package com.tomato.live.it;

import com.tomato.live.testkit.Api;
import com.tomato.live.testkit.Api.Actor;
import com.tomato.live.testkit.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shows WHY the locks and the unique index exist.
 * Part 1: naive "check, then act" lets two workers both assign the same order (the race).
 * Part 2: the real schema refuses the second live offer for the same order, whatever Java does.
 * A barrier makes both threads pass the check before either acts, so the race happens every run.
 */
class NaiveDoubleAssignmentTest extends IntegrationTest {

    @Test
    void naiveCheckThenActAssignsOneOrderToTwoRiders() throws Exception {
        Setup s = setup();
        CyclicBarrier bothChecked = new CyclicBarrier(2);
        Callable<Boolean> naiveWorker1 = () -> naiveAssign(s.orderId, s.riderA, bothChecked);
        Callable<Boolean> naiveWorker2 = () -> naiveAssign(s.orderId, s.riderB, bothChecked);
        List<Boolean> results = runTogether(naiveWorker1, naiveWorker2);
        // Both workers believe they assigned the order: a double assignment.
        assertThat(results).containsExactly(true, true);
    }

    @Test
    void uniqueIndexRefusesASecondLiveOfferForTheSameOrder() throws Exception {
        Setup s = setup();
        CyclicBarrier together = new CyclicBarrier(2);
        List<Boolean> results = runTogether(
                () -> insertOffer(s.orderId, s.riderA, together),
                () -> insertOffer(s.orderId, s.riderB, together));
        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertThat(jdbc.sql("SELECT count(*) FROM offers WHERE order_id = :o").param("o", s.orderId)
                .query(Long.class).single()).isEqualTo(1);
    }

    /** NAIVE on purpose: read "unassigned", then write. No lock. */
    private boolean naiveAssign(UUID orderId, UUID riderId, CyclicBarrier barrier) throws Exception {
        UUID current = jdbc.sql("SELECT rider_id FROM orders WHERE id = :id").param("id", orderId)
                .query(UUID.class).optional().orElse(null);
        barrier.await(); // both workers have now seen "no rider yet"
        if (current != null) {
            return false;
        }
        jdbc.sql("UPDATE orders SET rider_id = :r WHERE id = :id").param("r", riderId).param("id", orderId).update();
        return true;
    }

    private boolean insertOffer(UUID orderId, UUID riderId, CyclicBarrier barrier) throws Exception {
        barrier.await();
        try {
            jdbc.sql("""
                            INSERT INTO offers (id, order_id, rider_id, status, expires_at)
                            VALUES (:id, :o, :r, 'PENDING', now() + interval '30 seconds')""")
                    .param("id", UUID.randomUUID()).param("o", orderId).param("r", riderId).update();
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    private record Setup(UUID orderId, UUID riderA, UUID riderB) {
    }

    /** An order that is NOT ready, so the real dispatch worker stays out of this experiment. */
    private Setup setup() {
        JsonNode a = api.actors(2, 1, 1, 12.97, 77.59);
        Actor customer = Api.actor(a.get("customers").get(0));
        Actor restaurant = Api.actor(a.get("restaurants").get(0));
        String orderId = api.createOrder(customer, restaurant.id(), "naive").text("id");
        return new Setup(UUID.fromString(orderId), Api.actor(a.get("riders").get(0)).id(),
                Api.actor(a.get("riders").get(1)).id());
    }

    @SafeVarargs
    private static List<Boolean> runTogether(Callable<Boolean>... tasks) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(tasks.length)) {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (Callable<Boolean> t : tasks) {
                futures.add(pool.submit(t));
            }
            List<Boolean> results = new ArrayList<>();
            for (Future<Boolean> f : futures) {
                results.add(f.get());
            }
            return results;
        }
    }
}
