package com.tomato.live.payment;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.UUID;

@Repository
public class PaymentRepository {

    private final JdbcClient jdbc;

    public PaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records the event id. Returns false if this event id was already processed.
     * The PRIMARY KEY decides: when the same event arrives 10 times in parallel, one insert wins,
     * the others wait for it and then insert nothing.
     */
    public boolean recordIfNew(String eventId, UUID orderId, String type, BigDecimal amount, String outcome) {
        return jdbc.sql("""
                        INSERT INTO payment_events (event_id, order_id, type, amount, outcome)
                        VALUES (:id, :order, :type, :amount, :outcome)
                        ON CONFLICT (event_id) DO NOTHING""")
                .param("id", eventId).param("order", orderId).param("type", type)
                .param("amount", amount).param("outcome", outcome)
                .update() == 1;
    }

    public void setOutcome(String eventId, String outcome) {
        jdbc.sql("UPDATE payment_events SET outcome = :o WHERE event_id = :id")
                .param("o", outcome).param("id", eventId).update();
    }
}
