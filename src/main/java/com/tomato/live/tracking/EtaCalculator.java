package com.tomato.live.tracking;

import com.tomato.live.common.GeoPoint;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderDtos.Eta;
import com.tomato.live.order.OrderStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * ETA = remaining distance x 1.3 (roads are not straight) / average speed,
 * plus remaining food preparation time if the food is not READY yet.
 * It is an ESTIMATE, and the response says so. Pure function, O(1).
 */
public final class EtaCalculator {

    public static final double ROAD_FACTOR = 1.3;
    public static final double AVG_SPEED_KMH = 25.0;
    private static final double AVG_SPEED_MPS = AVG_SPEED_KMH * 1000 / 3600;
    public static final String NOTE = "Estimate: straight-line distance x 1.3 road factor at 25 km/h, plus remaining prep time";

    /** What the ETA needs to know about an order. Kept small so SSE connections can cache it. */
    public record EtaInput(OrderStatus status, GeoPoint pickup, GeoPoint drop, int prepMinutes,
                           Instant acceptedAt, UUID riderId) {

        public static EtaInput of(Order o) {
            return new EtaInput(o.status(), o.pickup(), o.drop(), o.prepMinutes(), o.acceptedAt(), o.riderId());
        }

        public EtaInput withStatus(OrderStatus newStatus, Instant at) {
            Instant accepted = newStatus == OrderStatus.ACCEPTED && acceptedAt == null ? at : acceptedAt;
            return new EtaInput(newStatus, pickup, drop, prepMinutes, accepted, riderId);
        }

        public EtaInput withRider(UUID newRiderId) {
            return new EtaInput(status, pickup, drop, prepMinutes, acceptedAt, newRiderId);
        }
    }

    private EtaCalculator() {
    }

    /** riderPosition may be null (no rider yet, or rider has not pinged). Returns null for finished orders. */
    public static Eta estimate(EtaInput in, GeoPoint riderPosition, Instant now) {
        if (in.status().isTerminal()) {
            return null;
        }
        double restaurantToCustomer = travelSeconds(in.pickup(), in.drop());
        long seconds;
        String phase;
        switch (in.status()) {
            case PLACED -> {
                seconds = Math.round(in.prepMinutes() * 60.0 + restaurantToCustomer);
                phase = "waiting_for_restaurant";
            }
            case ACCEPTED -> {
                long elapsed = in.acceptedAt() == null ? 0 : Duration.between(in.acceptedAt(), now).toSeconds();
                long prepLeft = Math.max(0, in.prepMinutes() * 60L - elapsed);
                seconds = Math.round(prepLeft + restaurantToCustomer);
                phase = "preparing";
            }
            case READY -> {
                double toRestaurant = in.riderId() != null && riderPosition != null
                        ? travelSeconds(riderPosition, in.pickup()) : 0;
                seconds = Math.round(toRestaurant + restaurantToCustomer);
                phase = in.riderId() == null ? "finding_rider" : "rider_to_restaurant";
            }
            default -> { // PICKED_UP
                GeoPoint from = riderPosition != null ? riderPosition : in.pickup();
                seconds = Math.round(travelSeconds(from, in.drop()));
                phase = "on_the_way";
            }
        }
        return new Eta(seconds, now.plusSeconds(seconds), phase, NOTE);
    }

    static double travelSeconds(GeoPoint from, GeoPoint to) {
        return from.distanceTo(to) * ROAD_FACTOR / AVG_SPEED_MPS;
    }
}
