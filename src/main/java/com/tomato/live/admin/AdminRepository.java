package com.tomato.live.admin;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only SQL for the admin dashboard. Every list is LIMITed (never an unbounded scan into memory),
 * and by default hides the graders' test actors (batch_id IS NOT NULL) so the dashboard shows the real
 * and demo business; include_test=true shows everything.
 */
@Repository
public class AdminRepository {

    private final JdbcClient jdbc;

    public AdminRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Headline numbers for "today" (server time zone, Asia/Kolkata on deployment = IST). */
    public Map<String, Object> todayStats(boolean includeTest) {
        return jdbc.sql("""
                        SELECT count(*)                                                    AS orders_today,
                               coalesce(sum(total) FILTER (WHERE paid), 0)                 AS revenue_today,
                               count(*) FILTER (WHERE status = 'DELIVERED')                AS delivered_today,
                               count(*) FILTER (WHERE status = 'CANCELLED')                AS cancelled_today,
                               avg(extract(epoch FROM delivered_at - created_at) / 60)
                                   FILTER (WHERE status = 'DELIVERED')                     AS avg_delivery_minutes,
                               percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM first_offer_at - ready_at) * 1000)
                                   FILTER (WHERE first_offer_at IS NOT NULL)               AS p50_ready_to_offer_ms
                        FROM orders
                        WHERE created_at >= date_trunc('day', now()) AND (:all OR batch_id IS NULL)""")
                .param("all", includeTest)
                .query((rs, n) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("orders_today", rs.getLong("orders_today"));
                    m.put("revenue_today", rs.getBigDecimal("revenue_today"));
                    m.put("delivered_today", rs.getLong("delivered_today"));
                    m.put("cancelled_today", rs.getLong("cancelled_today"));
                    m.put("avg_delivery_minutes", rs.getObject("avg_delivery_minutes") == null ? null
                            : Math.round(rs.getDouble("avg_delivery_minutes") * 10) / 10.0);
                    m.put("p50_ready_to_offer_ms", rs.getObject("p50_ready_to_offer_ms") == null ? null
                            : Math.round(rs.getDouble("p50_ready_to_offer_ms")));
                    return m;
                }).single();
    }

    public Map<String, Long> counts(boolean includeTest) {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("active_orders", count("SELECT count(*) FROM orders WHERE status NOT IN ('DELIVERED','CANCELLED') AND (:all OR batch_id IS NULL)", includeTest));
        m.put("customers", count("SELECT count(*) FROM users WHERE role = 'CUSTOMER' AND (:all OR batch_id IS NULL)", includeTest));
        m.put("restaurants", count("SELECT count(*) FROM users WHERE role = 'RESTAURANT' AND (:all OR batch_id IS NULL)", includeTest));
        m.put("riders", count("SELECT count(*) FROM riders WHERE (:all OR batch_id IS NULL)", includeTest));
        m.put("busy_riders", count("SELECT count(*) FROM riders WHERE load > 0 AND (:all OR batch_id IS NULL)", includeTest));
        return m;
    }

    /** Orders per hour for the last 24 hours (one GROUP BY). */
    public List<Map<String, Object>> ordersPerHour(boolean includeTest) {
        return jdbc.sql("""
                        SELECT date_trunc('hour', created_at) AS hour, count(*) AS n
                        FROM orders WHERE created_at > now() - interval '24 hours' AND (:all OR batch_id IS NULL)
                        GROUP BY 1 ORDER BY 1""")
                .param("all", includeTest)
                .query((rs, n) -> Map.<String, Object>of("hour", rs.getTimestamp("hour").toInstant(), "orders", rs.getLong("n")))
                .list();
    }

    public List<Map<String, Object>> orders(String status, String q, boolean includeTest, int limit, int offset) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        return jdbc.sql("""
                        SELECT o.id, o.status, o.total, o.paid, o.created_at, o.is_demo, o.batch_id IS NOT NULL AS test,
                               cu.name AS customer, cu.phone, ru.name AS restaurant, rd.name AS rider
                        FROM orders o
                        JOIN users cu ON cu.id = o.customer_id
                        JOIN users ru ON ru.id = o.restaurant_id
                        LEFT JOIN users rd ON rd.id = o.rider_id
                        WHERE (CAST(:status AS text) IS NULL OR o.status = CAST(:status AS text))
                          AND (:all OR o.batch_id IS NULL)
                          AND (CAST(:q AS text) IS NULL OR lower(o.id::text) LIKE CAST(:q AS text)
                               OR lower(cu.name) LIKE CAST(:q AS text) OR lower(ru.name) LIKE CAST(:q AS text)
                               OR coalesce(cu.phone, '') LIKE CAST(:q AS text))
                        ORDER BY o.created_at DESC LIMIT :limit OFFSET :offset""")
                .param("status", status).param("q", like).param("all", includeTest)
                .param("limit", limit).param("offset", offset)
                .query((rs, n) -> row(rs, "id", "status", "total", "paid", "created_at", "is_demo", "test",
                        "customer", "phone", "restaurant", "rider"))
                .list();
    }

    public List<Map<String, Object>> riders(boolean includeTest, int limit) {
        return jdbc.sql("""
                        SELECT r.id, u.name, r.capacity, r.load, r.is_demo, r.batch_id IS NOT NULL AS test,
                               (SELECT count(*) FROM orders o WHERE o.rider_id = r.id AND o.status = 'DELIVERED'
                                  AND o.delivered_at >= date_trunc('day', now())) AS delivered_today
                        FROM riders r JOIN users u ON u.id = r.id
                        WHERE (:all OR r.batch_id IS NULL)
                        ORDER BY r.load DESC, u.name LIMIT :limit""")
                .param("all", includeTest).param("limit", limit)
                .query((rs, n) -> row(rs, "id", "name", "capacity", "load", "is_demo", "test", "delivered_today"))
                .list();
    }

    public List<Map<String, Object>> restaurants(boolean includeTest, int limit) {
        return jdbc.sql("""
                        SELECT r.id, u.name, r.cuisine, r.area, r.rating, r.is_demo, u.batch_id IS NOT NULL AS test,
                               count(o.id) FILTER (WHERE o.created_at >= date_trunc('day', now())) AS orders_today,
                               coalesce(sum(o.total) FILTER (WHERE o.paid AND o.created_at >= date_trunc('day', now())), 0) AS revenue_today,
                               count(o.id) FILTER (WHERE o.status IN ('PLACED','ACCEPTED','READY')) AS open_orders
                        FROM restaurants r JOIN users u ON u.id = r.id LEFT JOIN orders o ON o.restaurant_id = r.id
                        WHERE (:all OR u.batch_id IS NULL)
                        GROUP BY r.id, u.name, r.cuisine, r.area, r.rating, r.is_demo, u.batch_id
                        ORDER BY orders_today DESC, u.name LIMIT :limit""")
                .param("all", includeTest).param("limit", limit)
                .query((rs, n) -> row(rs, "id", "name", "cuisine", "area", "rating", "is_demo", "test",
                        "orders_today", "revenue_today", "open_orders"))
                .list();
    }

    public List<Map<String, Object>> customers(boolean includeTest, int limit) {
        return jdbc.sql("""
                        SELECT u.id, u.name, u.phone, u.email, u.address_area AS area, u.created_at,
                               u.batch_id IS NOT NULL AS test, count(o.id) AS orders,
                               coalesce(sum(o.total) FILTER (WHERE o.paid), 0) AS spent
                        FROM users u LEFT JOIN orders o ON o.customer_id = u.id
                        WHERE u.role = 'CUSTOMER' AND (:all OR u.batch_id IS NULL)
                        GROUP BY u.id ORDER BY u.created_at DESC LIMIT :limit""")
                .param("all", includeTest).param("limit", limit)
                .query((rs, n) -> row(rs, "id", "name", "phone", "email", "area", "created_at", "test", "orders", "spent"))
                .list();
    }

    public List<Map<String, Object>> payments(int limit) {
        return jdbc.sql("""
                        SELECT p.event_id, p.order_id, p.type, p.amount, p.outcome, p.received_at
                        FROM payment_events p ORDER BY p.received_at DESC LIMIT :limit""")
                .param("limit", limit)
                .query((rs, n) -> row(rs, "event_id", "order_id", "type", "amount", "outcome", "received_at"))
                .list();
    }

    public List<Map<String, Object>> offersForOrder(UUID orderId) {
        return jdbc.sql("""
                        SELECT f.id, f.status, f.distance_m, f.created_at, f.expires_at, f.responded_at, u.name AS rider
                        FROM offers f JOIN users u ON u.id = f.rider_id WHERE f.order_id = :o ORDER BY f.created_at""")
                .param("o", orderId)
                .query((rs, n) -> row(rs, "id", "status", "distance_m", "created_at", "expires_at", "responded_at", "rider"))
                .list();
    }

    public List<Map<String, Object>> paymentsForOrder(UUID orderId) {
        return jdbc.sql("SELECT event_id, type, amount, outcome, received_at FROM payment_events WHERE order_id = :o ORDER BY received_at")
                .param("o", orderId)
                .query((rs, n) -> row(rs, "event_id", "type", "amount", "outcome", "received_at"))
                .list();
    }

    public Map<String, Object> orderPeople(UUID orderId) {
        return jdbc.sql("""
                        SELECT cu.name AS customer, cu.phone, ru.name AS restaurant, rd.name AS rider
                        FROM orders o JOIN users cu ON cu.id = o.customer_id JOIN users ru ON ru.id = o.restaurant_id
                        LEFT JOIN users rd ON rd.id = o.rider_id WHERE o.id = :o""")
                .param("o", orderId)
                .query((rs, n) -> row(rs, "customer", "phone", "restaurant", "rider")).single();
    }

    private long count(String sql, boolean includeTest) {
        return jdbc.sql(sql).param("all", includeTest).query(Long.class).single();
    }

    /** Column values by name; timestamps become Instants so JSON shows ISO times. */
    private static Map<String, Object> row(ResultSet rs, String... columns) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String c : columns) {
            Object v = rs.getObject(c);
            if (v instanceof java.sql.Timestamp ts) {
                v = ts.toInstant();
            } else if (v instanceof BigDecimal bd) {
                v = bd.stripTrailingZeros().scale() < 0 ? bd.setScale(0) : bd;
            }
            m.put(c, v);
        }
        return m;
    }
}
