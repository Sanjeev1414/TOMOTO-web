package com.tomato.live.order;

import com.tomato.live.auth.Role;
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
import java.util.UUID;

/** SQL for orders and order_events. Every lock is written out here (FOR UPDATE), nothing hidden. */
@Repository
public class OrderRepository {

    public record NewOrder(UUID id, UUID customerId, UUID restaurantId, BigDecimal total, String itemsJson,
                           GeoPoint pickup, GeoPoint drop, int prepMinutes, UUID batchId, boolean demo,
                           String idempotencyKey, String requestHash, Order.Bill bill) {
    }

    public record OrderEvent(String fromStatus, String toStatus, UUID actorId, String actorRole, String note,
                             Instant at) {
    }

    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts the order unless this customer already used this Idempotency-Key.
     * ON CONFLICT DO NOTHING: when 20 identical requests race, Postgres lets exactly one insert win;
     * the others wait for it to commit and then insert nothing. Empty result = key already used.
     */
    public Optional<Order> insertIfKeyUnused(NewOrder o) {
        return jdbc.sql("""
                        INSERT INTO orders (id, customer_id, restaurant_id, status, total, items,
                                            pickup_lat, pickup_lng, drop_lat, drop_lng, prep_minutes, batch_id,
                                            is_demo, idempotency_key, request_hash,
                                            subtotal, discount, delivery_fee, taxes, coupon_code)
                        VALUES (:id, :customerId, :restaurantId, 'PLACED', :total, CAST(:items AS jsonb),
                                :pickupLat, :pickupLng, :dropLat, :dropLng, :prep, :batchId, :demo, :key, :hash,
                                :subtotal, :discount, :fee, :taxes, :coupon)
                        ON CONFLICT (customer_id, idempotency_key) DO NOTHING
                        RETURNING *""")
                .param("id", o.id())
                .param("customerId", o.customerId())
                .param("restaurantId", o.restaurantId())
                .param("total", o.total())
                .param("items", o.itemsJson())
                .param("pickupLat", o.pickup().lat())
                .param("pickupLng", o.pickup().lng())
                .param("dropLat", o.drop().lat())
                .param("dropLng", o.drop().lng())
                .param("prep", o.prepMinutes())
                .param("batchId", o.batchId())
                .param("demo", o.demo())
                .param("key", o.idempotencyKey())
                .param("hash", o.requestHash())
                .param("subtotal", o.bill().subtotal())
                .param("discount", o.bill().discount())
                .param("fee", o.bill().deliveryFee())
                .param("taxes", o.bill().taxes())
                .param("coupon", o.bill().couponCode())
                .query(this::map)
                .optional();
    }

    public Optional<Order> findByCustomerAndKey(UUID customerId, String key) {
        return jdbc.sql("SELECT * FROM orders WHERE customer_id = :c AND idempotency_key = :k")
                .param("c", customerId).param("k", key)
                .query(this::map).optional();
    }

    public Optional<Order> findById(UUID id) {
        return jdbc.sql("SELECT * FROM orders WHERE id = :id").param("id", id).query(this::map).optional();
    }

    /** Row lock: every status change, accept and dispatch step takes this lock first (after the job). */
    public Optional<Order> lockById(UUID id) {
        return jdbc.sql("SELECT * FROM orders WHERE id = :id FOR UPDATE").param("id", id).query(this::map).optional();
    }

    /** For the ops delay report: open orders plus those created in the last 24 hours, newest first. */
    public List<Order> recentAndOpen(int limit) {
        return jdbc.sql("""
                        SELECT * FROM orders
                        WHERE status NOT IN ('DELIVERED', 'CANCELLED') OR created_at > now() - interval '24 hours'
                        ORDER BY created_at DESC LIMIT :n""")
                .param("n", limit).query(this::map).list();
    }

    public Optional<Order> latestForCustomer(UUID customerId) {
        return jdbc.sql("SELECT * FROM orders WHERE customer_id = :c ORDER BY created_at DESC LIMIT 1")
                .param("c", customerId).query(this::map).optional();
    }

    public void updateStatus(UUID id, OrderStatus to) {
        // The column name comes from the enum (a constant), never from the request.
        jdbc.sql("UPDATE orders SET status = :to, " + to.timestampColumn() + " = now() WHERE id = :id")
                .param("to", to.name()).param("id", id).update();
    }

    public void assignRider(UUID orderId, UUID riderId) {
        jdbc.sql("UPDATE orders SET rider_id = :r, assigned_at = now() WHERE id = :id")
                .param("r", riderId).param("id", orderId).update();
    }

    public void markPaid(UUID orderId) {
        jdbc.sql("UPDATE orders SET paid = true, paid_at = now() WHERE id = :id").param("id", orderId).update();
    }

