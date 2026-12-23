package com.tomato.live.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** SQL for the users table. */
@Repository
public class UserRepository {

    public record NewUser(UUID id, Role role, String email, String passwordHash, String name,
                          Double lat, Double lng, UUID batchId) {
    }

    public record UserRow(UUID id, Role role, String email, String passwordHash, String name,
                          Double lat, Double lng, UUID batchId, String phone) {
    }

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public UserRepository(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** One JDBC batch (rewritten into a multi-row INSERT by the driver), not one round trip per user. */
    public void insertAll(List<NewUser> users) {
        jdbcTemplate.batchUpdate("""
                INSERT INTO users (id, role, email, password_hash, name, lat, lng, batch_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""", users, 500, (ps, u) -> {
            ps.setObject(1, u.id());
            ps.setString(2, u.role().name());
            ps.setString(3, u.email());
            ps.setString(4, u.passwordHash());
            ps.setString(5, u.name());
            setNullableDouble(ps, 6, u.lat());
            setNullableDouble(ps, 7, u.lng());
            ps.setObject(8, u.batchId());
        });
    }

    public Optional<UserRow> findByEmail(String email) {
        return jdbc.sql("SELECT * FROM users WHERE email = :email")
                .param("email", email)
                .query(this::mapRow)
                .optional();
    }

    public Optional<UserRow> findById(UUID id) {
        return jdbc.sql("SELECT * FROM users WHERE id = :id")
                .param("id", id)
                .query(this::mapRow)
                .optional();
    }

    private UserRow mapRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new UserRow(
                rs.getObject("id", UUID.class),
                Role.valueOf(rs.getString("role")),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getString("name"),
                rs.getObject("lat", Double.class),
                rs.getObject("lng", Double.class),
                rs.getObject("batch_id", UUID.class),
                rs.getString("phone"));
    }

    public Optional<UserRow> findByPhone(String phone) {
        return jdbc.sql("SELECT * FROM users WHERE phone = :phone")
                .param("phone", phone)
                .query(this::mapRow)
                .optional();
    }

    /** New customer from OTP login. The unique index on phone stops duplicates. */
    public void insertPhoneCustomer(UUID id, String name, String phone) {
        insertPhoneUser(id, Role.CUSTOMER, name, phone);
    }

    /** OTP sign-up: only CUSTOMER or RIDER can be created this way (the caller checks). */
    public void insertPhoneUser(UUID id, Role role, String name, String phone) {
        jdbc.sql("INSERT INTO users (id, role, name, phone) VALUES (:id, :role, :name, :phone)")
                .param("id", id).param("role", role.name()).param("name", name).param("phone", phone).update();
    }

    private static void setNullableDouble(java.sql.PreparedStatement ps, int index, Double value)
            throws java.sql.SQLException {
        if (value == null) {
            ps.setNull(index, Types.DOUBLE);
        } else {
            ps.setDouble(index, value);
        }
    }
}
