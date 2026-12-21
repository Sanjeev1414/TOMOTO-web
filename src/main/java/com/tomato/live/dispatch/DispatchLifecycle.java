package com.tomato.live.dispatch;

import com.tomato.live.common.AfterCommit;
import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.order.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * What dispatch must do when an order changes status. Called by OrderService INSIDE its transaction,
 * while the order row is locked (lock order: order -> offer -> rider).
 */
@Component
public class DispatchLifecycle {

    private final DispatchJobRepository jobs;
    private final OfferRepository offers;
    private final RiderRepository riders;
    private final DispatchWakeup wakeup;
    private final DispatchTuning tuning;
    private final RiderLocationStore locations;

    public DispatchLifecycle(DispatchJobRepository jobs, OfferRepository offers, RiderRepository riders,
                             DispatchWakeup wakeup, DispatchTuning tuning, RiderLocationStore locations) {
        this.jobs = jobs;
        this.offers = offers;
        this.riders = riders;
        this.wakeup = wakeup;
        this.tuning = tuning;
        this.locations = locations;
    }

    /** READY: save the job in the same transaction (cannot be lost), wake a worker after commit. */
    public void onReady(Order order) {
        jobs.enqueue(order.id(), tuning.initialRadiusM());
        AfterCommit.run(wakeup::wakeNow);
    }

    /** DELIVERED: give the rider's slot back exactly once (the UPDATE only matches an ACCEPTED offer). */
    public void onDelivered(Order order) {
        offers.completeAccepted(order.id()).ifPresent(riderId -> {
            riders.decrementLoad(riderId);
            AfterCommit.run(() -> locations.removeActiveOrder(riderId, order.id()));
        });
    }

    /** CANCELLED: close a pending or accepted offer and free its slot. The worker deletes the job later. */
    public void onCancelled(Order order) {
        List<UUID> freed = offers.closeLive(order.id());
        for (UUID riderId : freed) {
            riders.decrementLoad(riderId);
            AfterCommit.run(() -> locations.removeActiveOrder(riderId, order.id()));
        }
    }
}
