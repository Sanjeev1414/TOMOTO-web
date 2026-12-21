package com.tomato.live.dispatch;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The "why this rider?" log: one row per dispatch attempt. */
@Repository
public class DecisionRepository {

    public record Decision(long id, UUID orderId, UUID offerId, UUID chosenRiderId, int radiusM, String outcome,
                           String candidatesJson, Instant at) {
    }

    private final JdbcClient jdbc;

    public DecisionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID orderId, UUID offerId, UUID riderId, int radiusM, String outcome, String candidatesJson) {
        jdbc.sql("""
                        INSERT INTO dispatch_decisions (order_id, offer_id, chosen_rider_id, radius_m, outcome, candidates)
                        VALUES (:o, :offer, :rider, :radius, :outcome, CAST(:candidates AS jsonb))""")
                .param("o", orderId).param("offer", offerId).param("rider", riderId)
                .param("radius", radiusM).param("outcome", outcome).param("candidates", candidatesJson)
                .update();
    }

    public List<Decision> forOrder(UUID orderId) {
        return jdbc.sql("SELECT * FROM dispatch_decisions WHERE order_id = :o ORDER BY id")
                .param("o", orderId).query(this::map).list();
    }

    public List<Decision> recent(int limit) {
        return jdbc.sql("SELECT * FROM dispatch_decisions ORDER BY id DESC LIMIT :n")
                .param("n", limit).query(this::map).list();
    }

    private Decision map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Decision(rs.getLong("id"), rs.getObject("order_id", UUID.class), rs.getObject("offer_id", UUID.class),
                rs.getObject("chosen_rider_id", UUID.class), rs.getInt("radius_m"), rs.getString("outcome"),
                rs.getString("candidates"), rs.getTimestamp("created_at").toInstant());
    }
}
