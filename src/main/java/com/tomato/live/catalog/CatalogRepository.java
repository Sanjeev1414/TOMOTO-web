package com.tomato.live.catalog;

import com.tomato.live.catalog.CatalogDtos.MenuItemView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read-only SQL for restaurants and menus. */
@Repository
public class CatalogRepository {

    /** A restaurant row with its distance from the customer. */
    public record RestaurantRow(UUID id, String name, double lat, double lng, String cuisine, String area,
                                BigDecimal rating, Integer costForTwo, String emoji, int prepMinutes,
                                boolean demo, boolean pureVeg, double distanceM) {
    }

    /** Distance in metres from (:lat, :lng) to the restaurant (haversine, in SQL). */
    private static final String DISTANCE = """
            2 * 6371000 * asin(sqrt(power(sin(radians(u.lat - :lat) / 2), 2)
                + cos(radians(:lat)) * cos(radians(u.lat)) * power(sin(radians(u.lng - :lng) / 2), 2)))""";

    private static final String COLUMNS = """
            r.id, u.name, u.lat, u.lng, r.cuisine, r.area, r.rating, r.cost_for_two, r.emoji, r.prep_minutes, r.is_demo,
            NOT EXISTS (SELECT 1 FROM menu_items m WHERE m.restaurant_id = r.id AND NOT m.is_veg) AS pure_veg,
            """ + DISTANCE + " AS distance_m";

    private final JdbcClient jdbc;

    public CatalogRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Restaurants within maxDistanceM, nearest first. Test actors from /api/eval/actors (batch_id set)
     * are hidden: the public catalog shows only real and demo restaurants.
     * O(R) distance computations for R public restaurants; fine for one city's few hundred restaurants.
     */
    public List<RestaurantRow> nearby(double lat, double lng, String cuisine, boolean vegOnly,
                                      double maxDistanceM, int limit) {
        return jdbc.sql("SELECT * FROM (SELECT " + COLUMNS + """
                         FROM restaurants r JOIN users u ON u.id = r.id
                         WHERE u.batch_id IS NULL
                           AND (CAST(:cuisine AS text) IS NULL OR r.cuisine ILIKE CAST(:cuisine AS text))
                        ) x
                        WHERE x.distance_m <= :maxDistance AND (:vegOnly = false OR x.pure_veg)
                        ORDER BY x.distance_m
                        LIMIT :limit""")
                .param("lat", lat)
                .param("lng", lng)
                .param("cuisine", cuisine)
                .param("vegOnly", vegOnly)
                .param("maxDistance", maxDistanceM)
                .param("limit", limit)
                .query(this::mapRestaurant)
                .list();
    }

    public Optional<RestaurantRow> find(UUID id, double lat, double lng) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM restaurants r JOIN users u ON u.id = r.id WHERE r.id = :id")
                .param("id", id)
                .param("lat", lat)
                .param("lng", lng)
                .query(this::mapRestaurant)
                .optional();
    }

    /** Available items in menu order. Returns (category, item) pairs; the service groups them. */
    public List<CategorisedItem> menu(UUID restaurantId) {
        return jdbc.sql("""
                        SELECT id, category, name, description, price, is_veg, emoji FROM menu_items
                        WHERE restaurant_id = :id AND available
                        ORDER BY sort_order, name""")
                .param("id", restaurantId)
                .query((rs, n) -> new CategorisedItem(rs.getString("category"), new MenuItemView(
                        rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("description"),
                        rs.getBigDecimal("price"), rs.getBoolean("is_veg"), rs.getString("emoji"))))
                .list();
    }

    public record CategorisedItem(String category, MenuItemView item) {
    }

    private RestaurantRow mapRestaurant(ResultSet rs, int n) throws SQLException {
        return new RestaurantRow(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getDouble("lat"),
                rs.getDouble("lng"),
                rs.getString("cuisine"),
                rs.getString("area"),
                rs.getBigDecimal("rating"),
                rs.getObject("cost_for_two", Integer.class),
                rs.getString("emoji"),
                rs.getInt("prep_minutes"),
                rs.getBoolean("is_demo"),
                rs.getBoolean("pure_veg"),
                rs.getDouble("distance_m"));
    }
}
