package com.tomato.live.unit;

import com.tomato.live.order.OrderStatus;
import com.tomato.live.support.AnswerGuard;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AnswerGuardTest {

    @Test
    void acceptsAnAnswerMatchingTheRealStatus() {
        assertThat(AnswerGuard.isConsistent("Your rider has picked up your order and is on the way to you.",
                OrderStatus.PICKED_UP)).isTrue();
    }

    @Test
    void allowsFutureTense() {
        assertThat(AnswerGuard.isConsistent("It will be delivered in about 8 minutes.", OrderStatus.PICKED_UP)).isTrue();
        assertThat(AnswerGuard.isConsistent("Your food should be ready soon.", OrderStatus.ACCEPTED)).isTrue();
    }

    @Test
    void rejectsAnInventedDeliveredStatus() {
        assertThat(AnswerGuard.isConsistent("Good news, your order has been delivered!", OrderStatus.PICKED_UP)).isFalse();
        assertThat(AnswerGuard.isConsistent("Status: DELIVERED", OrderStatus.READY)).isFalse();
    }

    @Test
    void rejectsClaimingPickupOrReadyTooEarly() {
        assertThat(AnswerGuard.isConsistent("Your rider picked up the food.", OrderStatus.READY)).isFalse();
        assertThat(AnswerGuard.isConsistent("Your food is ready.", OrderStatus.ACCEPTED)).isFalse();
    }

    @Test
    void rejectsInventedCancellationAndEmptyAnswers() {
        assertThat(AnswerGuard.isConsistent("Your order was cancelled.", OrderStatus.PLACED)).isFalse();
        assertThat(AnswerGuard.isConsistent("  ", OrderStatus.PLACED)).isFalse();
    }
}
