package com.tomato.live.unit;

import com.tomato.live.common.GeoPoint;
import com.tomato.live.order.OrderDtos.Eta;
import com.tomato.live.order.OrderStatus;
import com.tomato.live.tracking.EtaCalculator;
import com.tomato.live.tracking.EtaCalculator.EtaInput;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class EtaCalculatorTest {

    private static final GeoPoint RESTAURANT = new GeoPoint(12.9716, 77.5946);
    private static final GeoPoint CUSTOMER = RESTAURANT.offsetMeters(3000, 0);
    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");

    @Test
    void pickedUpEtaIsDistanceTimesRoadFactorOverSpeed() {
        EtaInput in = new EtaInput(OrderStatus.PICKED_UP, RESTAURANT, CUSTOMER, 15, NOW, UUID.randomUUID());
        Eta eta = EtaCalculator.estimate(in, RESTAURANT, NOW);
        double expected = 3000 * 1.3 / (25.0 * 1000 / 3600); // ~561.6 s
        assertThat((double) eta.seconds()).isCloseTo(expected, within(5.0));
        assertThat(eta.phase()).isEqualTo("on_the_way");
        assertThat(eta.note()).contains("Estimate");
    }

    @Test
    void etaFallsAsTheRiderGetsCloser() {
        EtaInput in = new EtaInput(OrderStatus.PICKED_UP, RESTAURANT, CUSTOMER, 15, NOW, UUID.randomUUID());
        long far = EtaCalculator.estimate(in, RESTAURANT.offsetMeters(500, 0), NOW).seconds();
        long near = EtaCalculator.estimate(in, RESTAURANT.offsetMeters(2500, 0), NOW).seconds();
        assertThat(near).isLessThan(far);
    }

    @Test
    void addsRemainingPrepTimeBeforeReady() {
        Instant acceptedFiveMinutesAgo = NOW.minusSeconds(300);
        EtaInput preparing = new EtaInput(OrderStatus.ACCEPTED, RESTAURANT, CUSTOMER, 15, acceptedFiveMinutesAgo, null);
        EtaInput ready = new EtaInput(OrderStatus.READY, RESTAURANT, CUSTOMER, 15, acceptedFiveMinutesAgo, null);
        long withPrep = EtaCalculator.estimate(preparing, null, NOW).seconds();
        long noPrep = EtaCalculator.estimate(ready, null, NOW).seconds();
        assertThat(withPrep - noPrep).isEqualTo(600); // 15 min prep - 5 min elapsed
    }

    @Test
    void noEtaForFinishedOrders() {
        EtaInput delivered = new EtaInput(OrderStatus.DELIVERED, RESTAURANT, CUSTOMER, 15, NOW, UUID.randomUUID());
        assertThat(EtaCalculator.estimate(delivered, CUSTOMER, NOW)).isNull();
    }
}
