package com.tomato.live.dispatch;

import com.tomato.live.common.AppProperties;
import org.springframework.stereotype.Component;

/**
 * Dispatch timings. Read from config at startup; tests may shorten the offer TTL
 * (e.g. 2 s instead of 30 s) to test expiry without waiting 30 seconds.
 */
@Component
public class DispatchTuning {

    private volatile int offerTtlSeconds;
    private final int initialRadiusM;
    private final int maxRadiusM;
    private final long retryDelayMs;
    private final int candidateLimit;

    public DispatchTuning(AppProperties props) {
        AppProperties.Dispatch d = props.dispatch();
        this.offerTtlSeconds = d.offerTtlSeconds();
        this.initialRadiusM = d.initialRadiusM();
        this.maxRadiusM = d.maxRadiusM();
        this.retryDelayMs = d.retryDelayMs();
        this.candidateLimit = d.candidateLimit();
    }

    public int offerTtlSeconds() {
        return offerTtlSeconds;
    }

    public void setOfferTtlSeconds(int seconds) {
        this.offerTtlSeconds = seconds;
    }

    public int initialRadiusM() {
        return initialRadiusM;
    }

    public int maxRadiusM() {
        return maxRadiusM;
    }

    public long retryDelayMs() {
        return retryDelayMs;
    }

    public int candidateLimit() {
        return candidateLimit;
    }

    /** No rider found: double the search radius, up to the maximum. */
    public int widen(int radiusM) {
        return Math.min(radiusM * 2, maxRadiusM);
    }
}
