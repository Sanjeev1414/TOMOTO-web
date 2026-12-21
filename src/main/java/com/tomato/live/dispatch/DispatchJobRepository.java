package com.tomato.live.dispatch;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The dispatch queue is a Postgres table. A job row exists while an order needs a rider.
 * Why not an in-memory queue? The job is saved in the SAME transaction as READY, so a crash
 * or restart can never lose it.
 */
@Repository
public class DispatchJobRepository {

    public record Job(UUID orderId, int radiusM, int attempts) {
    }

    private final JdbcClient jdbc;

    public DispatchJobRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueue(UUID orderId, int radiusM) {
        jdbc.sql("INSERT INTO dispatch_jobs (order_id, run_at, radius_m) VALUES (:o, now(), :r) ON CONFLICT DO NOTHING")
                .param("o", orderId).param("r", radiusM).update();
    }

    /**
     * Claims one due job and locks it. SKIP LOCKED: a job another worker is holding is skipped,
     * so N workers never process the same job, and never wait for each other.
     * Uses the dispatch_jobs_run_at index: O(log J).
     */
    public Optional<Job> claimDue() {
        return jdbc.sql("""
                        SELECT order_id, radius_m, attempts FROM dispatch_jobs
                        WHERE run_at <= clock_timestamp()
                        ORDER BY run_at
                        LIMIT 1
                        FOR UPDATE SKIP LOCKED""")
                .query((rs, n) -> new Job(rs.getObject("order_id", UUID.class), rs.getInt("radius_m"), rs.getInt("attempts")))
                .optional();
    }

    public void reschedule(UUID orderId, Instant runAt, int radiusM, int attempts) {
        jdbc.sql("UPDATE dispatch_jobs SET run_at = :at, radius_m = :r, attempts = :a WHERE order_id = :o")
                .param("at", Timestamp.from(runAt)).param("r", radiusM).param("a", attempts).param("o", orderId)
                .update();
    }

    /** Returns the new run time, decided by the database clock. */
    public Instant retryLater(UUID orderId, long delayMs, int radiusM, int attempts) {
        return jdbc.sql("""
                        UPDATE dispatch_jobs
                        SET run_at = clock_timestamp() + make_interval(secs => :delay), radius_m = :r, attempts = :a
                        WHERE order_id = :o RETURNING run_at""")
                .param("delay", delayMs / 1000.0).param("r", radiusM).param("a", attempts).param("o", orderId)
                .query(Timestamp.class).single().toInstant();
    }

    /** Used after a rider rejects: look for the next rider now. Locks only the job row. */
    public void runNow(UUID orderId) {
        jdbc.sql("UPDATE dispatch_jobs SET run_at = now() WHERE order_id = :o").param("o", orderId).update();
    }

    public void delete(UUID orderId) {
        jdbc.sql("DELETE FROM dispatch_jobs WHERE order_id = :o").param("o", orderId).update();
    }

    /** Earliest due time of any job, or empty when the queue is empty. */
    public Optional<Instant> nextRunAt() {
        // ORDER BY + LIMIT 1 reads one entry of the run_at index; an empty queue simply returns no row.
        return jdbc.sql("SELECT run_at FROM dispatch_jobs ORDER BY run_at LIMIT 1")
                .query(Timestamp.class).optional().map(Timestamp::toInstant);
    }

    public long count() {
        return jdbc.sql("SELECT count(*) FROM dispatch_jobs").query(Long.class).single();
    }
}
