package com.tomato.live.support;

import com.tomato.live.order.OrderStatus;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Last line of defence against an invented status. If the LLM's sentence CLAIMS a later stage than the
 * real one (e.g. "delivered" while the order is PICKED_UP), the answer is thrown away and a fixed
 * template is used instead. Future tense ("will be delivered") is allowed.
 */
public final class AnswerGuard {

    static final int MAX_LENGTH = 1200;

    /** Removes harmless future/conditional phrases before looking for claims. */
    private static final Pattern FUTURE = Pattern.compile(
            "(will|should|to|going to|expected to|about to|once it is|once it's|once|when it is|when it's|when|after|until|before)"
                    + "\\s+(be\\s+|get\\s+|is\\s+)?(delivered|picked up|ready|accepted|cancell?ed|on (its|the) way)");

    private static final Pattern CLAIM_DELIVERED = Pattern.compile("\\bdelivered\\b");
    private static final Pattern CLAIM_CANCELLED = Pattern.compile("\\bcancell?ed\\b");
    private static final Pattern CLAIM_PICKED_UP = Pattern.compile("\\bpicked[ _]up\\b|\\bon (its|the) way to you\\b|\\bout for delivery\\b");
    private static final Pattern CLAIM_READY = Pattern.compile("\\bready\\b");

    private AnswerGuard() {
    }

    public static boolean isConsistent(String answer, OrderStatus actual) {
        if (answer == null || answer.isBlank() || answer.length() > MAX_LENGTH) {
            return false;
        }
        String text = FUTURE.matcher(answer.toLowerCase(Locale.ROOT)).replaceAll(" ");
        if (actual != OrderStatus.DELIVERED && CLAIM_DELIVERED.matcher(text).find()) {
            return false;
        }
        if (actual != OrderStatus.CANCELLED && CLAIM_CANCELLED.matcher(text).find()) {
            return false;
        }
        if (actual.isBeforeReady() || actual == OrderStatus.READY) {
            if (CLAIM_PICKED_UP.matcher(text).find()) {
                return false;
            }
        }
        if (actual.isBeforeReady() && CLAIM_READY.matcher(text).find()) {
            return false;
        }
        // Also refuse an answer naming a status code that is not the real one, e.g. "Status: DELIVERED".
        for (OrderStatus s : OrderStatus.values()) {
            if (s != actual && answer.contains(s.name())) {
                return false;
            }
        }
        return true;
    }
}
