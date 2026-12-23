package com.tomato.live.rider;

import com.tomato.live.rider.RiderDtos.RiderTask;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Plain SQL for delivery partners who sign up in the app. */
@Repository
public class RiderProfileRepository {

    /** What is stored about the rider (licence kept whole here; only the service decides what to show). */
    public record StoredProfile(UUID riderId, String vehicleType, String vehicleNumber, String licenceNumber,
                                String workArea, int capacity) {
    }

    private final JdbcClient jdbc;

    public RiderProfileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(UUID riderId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM rider_profiles WHERE rider_id = :id)")
                .param("id", riderId).query(Boolean.class).single();
    }

    public Optional<StoredProfile> find(UUID riderId) {
        return jdbc.sql("""
                        SELECT p.rider_id, p.vehicle_type, p.vehicle_number, p.licence_number, p.work_area, r.capacity
                        FROM rider_profiles p JOIN riders r ON r.id = p.rider_id
                        WHERE p.rider_id = :id""")
                .param("id", riderId)
                .query((rs, n) -> new StoredProfile(rs.getObject("rider_id", UUID.class), rs.getString("vehicle_type"),
                        rs.getString("vehicle_number"), rs.getString("licence_number"), rs.getString("work_area"),
                        rs.getInt("capacity")))
                .optional();
    }

    /**
     * App riders join the demo pool (is_demo = true): they serve orders placed in the app and never the
     * graders' orders. automated = false: DemoAutomation never drives them, the person does.
     * ON CONFLICT: a double tap on "Submit" inserts the rider row once.
     */
    public void insertRider(UUID riderId, int capacity) {
        jdbc.sql("""
                        INSERT INTO riders (id, capacity, load, is_demo, automated)
                        VALUES (:id, :capacity, 0, true, false)
                        ON CONFLICT (id) DO NOTHING""")
                .param("id", riderId).param("capacity", capacity).update();
    }

    /** Returns false if the profile already existed (the unique primary key decides, not a prior SELECT). */
    public boolean insertProfile(UUID riderId, String vehicleType, String vehicleNumber, String licenceNumber, String workArea) {
        return jdbc.sql("""
                        INSERT INTO rider_profiles (rider_id, vehicle_type, vehicle_number, licence_number, work_area)
                        VALUES (:id, :type, :number, :licence, :area)
                        ON CONFLICT (rider_id) DO NOTHING""")
                .param("id", riderId).param("type", vehicleType).param("number", vehicleNumber)
                .param("licence", licenceNumber).param("area", workArea)
                .update() == 1;
    }

    /** The rider's name and home point (= work area centre); the dispatcher reads users.lat/lng nowhere else. */
    public void updateUser(UUID riderId, String name, double lat, double lng) {
        jdbc.sql("UPDATE users SET name = :name, lat = :lat, lng = :lng WHERE id = :id")
                .param("id", riderId).param("name", name).param("lat", lat).param("lng", lng).update();
    }

    /** Orders the rider is carrying now. Uses the orders_rider_active partial index. */
    public List<RiderTask> activeTasks(UUID riderId) {
        return jdbc.sql("""
                        SELECT o.id, o.status, ru.name AS restaurant_name, cu.name AS customer_name,
                               concat_ws(', ', cu.address_line, cu.address_area) AS drop_address,
                               o.pickup_lat, o.pickup_lng, o.drop_lat, o.drop_lng, o.total,
                               jsonb_array_length(o.items) AS item_count, o.assigned_at
                        FROM orders o
                        JOIN users ru ON ru.id = o.restaurant_id
                        JOIN users cu ON cu.id = o.customer_id
                        WHERE o.rider_id = :id AND o.status IN ('READY', 'PICKED_UP')
                        ORDER BY o.assigned_at""")
                .param("id", riderId)
                .query(RiderProfileRepository::task)
                .list();
    }

    public int deliveredSince(UUID riderId, Instant since) {
        return jdbc.sql("SELECT count(*) FROM orders WHERE rider_id = :id AND status = 'DELIVERED' AND delivered_at >= :since")
                .param("id", riderId).param("since", Timestamp.from(since))
                .query(Integer.class).single();
    }

    private static RiderTask task(ResultSet rs, int n) throws SQLException {
        return new RiderTask(rs.getObject("id", UUID.class), rs.getString("status"), rs.getString("restaurant_name"),
                rs.getString("customer_name"), rs.getString("drop_address"),
                rs.getDouble("pickup_lat"), rs.getDouble("pickup_lng"), rs.getDouble("drop_lat"), rs.getDouble("drop_lng"),
                rs.getBigDecimal("total"), rs.getInt("item_count"), rs.getTimestamp("assigned_at").toInstant());
    }
}
