package com.tomato.live.demo;

import com.tomato.live.common.GeoPoint;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only queries for the demo automation. Only ever touches rows with is_demo = true. */
@Repository
public class DemoRepository {

    public record DemoOrder(UUID id, UUID restaurantId, UUID riderId, String status, boolean paid, Instant paidAt,
                            Instant acceptedAt, GeoPoint pickup, GeoPoint drop) {
    }

    public record DemoRider(UUID id, GeoPoint home) {
    }

    public record PendingOffer(UUID offerId, UUID riderId, Instant createdAt) {
    }

    private final JdbcClient jdbc;

    public DemoRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Open demo orders: uses the partial index orders_open. */
    public List<DemoOrder> openDemoOrders() {
        return jdbc.sql("""
                        SELECT id, restaurant_id, rider_id, status, paid, paid_at, accepted_at,
                               pickup_lat, pickup_lng, drop_lat, drop_lng
                        FROM orders WHERE is_demo AND status NOT IN ('DELIVERED', 'CANCELLED')""")
                .query((rs, n) -> new DemoOrder(rs.getObject("id", UUID.class), rs.getObject("restaurant_id", UUID.class),
                        rs.getObject("rider_id", UUID.class), rs.getString("status"), rs.getBoolean("paid"),
                        toInstant(rs.getTimestamp("paid_at")), toInstant(rs.getTimestamp("accepted_at")),
                        new GeoPoint(rs.getDouble("pickup_lat"), rs.getDouble("pickup_lng")),
                        new GeoPoint(rs.getDouble("drop_lat"), rs.getDouble("drop_lng"))))
                .list();
    }

    public List<DemoRider> demoRiders() {
        return jdbc.sql("SELECT u.id, u.lat, u.lng FROM riders r JOIN users u ON u.id = r.id WHERE r.is_demo AND r.automated")
                .query((rs, n) -> new DemoRider(rs.getObject("id", UUID.class), new GeoPoint(rs.getDouble("lat"), rs.getDouble("lng"))))
                .list();
    }

    public List<PendingOffer> pendingDemoOffers() {
        return jdbc.sql("""
                        SELECT f.id, f.rider_id, f.created_at FROM offers f JOIN riders r ON r.id = f.rider_id
                        WHERE r.is_demo AND r.automated AND f.status = 'PENDING' AND f.expires_at > clock_timestamp()""")
                .query((rs, n) -> new PendingOffer(rs.getObject("id", UUID.class), rs.getObject("rider_id", UUID.class),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public boolean anyOpenDemoOrder() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM orders WHERE is_demo AND status NOT IN ('DELIVERED', 'CANCELLED'))")
                .query(Boolean.class).single();
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
