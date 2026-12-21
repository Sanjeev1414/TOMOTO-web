package com.tomato.live.dispatch;

import com.tomato.live.dispatch.DispatchJobRepository.Job;
import com.tomato.live.dispatch.DispatchMatcher.Match;
import com.tomato.live.dispatch.OfferRepository.Offer;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderRepository;
import com.tomato.live.order.OrderStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;

/**
 * ONE dispatch step = ONE transaction. Lock order is always job -> order -> offer -> rider,
 * the same order every other code path uses, so two transactions can never deadlock.
 * <p>
 * claim job -> lock order -> stop if not READY or already assigned -> expire an old offer and
 * give back its slot -> pick a rider -> load + 1 -> insert offer -> run the job again when the offer expires.
 */
@Service
public class DispatchService {

    /** What the worker should do next. */
    public record Outcome(boolean claimedJob, Instant nextRunAt) {
        static Outcome noJob() {
            return new Outcome(false, null);
        }

        static Outcome finished() {
            return new Outcome(true, null);
        }

        static Outcome runAgainAt(Instant at) {
            return new Outcome(true, at);
        }
    }

    private final TransactionTemplate tx;
    private final DispatchJobRepository jobs;
    private final OrderRepository orders;
    private final OfferRepository offers;
    private final RiderRepository riders;
    private final DispatchMatcher matcher;
    private final DecisionLog decisionLog;
    private final DispatchTuning tuning;

    public DispatchService(TransactionTemplate tx, DispatchJobRepository jobs, OrderRepository orders,
                           OfferRepository offers, RiderRepository riders, DispatchMatcher matcher,
                           DecisionLog decisionLog, DispatchTuning tuning) {
        this.tx = tx;
        this.jobs = jobs;
        this.orders = orders;
        this.offers = offers;
        this.riders = riders;
        this.matcher = matcher;
        this.decisionLog = decisionLog;
        this.tuning = tuning;
    }

    public Outcome processOneJob() {
        return tx.execute(status -> {
            Optional<Job> claimed = jobs.claimDue();                       // 1. lock the job (SKIP LOCKED)
            if (claimed.isEmpty()) {
                return Outcome.noJob();
            }
            Job job = claimed.get();
            Order order = orders.lockById(job.orderId()).orElse(null);      // 2. lock the order
            if (order == null || order.status() != OrderStatus.READY || order.riderId() != null) {
                jobs.delete(job.orderId());                                // 3. nothing left to do
                return Outcome.finished();
            }
            Optional<Offer> pending = offers.findPendingForOrder(order.id());
            if (pending.isPresent()) {
                Offer offer = pending.get();
                if (!offers.isExpired(offer.id())) {                       // woke early: come back at expiry
                    jobs.reschedule(order.id(), offer.expiresAt(), job.radiusM(), job.attempts());
                    return Outcome.runAgainAt(offer.expiresAt());
                }
                if (offers.expire(offer.id()) == 1) {                      // 4. expire + give the slot back once
                    riders.decrementLoad(offer.riderId());
                    orders.insertEvent(order.id(), null, "OFFER_EXPIRED", offer.riderId(), null, "rider did not answer in time");
                }
            }
            return offerToNextRider(job, order);
        });
    }

    private Outcome offerToNextRider(Job job, Order order) {
        Match match = matcher.pick(order, job.radiusM());                  // 5. pick (locks the rider row)
        if (!match.found()) {
            int widerRadius = tuning.widen(job.radiusM());
            if (job.attempts() % 10 == 0 || widerRadius != job.radiusM()) {
                decisionLog.noRider(order, match, job.radiusM());
            }
            Instant retryAt = jobs.retryLater(order.id(), tuning.retryDelayMs(), widerRadius, job.attempts() + 1);
            return Outcome.runAgainAt(retryAt);
        }
        riders.incrementLoad(match.riderId());                             // 6. reserve a slot
        Offer offer = offers.insertPending(order.id(), match.riderId(), match.distanceM(), tuning.offerTtlSeconds()); // 7.
        orders.markFirstOffer(order.id());
        decisionLog.offered(order, match, offer.id(), job.radiusM());
        jobs.reschedule(order.id(), offer.expiresAt(), job.radiusM(), job.attempts() + 1); // 8. check again at expiry
        return Outcome.runAgainAt(offer.expiresAt());
    }
}
