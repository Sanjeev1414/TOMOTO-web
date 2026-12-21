package com.tomato.live.dispatch;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Tells the workers WHEN to look at the queue, so they never poll the database for nothing
 * (Neon free tier bills compute time). Holds one value: the earliest time a job may be due.
 * null = "no known jobs": workers sleep until someone calls schedule()/wakeNow().
 */
@Component
public class DispatchWakeup {

    /** Never spin faster than this when the database says a job is due but none could be claimed. */
    static final Duration MIN_IDLE_WAIT = Duration.ofMillis(200);

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    private final Clock clock;
    private Instant nextRunAt;
    private long generation;

    public DispatchWakeup(Clock clock) {
        this.clock = clock;
    }

    /** A job is due now (an order became READY, a rider rejected). */
    public void wakeNow() {
        schedule(Instant.EPOCH);
    }

    /** A job will be due at this time (an offer expires then, a retry is planned). Keeps the earliest. */
    public void schedule(Instant at) {
        lock.lock();
        try {
            if (nextRunAt == null || at.isBefore(nextRunAt)) {
                nextRunAt = at;
            }
            generation++;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    public long generation() {
        lock.lock();
        try {
            return generation;
        } finally {
            lock.unlock();
        }
    }

    /**
     * After a worker emptied the due part of the queue, it reports the database's next run time.
     * If nobody scheduled anything meanwhile, that value replaces ours; otherwise keep the earliest.
     */
    public void afterDrain(Instant dbNextRunAt, long generationAtStart, boolean didWork) {
        lock.lock();
        try {
            Instant next = dbNextRunAt;
            Instant floor = clock.instant().plus(MIN_IDLE_WAIT);
            if (next != null && !didWork && next.isBefore(floor)) {
                next = floor; // due jobs are locked by another worker, or clocks differ: back off a little
            }
            if (generation == generationAtStart) {
                nextRunAt = next;
            } else if (next != null && (nextRunAt == null || next.isBefore(nextRunAt))) {
                nextRunAt = next;
            }
        } finally {
            lock.unlock();
        }
    }

    /** Blocks until a job may be due. With no known jobs it waits forever (zero database queries). */
    public void awaitDue() throws InterruptedException {
        lock.lock();
        try {
            while (true) {
                if (nextRunAt == null) {
                    changed.await();
                    continue;
                }
                long waitMs = Duration.between(clock.instant(), nextRunAt).toMillis();
                if (waitMs <= 0) {
                    return;
                }
                changed.await(waitMs, TimeUnit.MILLISECONDS);
            }
        } finally {
            lock.unlock();
        }
    }
}
