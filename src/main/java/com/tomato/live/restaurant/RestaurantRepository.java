package com.tomato.live.restaurant;

import com.tomato.live.common.GeoPoint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** SQL for restaurants and their menus. Prices live here, on the server, never in the request. */
@Repository
public class RestaurantRepository {

    /** Default menu for restaurants created by register or eval: name, price, category, emoji. */
    private record DefaultItem(String name, BigDecimal price, String category, String emoji) {
    }

    private static final List<DefaultItem> DEFAULT_MENU = List.of(
            new DefaultItem("Masala Dosa", new BigDecimal("129.00"), "Breakfast", "🥞"),
            new DefaultItem("Paneer Butter Masala", new BigDecimal("219.00"), "Mains", "🍛"),
            new DefaultItem("Margherita Pizza", new BigDecimal("249.00"), "Mains", "🍕"));

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public RestaurantRepository(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Creates restaurant rows and a default menu for each, in two JDBC batches. */
    public void insertAllWithDefaultMenu(List<UUID> restaurantIds, int prepMinutes) {
        jdbcTemplate.batchUpdate("INSERT INTO restaurants (id, prep_minutes) VALUES (?, ?)",
                restaurantIds, 500, (ps, id) -> {
                    ps.setObject(1, id);
                    ps.setInt(2, prepMinutes);
                });
        List<Object[]> menuRows = new ArrayList<>(restaurantIds.size() * DEFAULT_MENU.size());
        for (UUID restaurantId : restaurantIds) {
            for (int i = 0; i < DEFAULT_MENU.size(); i++) {
                DefaultItem item = DEFAULT_MENU.get(i);
                menuRows.add(new Object[]{UUID.randomUUID(), restaurantId, item.name(), item.price(), item.category(),
                        item.emoji(), i});
            }
        }
        jdbcTemplate.batchUpdate("""
                INSERT INTO menu_items (id, restaurant_id, name, price, category, emoji, sort_order)
                VALUES (?, ?, ?, ?, ?, ?, ?)""", menuRows);
    }

    public Optional<Restaurant> findById(UUID id) {
        return jdbc.sql("""
                        SELECT u.id, u.name, u.lat, u.lng, u.batch_id, r.prep_minutes, r.is_demo
                        FROM restaurants r JOIN users u ON u.id = r.id
                        WHERE r.id = :id""")
                .param("id", id)
                .query((rs, n) -> new Restaurant(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        new GeoPoint(rs.getDouble("lat"), rs.getDouble("lng")),
                        rs.getInt("prep_minutes"),
                        rs.getObject("batch_id", UUID.class),
                        rs.getBoolean("is_demo")))
                .optional();
    }

    /** Display bits for the cart and order screens. */
    public record CatalogRef(String emoji, String area) {
    }

    public CatalogRef catalogRef(UUID restaurantId) {
        return jdbc.sql("SELECT emoji, area FROM restaurants WHERE id = :id").param("id", restaurantId)
                .query((rs, n) -> new CatalogRef(rs.getString("emoji"), rs.getString("area"))).single();
    }

    /** Orderable items only (available = true), in menu order. */
    public List<MenuItem> menu(UUID restaurantId) {
        return jdbc.sql("SELECT id, name, price FROM menu_items WHERE restaurant_id = :id AND available ORDER BY sort_order, name")
                .param("id", restaurantId)
                .query((rs, n) -> new MenuItem(rs.getObject("id", UUID.class), rs.getString("name"), rs.getBigDecimal("price")))
                .list();
    }
}
