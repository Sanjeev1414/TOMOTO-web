package com.tomato.live.cart;

import com.tomato.live.cart.BillCalculator.Coupon;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** SQL for carts, cart items and coupons. Prices always come from menu_items, never from the client. */
@Repository
public class CartRepository {

    public record CartRow(UUID restaurantId, String couponCode) {
    }

    public record ItemRow(UUID menuItemId, String name, String emoji, boolean veg, BigDecimal unitPrice,
                          int quantity, boolean available) {
    }

    private final JdbcClient jdbc;

    public CartRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<CartRow> find(UUID customerId) {
        return jdbc.sql("SELECT restaurant_id, coupon_code FROM carts WHERE customer_id = :c")
                .param("c", customerId)
                .query((rs, n) -> new CartRow(rs.getObject("restaurant_id", UUID.class), rs.getString("coupon_code")))
                .optional();
    }

    /** Locks the cart row: checkout and edits of the same cart run one at a time. */
    public Optional<CartRow> lock(UUID customerId) {
        return jdbc.sql("SELECT restaurant_id, coupon_code FROM carts WHERE customer_id = :c FOR UPDATE")
                .param("c", customerId)
                .query((rs, n) -> new CartRow(rs.getObject("restaurant_id", UUID.class), rs.getString("coupon_code")))
                .optional();
    }

    public void create(UUID customerId, UUID restaurantId) {
        jdbc.sql("INSERT INTO carts (customer_id, restaurant_id) VALUES (:c, :r) ON CONFLICT (customer_id) DO NOTHING")
                .param("c", customerId).param("r", restaurantId).update();
    }

    public void delete(UUID customerId) {
        jdbc.sql("DELETE FROM carts WHERE customer_id = :c").param("c", customerId).update(); // items cascade
    }

    public void setQuantity(UUID customerId, UUID menuItemId, int quantity) {
        jdbc.sql("""
                        INSERT INTO cart_items (customer_id, menu_item_id, quantity) VALUES (:c, :m, :q)
                        ON CONFLICT (customer_id, menu_item_id) DO UPDATE SET quantity = EXCLUDED.quantity""")
                .param("c", customerId).param("m", menuItemId).param("q", quantity).update();
        touch(customerId);
    }

    public void removeItem(UUID customerId, UUID menuItemId) {
        jdbc.sql("DELETE FROM cart_items WHERE customer_id = :c AND menu_item_id = :m")
                .param("c", customerId).param("m", menuItemId).update();
        touch(customerId);
    }

    public void setCoupon(UUID customerId, String code) {
        jdbc.sql("UPDATE carts SET coupon_code = :code, updated_at = now() WHERE customer_id = :c")
                .param("code", code).param("c", customerId).update();
    }

    /** Items joined with the CURRENT menu price, in the order they were added. */
    public List<ItemRow> items(UUID customerId) {
        return jdbc.sql("""
                        SELECT m.id, m.name, m.emoji, m.is_veg, m.price, ci.quantity, m.available
                        FROM cart_items ci JOIN menu_items m ON m.id = ci.menu_item_id
                        WHERE ci.customer_id = :c ORDER BY ci.added_at, m.name""")
                .param("c", customerId)
                .query((rs, n) -> new ItemRow(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getString("emoji"), rs.getBoolean("is_veg"), rs.getBigDecimal("price"),
                        rs.getInt("quantity"), rs.getBoolean("available")))
                .list();
    }

    /** Which restaurant a menu item belongs to (and that it can be ordered). */
    public Optional<UUID> restaurantOfAvailableItem(UUID menuItemId) {
        return jdbc.sql("SELECT restaurant_id FROM menu_items WHERE id = :m AND available")
                .param("m", menuItemId).query(UUID.class).optional();
    }

    public Optional<Coupon> coupon(String code) {
        return jdbc.sql("SELECT * FROM coupons WHERE code = :c AND active").param("c", code)
                .query(this::mapCoupon).optional();
    }

    public List<Coupon> activeCoupons() {
        return jdbc.sql("SELECT * FROM coupons WHERE active ORDER BY min_order, code").query(this::mapCoupon).list();
    }

    public String couponDescription(String code) {
        return jdbc.sql("SELECT description FROM coupons WHERE code = :c").param("c", code).query(String.class).single();
    }

    private void touch(UUID customerId) {
        jdbc.sql("UPDATE carts SET updated_at = now() WHERE customer_id = :c").param("c", customerId).update();
    }

    private Coupon mapCoupon(ResultSet rs, int n) throws SQLException {
        return new Coupon(rs.getString("code"), rs.getString("title"), rs.getString("kind"), rs.getBigDecimal("value"),
                rs.getBigDecimal("max_discount"), rs.getBigDecimal("min_order"), rs.getBoolean("first_order_only"));
    }
}
