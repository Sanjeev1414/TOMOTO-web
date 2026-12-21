package com.tomato.live.unit;

import com.tomato.live.common.GeoPoint;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderStatus;
import com.tomato.live.support.DelayClassifier;
import com.tomato.live.support.DelayClassifier.Signals;
import com.tomato.live.support.DelayReason;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DelayClassifierTest {

    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");
    private static final Signals NONE = new Signals(0, false);

    private static Order order(OrderStatus status, boolean paid, Instant created, Instant paidAt, Instant accepted,
                               Instant ready, UUID rider, Instant assigned, Instant pickedUp) {
        GeoPoint pickup = new GeoPoint(12.97, 77.59);
        return new Order(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), rider, status, BigDecimal.TEN, paid,
                "[]", pickup, pickup.offsetMeters(2000, 0), 15, null, false, "h", created, paidAt, accepted, ready, null,
                assigned, pickedUp, null, null, null);
    }

    private static Instant ago(long minutes) {
        return NOW.minusSeconds(minutes * 60);
    }

    @Test
    void unpaidForLongIsPaymentPending() {
        Order o = order(OrderStatus.PLACED, false, ago(5), null, null, null, null, null, null);
        assertThat(DelayClassifier.classify(o, NONE, NOW).reason()).isEqualTo(DelayReason.PAYMENT_PENDING);
    }

    @Test
    void slowPrepIsRestaurantSlow() {
        Order o = order(OrderStatus.ACCEPTED, true, ago(40), ago(39), ago(30), null, null, null, null);
        assertThat(DelayClassifier.classify(o, NONE, NOW).reason()).isEqualTo(DelayReason.RESTAURANT_SLOW);
    }

    @Test
    void readyWithExpiredOffersIsRidersNotResponding() {
        Order o = order(OrderStatus.READY, true, ago(30), ago(29), ago(25), ago(3), null, null, null);
        assertThat(DelayClassifier.classify(o, new Signals(2, false), NOW).reason())
                .isEqualTo(DelayReason.RIDERS_NOT_RESPONDING);
    }

    @Test
    void readyWithNoOffersForLongIsNoRiderAvailable() {
        Order o = order(OrderStatus.READY, true, ago(30), ago(29), ago(25), ago(5), null, null, null);
        assertThat(DelayClassifier.classify(o, NONE, NOW).reason()).isEqualTo(DelayReason.NO_RIDER_AVAILABLE);
    }

    @Test
    void longRideIsRiderDelayed() {
        Order o = order(OrderStatus.PICKED_UP, true, ago(60), ago(59), ago(55), ago(40), UUID.randomUUID(), ago(39), ago(30));
        assertThat(DelayClassifier.classify(o, NONE, NOW).reason()).isEqualTo(DelayReason.RIDER_DELAYED);
    }

    @Test
    void freshOrderIsOnTime() {
        Order o = order(OrderStatus.ACCEPTED, true, ago(3), ago(3), ago(2), null, null, null, null);
        var a = DelayClassifier.classify(o, NONE, NOW);
        assertThat(a.reason()).isEqualTo(DelayReason.ON_TIME);
        assertThat(a.late()).isFalse();
    }
}
