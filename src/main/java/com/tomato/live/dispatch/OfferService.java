package com.tomato.live.dispatch;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.auth.Role;
import com.tomato.live.common.AfterCommit;
import com.tomato.live.common.ApiException;
import com.tomato.live.dispatch.OfferRepository.Offer;
import com.tomato.live.dispatch.OfferRepository.RiderOffer;
import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderRepository;
import com.tomato.live.order.OrderStatus;
import com.tomato.live.tracking.TrackingEvent;
import com.tomato.live.tracking.TrackingPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Rider side of dispatch: list my offers, accept, reject. */
@Service
public class OfferService {

    public record AcceptResult(UUID offerId, UUID orderId, UUID riderId, String status, boolean alreadyAccepted) {
    }

    private final OfferRepository offers;
    private final OrderRepository orders;
    private final RiderRepository riders;
    private final DispatchJobRepository jobs;
    private final DispatchWakeup wakeup;
    private final RiderLocationStore locations;
    private final TrackingPublisher tracking;
    private final Clock clock;

    public OfferService(OfferRepository offers, OrderRepository orders, RiderRepository riders,
                        DispatchJobRepository jobs, DispatchWakeup wakeup, RiderLocationStore locations,
                        TrackingPublisher tracking, Clock clock) {
        this.offers = offers;
        this.orders = orders;
        this.riders = riders;
        this.jobs = jobs;
        this.wakeup = wakeup;
        this.locations = locations;
        this.tracking = tracking;
        this.clock = clock;
    }

    public List<RiderOffer> pendingOffers(CurrentUser user, UUID riderId) {
        requireSelfOrAdmin(user, riderId);
        return offers.pendingForRider(riderId);
    }

    /**
     * One transaction: lock the order, then the guarded UPDATE decides.
     * Late (expires_at passed by the DATABASE clock) or already closed = 0 rows = 409 OFFER_EXPIRED.
     * The worker expiring the offer takes the same order lock, so exactly one of them wins.
     * Does NOT touch the job row (the worker deletes it): keeps the lock order order -> offer, never job.
     */
    @Transactional
    public AcceptResult accept(CurrentUser user, UUID riderId, UUID offerId) {
        requireSelf(user, riderId);
        Offer offer = offers.findById(offerId)
                .filter(o -> o.riderId().equals(riderId))
                .orElseThrow(() -> ApiException.notFound("OFFER_NOT_FOUND", "No such offer for this rider"));
        Order order = orders.lockById(offer.orderId()).orElseThrow();
        Offer current = offers.findById(offerId).orElseThrow(); // re-read: it may have changed while we waited
        if ("ACCEPTED".equals(current.status())) {
            // Same rider pressed "accept" twice: return the same success again (idempotent).
            return new AcceptResult(offerId, order.id(), riderId, "ACCEPTED", true);
        }
        if (offers.accept(offerId, riderId) == 0) {
            throw ApiException.conflict("OFFER_EXPIRED", "This offer has expired or is no longer available",
                    Map.of("offer_status", current.status(), "expires_at", current.expiresAt().toString()));
        }
        orders.assignRider(order.id(), riderId);
        orders.insertEvent(order.id(), null, "RIDER_ASSIGNED", riderId, Role.RIDER, null);
        AfterCommit.run(() -> locations.addActiveOrder(riderId, order.id()));
        tracking.publishAfterCommit(TrackingEvent.riderAssigned(order.id(), riderId, clock.instant()));
        return new AcceptResult(offerId, order.id(), riderId, "ACCEPTED", false);
    }

    /** Bonus: a rider can say no instead of letting the offer time out; the order moves on at once. */
    @Transactional
    public Map<String, Object> reject(CurrentUser user, UUID riderId, UUID offerId) {
        requireSelf(user, riderId);
        Offer offer = offers.findById(offerId)
                .filter(o -> o.riderId().equals(riderId))
                .orElseThrow(() -> ApiException.notFound("OFFER_NOT_FOUND", "No such offer for this rider"));
        Order order = orders.lockById(offer.orderId()).orElseThrow();
        if (offers.reject(offerId, riderId).isEmpty()) {
            throw ApiException.conflict("OFFER_NOT_PENDING", "Only a pending offer can be rejected");
        }
        riders.decrementLoad(riderId);
        if (order.status() == OrderStatus.READY) {
            // After commit, in its own statement: touching the job here would break the lock order.
            AfterCommit.run(() -> {
                jobs.runNow(order.id());
                wakeup.wakeNow();
            });
        }
        return Map.of("offer_id", offerId, "status", "REJECTED");
    }

    private static void requireSelf(CurrentUser user, UUID riderId) {
        if (!(user.is(Role.RIDER) && user.id().equals(riderId))) {
            throw ApiException.forbidden("A rider can only act on their own offers");
        }
    }

    private static void requireSelfOrAdmin(CurrentUser user, UUID riderId) {
        if (!user.isAdmin()) {
            requireSelf(user, riderId);
        }
    }
}
