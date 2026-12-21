package com.tomato.live.order;

import com.tomato.live.auth.Role;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.tomato.live.auth.Role.ADMIN;
import static com.tomato.live.auth.Role.CUSTOMER;
import static com.tomato.live.auth.Role.RESTAURANT;
import static com.tomato.live.auth.Role.RIDER;
import static com.tomato.live.order.OrderStatus.ACCEPTED;
import static com.tomato.live.order.OrderStatus.CANCELLED;
import static com.tomato.live.order.OrderStatus.DELIVERED;
import static com.tomato.live.order.OrderStatus.PICKED_UP;
import static com.tomato.live.order.OrderStatus.PLACED;
import static com.tomato.live.order.OrderStatus.READY;

/**
 * The ONLY place that says which status changes are legal and who may make them.
 * Anything not in this table is illegal (409). Ownership ("that restaurant", "the assigned rider")
 * is checked by OrderService against the order row.
 */
public final class OrderStateMachine {

    public record Transition(OrderStatus from, OrderStatus to, Set<Role> allowedRoles) {
    }

    private static final List<Transition> TABLE = List.of(
            new Transition(PLACED, ACCEPTED, Set.of(RESTAURANT)),        // also needs payment
            new Transition(ACCEPTED, READY, Set.of(RESTAURANT)),         // creates the dispatch job
            new Transition(READY, PICKED_UP, Set.of(RIDER)),             // assigned rider only
            new Transition(PICKED_UP, DELIVERED, Set.of(RIDER)),         // assigned rider only
            new Transition(PLACED, CANCELLED, Set.of(CUSTOMER, RESTAURANT, ADMIN)),
            new Transition(ACCEPTED, CANCELLED, Set.of(RESTAURANT, ADMIN)),
            new Transition(READY, CANCELLED, Set.of(RESTAURANT, ADMIN))
            // Nobody may cancel after PICKED_UP: the food is already on the road.
    );

    private OrderStateMachine() {
    }

    /** O(table size) = O(1): the table has 7 rows. */
    public static Optional<Transition> find(OrderStatus from, OrderStatus to) {
        return TABLE.stream().filter(t -> t.from() == from && t.to() == to).findFirst();
    }

    public static List<Transition> table() {
        return TABLE;
    }
}
