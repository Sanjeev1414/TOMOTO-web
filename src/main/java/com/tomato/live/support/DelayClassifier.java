package com.tomato.live.support;

import com.tomato.live.order.Order;
import com.tomato.live.tracking.EtaCalculator;

import java.time.Duration;
import java.time.Instant;

/**
 * Plain Java rules, no AI: looks at the order's timestamps and says why it is late (or ON_TIME).
 * Thresholds are explicit constants so ops can read and tune them. O(1) per order.
 */
public final class DelayClassifier {

    /** Facts beyond the order row that the rules need. */
    public record Signals(int expiredOffers, boolean hasPendingOffer) {
    }

    public record Assessment(DelayReason reason, boolean late, String explanation) {
    }

    static final Duration PAYMENT_GRACE = Duration.ofMinutes(2);
    static final Duration RESTAURANT_ACCEPT_GRACE = Duration.ofMinutes(5);
    static final Duration PREP_GRACE = Duration.ofMinutes(5);
    static final Duration FIND_RIDER_GRACE = Duration.ofMinutes(2);
    static final Duration RIDER_PICKUP_GRACE = Duration.ofMinutes(15);
    static final Duration DELIVERY_GRACE = Duration.ofMinutes(5);

    private DelayClassifier() {
    }

    public static Assessment classify(Order o, Signals signals, Instant now) {
        return switch (o.status()) {
            case PLACED -> placed(o, now);
            case ACCEPTED -> accepted(o, now);
            case READY -> ready(o, signals, now);
            case PICKED_UP -> pickedUp(o, now);
            case DELIVERED -> delivered(o);
            case CANCELLED -> onTime("The order was cancelled.");
        };
    }

    private static Assessment placed(Order o, Instant now) {
        if (!o.paid()) {
            return older(o.createdAt(), now, PAYMENT_GRACE)
                    ? late(DelayReason.PAYMENT_PENDING, "Payment has not been confirmed yet.")
                    : onTime("Waiting for payment confirmation.");
        }
        return older(o.paidAt(), now, RESTAURANT_ACCEPT_GRACE)
                ? late(DelayReason.RESTAURANT_SLOW, "The restaurant has not accepted the paid order yet.")
                : onTime("Waiting for the restaurant to accept.");
    }

    private static Assessment accepted(Order o, Instant now) {
        Duration expectedPrep = Duration.ofMinutes(o.prepMinutes()).plus(PREP_GRACE);
        return older(o.acceptedAt(), now, expectedPrep)
                ? late(DelayReason.RESTAURANT_SLOW, "Food preparation is taking longer than the restaurant's usual "
                + o.prepMinutes() + " minutes.")
                : onTime("The restaurant is preparing the food.");
    }

    private static Assessment ready(Order o, Signals s, Instant now) {
        if (o.riderId() != null) {
            return older(o.assignedAt(), now, RIDER_PICKUP_GRACE)
                    ? late(DelayReason.RIDER_DELAYED, "The rider is taking longer than expected to reach the restaurant.")
                    : onTime("A rider is on the way to the restaurant.");
        }
        if (s.expiredOffers() > 0) {
            return late(DelayReason.RIDERS_NOT_RESPONDING,
                    s.expiredOffers() + " rider offer(s) expired without an answer; offering to the next rider.");
        }
        return older(o.readyAt(), now, FIND_RIDER_GRACE)
                ? late(DelayReason.NO_RIDER_AVAILABLE, "No free rider is available near the restaurant right now.")
                : onTime(s.hasPendingOffer() ? "A nearby rider has been offered the order." : "Looking for a nearby rider.");
    }

    private static Assessment pickedUp(Order o, Instant now) {
        long travelSeconds = Math.round(o.pickup().distanceTo(o.drop()) * EtaCalculator.ROAD_FACTOR
                / (EtaCalculator.AVG_SPEED_KMH * 1000 / 3600));
        Duration expected = Duration.ofSeconds(travelSeconds).plus(DELIVERY_GRACE);
        return older(o.pickedUpAt(), now, expected)
                ? late(DelayReason.RIDER_DELAYED, "The rider is taking longer than expected to reach you.")
                : onTime("The rider is on the way to you.");
    }

    private static Assessment delivered(Order o) {
        if (o.readyAt() != null && o.acceptedAt() != null
                && Duration.between(o.acceptedAt(), o.readyAt()).compareTo(Duration.ofMinutes(o.prepMinutes()).plus(PREP_GRACE)) > 0) {
            return late(DelayReason.RESTAURANT_SLOW, "Delivered; preparation took longer than usual.");
        }
        if (o.readyAt() != null && o.assignedAt() != null
                && Duration.between(o.readyAt(), o.assignedAt()).compareTo(FIND_RIDER_GRACE) > 0) {
            return late(DelayReason.NO_RIDER_AVAILABLE, "Delivered; finding a rider took longer than usual.");
        }
        return onTime("Delivered.");
    }

    private static boolean older(Instant since, Instant now, Duration grace) {
        return since != null && Duration.between(since, now).compareTo(grace) > 0;
    }

    private static Assessment late(DelayReason reason, String why) {
        return new Assessment(reason, true, why);
    }

    private static Assessment onTime(String why) {
        return new Assessment(DelayReason.ON_TIME, false, why);
    }
}
