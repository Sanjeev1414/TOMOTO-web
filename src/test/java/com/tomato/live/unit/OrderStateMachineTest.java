package com.tomato.live.unit;

import com.tomato.live.auth.Role;
import com.tomato.live.order.OrderStateMachine;
import com.tomato.live.order.OrderStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStateMachineTest {

    @ParameterizedTest
    @CsvSource({
            "PLACED,ACCEPTED,RESTAURANT",
            "ACCEPTED,READY,RESTAURANT",
            "READY,PICKED_UP,RIDER",
            "PICKED_UP,DELIVERED,RIDER",
            "PLACED,CANCELLED,CUSTOMER",
            "PLACED,CANCELLED,RESTAURANT",
            "PLACED,CANCELLED,ADMIN",
            "ACCEPTED,CANCELLED,RESTAURANT",
            "ACCEPTED,CANCELLED,ADMIN",
            "READY,CANCELLED,RESTAURANT",
            "READY,CANCELLED,ADMIN"
    })
    void legalTransitionsAllowTheirRoles(OrderStatus from, OrderStatus to, Role role) {
        assertThat(OrderStateMachine.find(from, to)).isPresent()
                .get().extracting(OrderStateMachine.Transition::allowedRoles)
                .satisfies(roles -> assertThat(roles).contains(role));
    }

    @Test
    void everyOtherPairIsIllegal() {
        Set<String> legal = Set.of("PLACED>ACCEPTED", "ACCEPTED>READY", "READY>PICKED_UP", "PICKED_UP>DELIVERED",
                "PLACED>CANCELLED", "ACCEPTED>CANCELLED", "READY>CANCELLED");
        for (OrderStatus from : OrderStatus.values()) {
            for (OrderStatus to : OrderStatus.values()) {
                boolean expected = legal.contains(from + ">" + to);
                assertThat(OrderStateMachine.find(from, to).isPresent())
                        .as(from + " -> " + to).isEqualTo(expected);
            }
        }
    }

    @Test
    void customerCanOnlyCancelWhilePlaced() {
        assertThat(OrderStateMachine.find(OrderStatus.ACCEPTED, OrderStatus.CANCELLED).orElseThrow().allowedRoles())
                .doesNotContain(Role.CUSTOMER);
        assertThat(OrderStateMachine.find(OrderStatus.READY, OrderStatus.CANCELLED).orElseThrow().allowedRoles())
                .doesNotContain(Role.CUSTOMER);
    }

    @Test
    void nobodyCancelsAfterPickup() {
        assertThat(OrderStateMachine.find(OrderStatus.PICKED_UP, OrderStatus.CANCELLED)).isEmpty();
        assertThat(OrderStateMachine.find(OrderStatus.DELIVERED, OrderStatus.CANCELLED)).isEmpty();
    }
}
