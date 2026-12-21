package com.tomato.live.otp;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

/** SQL for otp_codes. Times come from the app clock so tests can move time without sleeping. */
@Repository
public class OtpRepository {

    public record OtpRow(long id, String codeHash, int attempts, Instant expiresAt) {
    }

    private final JdbcClient jdbc;

    public OtpRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One live code per phone: older codes are deleted when a new one is issued. */
    public void replace(String phone, String codeHash, Instant now, Instant expiresAt) {
        jdbc.sql("DELETE FROM otp_codes WHERE phone = :p").param("p", phone).update();
        jdbc.sql("INSERT INTO otp_codes (phone, code_hash, expires_at, created_at) VALUES (:p, :h, :e, :c)")
                .param("p", phone).param("h", codeHash)
                .param("e", Timestamp.from(expiresAt)).param("c", Timestamp.from(now))
                .update();
    }

    /** Time of the last code sent to this phone (for the resend cooldown). */
    public Optional<Instant> lastSentAt(String phone) {
        return jdbc.sql("SELECT created_at FROM otp_codes WHERE phone = :p ORDER BY created_at DESC LIMIT 1")
                .param("p", phone).query(Timestamp.class).optional().map(Timestamp::toInstant);
    }

    /** Locks the phone's code row: two parallel guesses cannot both read "attempts = 4". */
    public Optional<OtpRow> lockLatest(String phone) {
        return jdbc.sql("""
                        SELECT id, code_hash, attempts, expires_at FROM otp_codes
                        WHERE phone = :p ORDER BY created_at DESC LIMIT 1 FOR UPDATE""")
                .param("p", phone)
                .query((rs, n) -> new OtpRow(rs.getLong("id"), rs.getString("code_hash"), rs.getInt("attempts"),
                        rs.getTimestamp("expires_at").toInstant()))
                .optional();
    }

    public void incrementAttempts(long id) {
        jdbc.sql("UPDATE otp_codes SET attempts = attempts + 1 WHERE id = :id").param("id", id).update();
    }

    /** A code works once: deleted on success. */
    public void delete(long id) {
        jdbc.sql("DELETE FROM otp_codes WHERE id = :id").param("id", id).update();
    }
}
