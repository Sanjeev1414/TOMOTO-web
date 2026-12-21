package com.tomato.live.dispatch;

import com.tomato.live.common.GeoPoint;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * SQL for offers. Time checks use clock_timestamp() (the real database clock at that moment),
 * so the worker and the accept endpoint judge "expired" by the SAME clock.
 */
@Repository
public class OfferRepository {

    public record Offer(UUID id, UUID orderId, UUID riderId, String status, Instant createdAt, Instant expiresAt,
                        Double distanceM) {
    }

    public record RiderOffer(UUID offerId, UUID orderId, Instant expiresAt, Double distanceM,
                             GeoPoint pickup, GeoPoint dropoff, BigDecimal total) {
    }

    private final JdbcClient jdbc;

    public OfferRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Offer insertPending(UUID orderId, UUID riderId, double distanceM, int ttlSeconds) {
        return jdbc.sql("""
                        INSERT INTO offers (id, order_id, rider_id, status, distance_m, created_at, expires_at)
                        VALUES (:id, :orderId, :riderId, 'PENDING', :distance, clock_timestamp(),
                                clock_timestamp() + make_interval(secs => :ttl))
                        RETURNING *""")
                .param("id", UUID.randomUUID())
                .param("orderId", orderId)
                .param("riderId", riderId)
                .param("distance", distanceM)
                .param("ttl", ttlSeconds)
                .query(this::map)
                .single();
    }

    public Optional<Offer> findById(UUID offerId) {
        return jdbc.sql("SELECT * FROM offers WHERE id = :id").param("id", offerId).query(this::map).optional();
    }

    public Optional<Offer> findPendingForOrder(UUID orderId) {
        return jdbc.sql("SELECT * FROM offers WHERE order_id = :o AND status = 'PENDING'")
                .param("o", orderId).query(this::map).optional();
    }

    public boolean isExpired(UUID offerId) {
        return jdbc.sql("SELECT expires_at <= clock_timestamp() FROM offers WHERE id = :id")
                .param("id", offerId).query(Boolean.class).single();
    }

    /** 1 = this call expired it; 0 = it was no longer PENDING. Either way it is released only once. */
    public int expire(UUID offerId) {
        return jdbc.sql("UPDATE offers SET status = 'EXPIRED', responded_at = clock_timestamp() WHERE id = :id AND status = 'PENDING'")
                .param("id", offerId).update();
    }

    /**
     * The accept rule from the brief: only a PENDING, not-yet-expired offer for THIS rider can be accepted.
     * Returns 1 (accepted) or 0 (expired, not yours, or already closed).
     */
    public int accept(UUID offerId, UUID riderId) {
        return jdbc.sql("""
                        UPDATE offers SET status = 'ACCEPTED', responded_at = clock_timestamp()
                        WHERE id = :offerId AND rider_id = :riderId
                          AND status = 'PENDING' AND expires_at > clock_timestamp()""")
                .param("offerId", offerId).param("riderId", riderId).update();
    }

    public Optional<UUID> reject(UUID offerId, UUID riderId) {
        return jdbc.sql("""
                        UPDATE offers SET status = 'REJECTED', responded_at = clock_timestamp()
                        WHERE id = :offerId AND rider_id = :riderId AND status = 'PENDING'
                        RETURNING order_id""")
                .param("offerId", offerId).param("riderId", riderId).query(UUID.class).optional();
    }

    /** DELIVERED: closes the accepted offer and returns its rider, exactly once. */
    public Optional<UUID> completeAccepted(UUID orderId) {
        return jdbc.sql("""
                        UPDATE offers SET status = 'COMPLETED', responded_at = clock_timestamp()
                        WHERE order_id = :o AND status = 'ACCEPTED' RETURNING rider_id""")
                .param("o", orderId).query(UUID.class).optional();
    }

    /** CANCELLED: closes a pending or accepted offer and returns the riders whose slots must be freed. */
    public List<UUID> closeLive(UUID orderId) {
        return jdbc.sql("""
                        UPDATE offers SET status = 'CANCELLED', responded_at = clock_timestamp()
                        WHERE order_id = :o AND status IN ('PENDING', 'ACCEPTED') RETURNING rider_id""")
                .param("o", orderId).query(UUID.class).list();
    }

    public boolean riderHasLiveOffer(UUID orderId, UUID riderId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM offers WHERE order_id = :o AND rider_id = :r AND status IN ('PENDING', 'ACCEPTED'))")
                .param("o", orderId).param("r", riderId).query(Boolean.class).single();
    }

    public record OfferStats(int expired, boolean hasPending) {
    }

    /** For the delay classifier: how many offers expired unanswered, and is one pending now. */
    public OfferStats stats(UUID orderId) {
        return jdbc.sql("""
                        SELECT count(*) FILTER (WHERE status = 'EXPIRED') AS expired,
                               count(*) FILTER (WHERE status = 'PENDING') > 0 AS pending
                        FROM offers WHERE order_id = :o""")
                .param("o", orderId)
                .query((rs, n) -> new OfferStats(rs.getInt("expired"), rs.getBoolean("pending")))
                .single();
    }

    public Set<UUID> recentlyOfferedRiders(UUID orderId) {
        return jdbc.sql("SELECT rider_id FROM offers WHERE order_id = :o AND expires_at > now() - interval '2 minutes'")
                .param("o", orderId).query(UUID.class).list().stream().collect(Collectors.toSet());
    }

    /** What GET /api/riders/{id}/offers shows: PENDING and not expired. Uses the partial index offers_rider_pending. */
    public List<RiderOffer> pendingForRider(UUID riderId) {
        return jdbc.sql("""
                        SELECT f.id, f.order_id, f.expires_at, f.distance_m,
                               o.pickup_lat, o.pickup_lng, o.drop_lat, o.drop_lng, o.total
                        FROM offers f JOIN orders o ON o.id = f.order_id
                        WHERE f.rider_id = :r AND f.status = 'PENDING' AND f.expires_at > clock_timestamp()
                        ORDER BY f.expires_at""")
                .param("r", riderId)
                .query((rs, n) -> new RiderOffer(
                        rs.getObject("id", UUID.class),
                        rs.getObject("order_id", UUID.class),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getObject("distance_m", Double.class),
                        new GeoPoint(rs.getDouble("pickup_lat"), rs.getDouble("pickup_lng")),
                        new GeoPoint(rs.getDouble("drop_lat"), rs.getDouble("drop_lng")),
                        rs.getBigDecimal("total")))
                .list();
    }

    private Offer map(ResultSet rs, int n) throws SQLException {
        return new Offer(
                rs.getObject("id", UUID.class),
                rs.getObject("order_id", UUID.class),
                rs.getObject("rider_id", UUID.class),
                rs.getString("status"),
                toInstant(rs.getTimestamp("created_at")),
                toInstant(rs.getTimestamp("expires_at")),
                rs.getObject("distance_m", Double.class));
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
