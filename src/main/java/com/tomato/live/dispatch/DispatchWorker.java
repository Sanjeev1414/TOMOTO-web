package com.tomato.live.dispatch;

import com.tomato.live.common.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Background threads that run dispatch, OUTSIDE any HTTP request. The HTTP request that marks an order
 * READY only saves a job row and wakes us; it never waits for a rider.
 * <p>
 * Loop: sleep until a job may be due -> claim and process jobs until none is due -> ask the database
 * for the next due time (one query) -> sleep again. With an empty queue, no database queries at all.
 */
@Component
public class DispatchWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(DispatchWorker.class);

    private final DispatchService dispatch;
    private final DispatchJobRepository jobs;
    private final DispatchWakeup wakeup;
    private final int threadCount;
    private final List<Thread> threads = new ArrayList<>();
    private volatile boolean running;

    public DispatchWorker(DispatchService dispatch, DispatchJobRepository jobs, DispatchWakeup wakeup,
                          AppProperties props) {
        this.dispatch = dispatch;
        this.jobs = jobs;
        this.wakeup = wakeup;
        this.threadCount = props.dispatch().workers();
    }

    /** Startup: load open jobs ONCE (a restart must not lose them), then start the threads. */
    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        jobs.nextRunAt().ifPresent(wakeup::schedule);
        for (int i = 0; i < threadCount; i++) {
            Thread t = Thread.ofPlatform().name("dispatch-worker-" + i).daemon(true).start(this::loop);
            threads.add(t);
        }
        log.info("Dispatch started with {} workers", threadCount);
    }

    /** Graceful: let each worker finish its current transaction, then exit. Interrupt only as a last resort. */
    @Override
    public synchronized void stop() {
        running = false;
        wakeup.wakeNow(); // release workers sleeping in awaitDue()
        for (Thread t : threads) {
            try {
                t.join(5_000);
                if (t.isAlive()) {
                    t.interrupt();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        threads.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void loop() {
        while (running) {
            try {
                wakeup.awaitDue();
                if (!running) {
                    return;
                }
                long generation = wakeup.generation();
                boolean didWork = drainDueJobs();
                Instant next = jobs.nextRunAt().orElse(null);
                wakeup.afterDrain(next, generation, didWork);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                if (!running) {
                    return; // shutting down
                }
                log.error("Dispatch loop error, retrying in 1 s", e);
                pause();
            }
        }
    }

    private boolean drainDueJobs() {
        boolean didWork = false;
        while (running) {
            DispatchService.Outcome outcome = dispatch.processOneJob();
            if (!outcome.claimedJob()) {
                return didWork;
            }
            didWork = true;
            if (outcome.nextRunAt() != null) {
                wakeup.schedule(outcome.nextRunAt());
            }
        }
        return didWork;
    }

    private void pause() {
        try {
            Thread.sleep(1_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
