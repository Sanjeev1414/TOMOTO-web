package com.tomato.live.dispatch;

import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.location.RiderLocationStore.NearbyRider;
import com.tomato.live.order.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Finds the rider for an order:
 * 1. Redis: online riders near the restaurant, nearest first (riders silent for 60 s are dropped).
 * 2. Postgres: the first of them with a free slot, locked with FOR UPDATE SKIP LOCKED.
 * Redis answers "who is near?", Postgres answers "who is free?" and has the final say.
 */
@Component
public class DispatchMatcher {

    public record Match(UUID riderId, double distanceM, List<NearbyRider> candidates) {
        public boolean found() {
            return riderId != null;
        }
    }

    private final RiderLocationStore locations;
    private final RiderRepository riders;
    private final DispatchTuning tuning;

    public DispatchMatcher(RiderLocationStore locations, RiderRepository riders, DispatchTuning tuning) {
        this.locations = locations;
        this.riders = riders;
        this.tuning = tuning;
    }

    /** Must run inside the dispatch transaction: the chosen rider row stays locked until commit. */
    public Match pick(Order order, int radiusM) {
        List<NearbyRider> nearby = locations.findNearbyOnline(order.pickup(), radiusM, tuning.candidateLimit());
        List<UUID> ids = nearby.stream().map(NearbyRider::riderId).toList();
        UUID chosen = riders.lockBestAvailable(ids, order.id(), order.batchId(), order.restaurantId(), order.drop(),
                        order.demo())
                .orElse(null);
        double distance = nearby.stream().filter(n -> n.riderId().equals(chosen))
                .mapToDouble(NearbyRider::distanceM).findFirst().orElse(-1);
        return new Match(chosen, distance, nearby);
    }
}
