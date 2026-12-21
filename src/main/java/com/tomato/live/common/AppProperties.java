package com.tomato.live.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Every setting the app reads, in one typed place. Values come from application.yml,
 * which in turn reads environment variables (DATABASE_URL, JWT_SECRET, ...).
 */
@ConfigurationProperties("app")
public record AppProperties(
        String databaseUrl,
        int dbPoolSize,
        String jwtSecret,
        String webhookSecret,
        boolean evalEnabled,
        String adminEmail,
        String adminPassword,
        Dispatch dispatch,
        Location location,
        RateLimit rateLimit,
        Llm llm,
        Otp otp) {

    /** devMode: return the OTP in the response (no SMS provider). ttl/resend/attempts are the security limits. */
    public record Otp(boolean devMode, int ttlSeconds, int resendSeconds, int maxAttempts) {
    }

    public record Dispatch(int workers, int offerTtlSeconds, int initialRadiusM, int maxRadiusM,
                           long retryDelayMs, int candidateLimit) {
    }

    public record Location(int offlineAfterSeconds) {
    }

    public record RateLimit(int perMinute, int supportPerMinute, int authPerMinutePerIp, int publicPerMinutePerIp) {
    }

    /** provider: gemini | anthropic | auto (by key prefix). model: optional, each provider has a default. */
    public record Llm(String provider, String apiKey, String model, long timeoutMs) {
        public boolean enabled() {
            return apiKey != null && !apiKey.isBlank();
        }
    }
}