    public void markFirstOffer(UUID orderId) {
        jdbc.sql("UPDATE orders SET first_offer_at = clock_timestamp() WHERE id = :id AND first_offer_at IS NULL")
                .param("id", orderId).update();
    }

    public void insertEvent(UUID orderId, OrderStatus from, String to, UUID actorId, Role actorRole, String note) {
        jdbc.sql("""
                        INSERT INTO order_events (order_id, from_status, to_status, actor_id, actor_role, note)
                        VALUES (:o, :from, :to, :actor, :role, :note)""")
                .param("o", orderId)
                .param("from", from == null ? null : from.name())
                .param("to", to)
                .param("actor", actorId)
                .param("role", actorRole == null ? "SYSTEM" : actorRole.name())
                .param("note", note)
                .update();
    }

    public List<OrderEvent> timeline(UUID orderId) {
        return jdbc.sql("""
                        SELECT from_status, to_status, actor_id, actor_role, note, created_at
                        FROM order_events WHERE order_id = :o ORDER BY id""")
                .param("o", orderId)
                .query((rs, n) -> new OrderEvent(rs.getString("from_status"), rs.getString("to_status"),
                        rs.getObject("actor_id", UUID.class), rs.getString("actor_role"), rs.getString("note"),
                        instant(rs, "created_at")))
                .list();
    }

    private Order map(ResultSet rs, int rowNum) throws SQLException {
        return new Order(
                rs.getObject("id", UUID.class),
                rs.getObject("customer_id", UUID.class),
                rs.getObject("restaurant_id", UUID.class),
                rs.getObject("rider_id", UUID.class),
                OrderStatus.valueOf(rs.getString("status")),
                rs.getBigDecimal("total"),
                rs.getBoolean("paid"),
                rs.getString("items"),
                new GeoPoint(rs.getDouble("pickup_lat"), rs.getDouble("pickup_lng")),
                new GeoPoint(rs.getDouble("drop_lat"), rs.getDouble("drop_lng")),
                rs.getInt("prep_minutes"),
                rs.getObject("batch_id", UUID.class),
                rs.getBoolean("is_demo"),
                rs.getString("request_hash"),
                instant(rs, "created_at"),
                instant(rs, "paid_at"),
                instant(rs, "accepted_at"),
                instant(rs, "ready_at"),
                instant(rs, "first_offer_at"),
                instant(rs, "assigned_at"),
                instant(rs, "picked_up_at"),
                instant(rs, "delivered_at"),
                instant(rs, "cancelled_at"),
                new Order.Bill(rs.getBigDecimal("subtotal") == null ? rs.getBigDecimal("total") : rs.getBigDecimal("subtotal"),
                        rs.getBigDecimal("discount"), rs.getBigDecimal("delivery_fee"), rs.getBigDecimal("taxes"),
                        rs.getString("coupon_code")));
    }

    /** A row of the "My orders" list: one JOIN, no query per order. */
    public record OrderCard(UUID id, String status, BigDecimal total, Instant createdAt, Instant deliveredAt,
                            boolean paid, UUID restaurantId, String restaurantName, String restaurantEmoji,
                            String itemsJson) {
    }

    public List<OrderCard> cardsForCustomer(UUID customerId, int limit) {
        return jdbc.sql("""
                        SELECT o.id, o.status, o.total, o.created_at, o.delivered_at, o.paid, o.restaurant_id,
                               u.name AS restaurant_name, r.emoji, o.items
                        FROM orders o JOIN restaurants r ON r.id = o.restaurant_id JOIN users u ON u.id = r.id
                        WHERE o.customer_id = :c ORDER BY o.created_at DESC LIMIT :n""")
                .param("c", customerId).param("n", limit)
                .query((rs, n) -> new OrderCard(rs.getObject("id", UUID.class), rs.getString("status"),
                        rs.getBigDecimal("total"), instant(rs, "created_at"), instant(rs, "delivered_at"),
                        rs.getBoolean("paid"), rs.getObject("restaurant_id", UUID.class),
                        rs.getString("restaurant_name"), rs.getString("emoji"), rs.getString("items")))
                .list();
    }

    /** Orders of one customer, newest first (for "My orders"). */
    public List<Order> forCustomer(UUID customerId, int limit) {
        return jdbc.sql("SELECT * FROM orders WHERE customer_id = :c ORDER BY created_at DESC LIMIT :n")
                .param("c", customerId).param("n", limit).query(this::map).list();
    }

    /** Has this customer ever placed an order that was not cancelled? (first-order coupons) */
    public boolean hasPreviousOrder(UUID customerId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM orders WHERE customer_id = :c AND status <> 'CANCELLED')")
                .param("c", customerId).query(Boolean.class).single();
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
}
