package com.tomato.live.unit;

import com.tomato.live.cart.BillCalculator;
import com.tomato.live.cart.BillCalculator.Bill;
import com.tomato.live.cart.BillCalculator.Coupon;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class BillCalculatorTest {

    private static final Coupon WELCOME50 = new Coupon("WELCOME50", "50% OFF up to ₹100", "PERCENT",
            new BigDecimal("50"), new BigDecimal("100"), new BigDecimal("149"), true);
    private static final Coupon FLAT75 = new Coupon("FLAT75", "Flat ₹75 OFF", "FLAT",
            new BigDecimal("75"), null, new BigDecimal("399"), false);
    private static final Coupon FREE = new Coupon("FREEDELIVERY", "Free delivery", "FREE_DELIVERY",
            BigDecimal.ZERO, null, BigDecimal.ZERO, true);

    @Test
    void noCoupon() {
        Bill b = BillCalculator.calculate(new BigDecimal("300"), 1500, null, false);
        assertThat(b.deliveryFee()).isEqualByComparingTo("25");          // within 2 km
        assertThat(b.taxes()).isEqualByComparingTo("15");                // 5% of 300
        assertThat(b.total()).isEqualByComparingTo("340");
    }

    @Test
    void percentCouponIsCapped() {
        Bill b = BillCalculator.calculate(new BigDecimal("400"), 1000, WELCOME50, false);
        assertThat(b.discount()).isEqualByComparingTo("100");            // 50% = 200, capped at 100
        assertThat(b.taxes()).isEqualByComparingTo("15");                // 5% of 300
        assertThat(b.total()).isEqualByComparingTo("340");               // 300 + 25 + 15
        assertThat(b.coupon().applied()).isTrue();
    }

    @Test
    void flatCouponNeedsMinimumOrder() {
        Bill b = BillCalculator.calculate(new BigDecimal("350"), 1000, FLAT75, false);
        assertThat(b.discount()).isEqualByComparingTo("0");
        assertThat(b.coupon().applied()).isFalse();
        assertThat(b.coupon().message()).contains("Add ₹49 more");
    }

    @Test
    void firstOrderCouponRefusedForReturningCustomer() {
        Bill b = BillCalculator.calculate(new BigDecimal("400"), 1000, WELCOME50, true);
        assertThat(b.coupon().applied()).isFalse();
        assertThat(b.coupon().message()).contains("first order");
    }

    @Test
    void freeDeliveryAndDistanceFee() {
        assertThat(BillCalculator.calculate(new BigDecimal("200"), 4500, null, false).deliveryFee())
                .isEqualByComparingTo("43");                                // 25 + 3 km x 6
        assertThat(BillCalculator.calculate(new BigDecimal("200"), 20000, null, false).deliveryFee())
                .isEqualByComparingTo("70");                                // capped
        assertThat(BillCalculator.calculate(new BigDecimal("200"), 4500, FREE, false).deliveryFee())
                .isEqualByComparingTo("0");
    }
}
