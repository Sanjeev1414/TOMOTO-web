package com.tomato.live.ops;

import com.tomato.live.common.PgArrays;
import com.tomato.live.dispatch.OfferRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read-only queries for ops: invariant checks and map data. */
@Repository
public class OpsRepository {

    public record OpenOrder(UUID id, String status, UUID riderId, double pickupLat, double pickupLng,
                            double dropLat, double dropLng) {
    }

    private final JdbcClient jdbc;

    public OpsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The safety rules, checked against the real data. All must be 0.
     * - double_assignments: an order with more than one accepted/completed offer
     * - rider_mismatch: orders.rider_id not backed by that rider's accepted offer
     * - capacity_violations: load outside 0..capacity
     * - load_mismatches: load != the rider's live (pending + accepted) offers
     * - over_capacity_riders: riders holding more open orders than their capacity
     */
    public Map<String, Long> invariants() {
        Map<String, Long> result = new LinkedHashMap<>();
        result.put("double_assignments", count("""
                SELECT count(*) FROM (SELECT order_id FROM offers WHERE status IN ('ACCEPTED', 'COMPLETED')
                                      GROUP BY order_id HAVING count(*) > 1) d"""));
        result.put("rider_mismatch", count("""
                SELECT count(*) FROM orders o WHERE o.rider_id IS NOT NULL AND NOT EXISTS (
                    SELECT 1 FROM offers f WHERE f.order_id = o.id AND f.rider_id = o.rider_id
                      AND f.status IN ('ACCEPTED', 'COMPLETED', 'CANCELLED'))"""));
        result.put("capacity_violations", count("SELECT count(*) FROM riders WHERE load < 0 OR load > capacity"));
        result.put("load_mismatches", count("""
                SELECT count(*) FROM riders r WHERE r.load <> (
                    SELECT count(*) FROM offers f WHERE f.rider_id = r.id AND f.status IN ('PENDING', 'ACCEPTED'))"""));
        result.put("over_capacity_riders", count("""
                SELECT count(*) FROM (SELECT o.rider_id FROM orders o JOIN riders r ON r.id = o.rider_id
                                      WHERE o.status IN ('READY', 'PICKED_UP')
                                      GROUP BY o.rider_id, r.capacity HAVING count(*) > r.capacity) x"""));
        return result;
    }

    public Map<String, Long> ordersByStatus() {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.sql("SELECT status, count(*) AS n FROM orders GROUP BY status ORDER BY status")
                .query((rs, n) -> Map.entry(rs.getString("status"), rs.getLong("n")))
                .list().forEach(e -> counts.put(e.getKey(), e.getValue()));
        return counts;
    }

    public List<OpenOrder> openOrders(int limit) {
        return jdbc.sql("""
                        SELECT id, status, rider_id, pickup_lat, pickup_lng, drop_lat, drop_lng FROM orders
                        WHERE status NOT IN ('DELIVERED', 'CANCELLED') ORDER BY created_at DESC LIMIT :n""")
                .param("n", limit)
                .query((rs, n) -> new OpenOrder(rs.getObject("id", UUID.class), rs.getString("status"),
                        rs.getObject("rider_id", UUID.class), rs.getDouble("pickup_lat"), rs.getDouble("pickup_lng"),
                        rs.getDouble("drop_lat"), rs.getDouble("drop_lng")))
                .list();
    }

    /** Offer stats for many orders in ONE grouped query (no N+1). */
    public Map<UUID, OfferRepository.OfferStats> offerStats(List<UUID> orderIds) {
        Map<UUID, OfferRepository.OfferStats> stats = new HashMap<>();
        if (orderIds.isEmpty()) {
            return stats;
        }
        jdbc.sql("""
                        SELECT order_id, count(*) FILTER (WHERE status = 'EXPIRED') AS expired,
                               count(*) FILTER (WHERE status = 'PENDING') > 0 AS pending
                        FROM offers WHERE order_id = ANY(CAST(:ids AS uuid[])) GROUP BY order_id""")
                .param("ids", PgArrays.uuidArray(orderIds))
                .query((rs, n) -> Map.entry(rs.getObject("order_id", UUID.class),
                        new OfferRepository.OfferStats(rs.getInt("expired"), rs.getBoolean("pending"))))
                .list().forEach(e -> stats.put(e.getKey(), e.getValue()));
        return stats;
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
