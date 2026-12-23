package com.tomato.live.dispatch;

import com.tomato.live.common.GeoPoint;
import com.tomato.live.common.PgArrays;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** SQL for the riders table: capacity and load (the slots a rider is using). */
@Repository
public class RiderRepository {

    public record RiderState(UUID id, int load, int capacity, UUID batchId) {
    }

    /** Two drop points closer than this count as "on the same route" for batching. */
    static final int BATCH_DROP_RADIUS_M = 1500;

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public RiderRepository(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insertAll(List<UUID> riderIds, int capacity, UUID batchId) {
        jdbcTemplate.batchUpdate("INSERT INTO riders (id, capacity, load, batch_id) VALUES (?, ?, 0, ?)",
                riderIds, 500, (ps, id) -> {
                    ps.setObject(1, id);
                    ps.setInt(2, capacity);
                    ps.setObject(3, batchId);
                });
    }

    /**
     * Picks and LOCKS the best free rider among the nearby ids (ids are sorted nearest first).
     * Hard rule: demo orders only go to demo riders, all other orders never go to demo riders.
     * Order of preference:
     * 1. same eval batch as the order (so leftover riders from older test runs do not get offers),
     * 2. riders who signed up in the app before the automated demo riders (only matters for demo orders;
     * every other rider has automated = false),
     * 3. bonus batching: rider already carrying a not-yet-picked-up order from the same restaurant
     * whose drop point is close to this order's drop point,
     * 4. distance (position in the ids array).
     * SKIP LOCKED: if another worker is locking a rider right now, skip it instead of waiting.
     */
    public Optional<UUID> lockBestAvailable(List<UUID> nearestFirst, UUID orderId, UUID batchId,
                                            UUID restaurantId, GeoPoint drop, boolean demoOrder) {
        if (nearestFirst.isEmpty()) {
            return Optional.empty();
        }
        String ids = PgArrays.uuidArray(nearestFirst);
        double metersPerDegLng = 111_320d * Math.cos(Math.toRadians(drop.lat()));
        return jdbc.sql("""
                        SELECT r.id FROM riders r
                        WHERE r.id = ANY(CAST(:ids AS uuid[]))
                          AND r.load < r.capacity
                          AND r.is_demo = :demoOrder
                          AND NOT EXISTS (SELECT 1 FROM offers f
                                          WHERE f.order_id = :orderId AND f.rider_id = r.id
                                            AND f.expires_at > now() - interval '2 minutes')
                        ORDER BY (r.batch_id IS NOT DISTINCT FROM CAST(:batchId AS uuid)) DESC,
                                 r.automated,
                                 EXISTS (SELECT 1 FROM orders o
                                         WHERE o.rider_id = r.id AND o.status = 'READY'
                                           AND o.restaurant_id = :restaurantId
                                           AND sqrt(power((o.drop_lat - :dropLat) * 111320, 2)
                                                  + power((o.drop_lng - :dropLng) * :mPerDegLng, 2)) < :batchRadius) DESC,
                                 array_position(CAST(:ids AS uuid[]), r.id)
                        LIMIT 1
                        FOR UPDATE OF r SKIP LOCKED""")
                .param("ids", ids)
                .param("orderId", orderId)
                .param("batchId", batchId)
                .param("restaurantId", restaurantId)
                .param("dropLat", drop.lat())
                .param("dropLng", drop.lng())
                .param("mPerDegLng", metersPerDegLng)
                .param("batchRadius", BATCH_DROP_RADIUS_M)
                .param("demoOrder", demoOrder)
                .query(UUID.class)
                .optional();
    }

    public void incrementLoad(UUID riderId) {
        jdbc.sql("UPDATE riders SET load = load + 1 WHERE id = :id").param("id", riderId).update();
    }

    /** Gives a slot back. The CHECK (load >= 0) would reject a double release. */
    public void decrementLoad(UUID riderId) {
        jdbc.sql("UPDATE riders SET load = load - 1 WHERE id = :id").param("id", riderId).update();
    }

    public Optional<RiderState> find(UUID riderId) {
        return jdbc.sql("SELECT id, load, capacity, batch_id FROM riders WHERE id = :id")
                .param("id", riderId)
                .query((rs, n) -> new RiderState(rs.getObject("id", UUID.class), rs.getInt("load"),
                        rs.getInt("capacity"), rs.getObject("batch_id", UUID.class)))
                .optional();
    }

    /** Non-locking read used only to explain decisions in the dispatch log. */
    public List<RiderState> snapshot(List<UUID> riderIds) {
        if (riderIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT id, load, capacity, batch_id FROM riders WHERE id = ANY(CAST(:ids AS uuid[]))")
                .param("ids", PgArrays.uuidArray(riderIds))
                .query((rs, n) -> new RiderState(rs.getObject("id", UUID.class), rs.getInt("load"),
                        rs.getInt("capacity"), rs.getObject("batch_id", UUID.class)))
                .list();
    }
}
