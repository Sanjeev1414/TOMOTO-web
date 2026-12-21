package com.tomato.live.payment;

import com.tomato.live.common.ApiException;
import com.tomato.live.common.AppProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Verifies X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>.
 * - Signed over the RAW bytes, before any JSON parsing (parsing could change spaces or key order).
 * - Constant-time comparison (MessageDigest.isEqual), so timing leaks nothing about the right signature.
 * - Timestamp more than 5 minutes away from now: rejected, so an old captured request cannot be replayed.
 */
@Component
public class SignatureVerifier {

    static final Duration TOLERANCE = Duration.ofMinutes(5);
    private static final int MAX_HEADER_LENGTH = 1024;

    private final byte[] secret;
    private final Clock clock;

    public SignatureVerifier(AppProperties props, Clock clock) {
        if (props.webhookSecret() == null || props.webhookSecret().isBlank()) {
            throw new IllegalStateException("WEBHOOK_SECRET is not set");
        }
        this.secret = props.webhookSecret().getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
    }

    public void verify(String header, byte[] rawBody) {
        if (header == null || header.isBlank()) {
            throw ApiException.unauthorized("MISSING_SIGNATURE", "X-Signature header is required");
        }
        if (header.length() > MAX_HEADER_LENGTH) {
            throw ApiException.unauthorized("INVALID_SIGNATURE", "X-Signature header is malformed");
        }
        String timestamp = null;
        List<String> signatures = new ArrayList<>(1);
        for (String part : header.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            if (kv[0].equals("t")) {
                timestamp = kv[1];
            } else if (kv[0].equals("v1")) {
                signatures.add(kv[1]);
            }
        }
        if (timestamp == null || signatures.isEmpty() || !timestamp.matches("\\d{1,12}")) {
            throw ApiException.unauthorized("INVALID_SIGNATURE", "X-Signature must look like t=<seconds>,v1=<hex>");
        }
        long ageSeconds = Math.abs(clock.instant().getEpochSecond() - Long.parseLong(timestamp));
        if (ageSeconds > TOLERANCE.toSeconds()) {
            throw ApiException.unauthorized("SIGNATURE_EXPIRED", "Signature timestamp is outside the 5 minute window");
        }
        byte[] expected = hmac(timestamp, rawBody);
        for (String candidate : signatures) {
            if (MessageDigest.isEqual(expected, decodeHex(candidate))) {
                return;
            }
        }
        throw ApiException.unauthorized("INVALID_SIGNATURE", "Signature does not match");
    }

    /** HMAC-SHA256 over "<t>.<raw body>". Public so tests and the demo script can sign events. */
    public byte[] hmac(String timestamp, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(rawBody);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    private static byte[] decodeHex(String hex) {
        try {
            return HexFormat.of().parseHex(hex.toLowerCase());
        } catch (IllegalArgumentException e) {
            return new byte[0]; // not hex: can never match
        }
    }
}
