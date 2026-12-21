package com.tomato.live.location;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.auth.Role;
import com.tomato.live.common.ApiException;
import com.tomato.live.common.GeoPoint;
import com.tomato.live.tracking.TrackingEvent;
import com.tomato.live.tracking.TrackingPublisher;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A ping touches only Redis: 1 pipelined round trip to store it (+1 to publish, only if the rider
 * is carrying orders). Zero Postgres queries per ping; that is how location writes scale.
 */
@Service
public class LocationService {

    public record PingResult(UUID riderId, double lat, double lng, Instant recordedAt, int activeOrders) {
    }

    private final RiderLocationStore store;
    private final TrackingPublisher tracking;
    private final Clock clock;

    public LocationService(RiderLocationStore store, TrackingPublisher tracking, Clock clock) {
        this.store = store;
        this.tracking = tracking;
        this.clock = clock;
    }

    public PingResult ping(CurrentUser user, UUID riderId, GeoPoint point) {
        if (!(user.is(Role.RIDER) && user.id().equals(riderId))) {
            throw ApiException.forbidden("A rider can only post their own location");
        }
        Set<String> activeOrders = store.save(riderId, point);
        Instant now = clock.instant();
        List<TrackingEvent> events = activeOrders.stream()
                .map(orderId -> TrackingEvent.location(UUID.fromString(orderId), riderId, point.lat(), point.lng(), now))
                .toList();
        tracking.publishNow(events);
        return new PingResult(riderId, point.lat(), point.lng(), now, activeOrders.size());
    }
}
