package com.tomato.live.tracking;

import java.time.Instant;
import java.util.UUID;

/**
 * What travels over Redis pub/sub between "something changed" and the SSE connections.
 * type: "status" | "location" | "rider_assigned".
 */
public record TrackingEvent(String type, UUID orderId, String status, UUID riderId, Double lat, Double lng,
                            Instant at) {

    public static TrackingEvent status(UUID orderId, String status, UUID riderId, Instant at) {
        return new TrackingEvent("status", orderId, status, riderId, null, null, at);
    }

    public static TrackingEvent riderAssigned(UUID orderId, UUID riderId, Instant at) {
        return new TrackingEvent("rider_assigned", orderId, null, riderId, null, null, at);
    }

    public static TrackingEvent location(UUID orderId, UUID riderId, double lat, double lng, Instant at) {
        return new TrackingEvent("location", orderId, null, riderId, lat, lng, at);
    }
}
