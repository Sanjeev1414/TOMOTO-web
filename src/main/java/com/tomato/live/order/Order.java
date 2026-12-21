package com.tomato.live.order;

import com.tomato.live.common.GeoPoint;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One row of the orders table. Internal only: controllers return OrderResponse, never this. */
public record Order(
        UUID id,
        UUID customerId,
        UUID restaurantId,
        UUID riderId,
        OrderStatus status,
        BigDecimal total,
        boolean paid,
        String itemsJson,
        GeoPoint pickup,
        GeoPoint drop,
        int prepMinutes,
        UUID batchId,
        boolean demo,
        String requestHash,
        Instant createdAt,
        Instant paidAt,
        Instant acceptedAt,
        Instant readyAt,
        Instant firstOfferAt,
        Instant assignedAt,
        Instant pickedUpAt,
        Instant deliveredAt,
        Instant cancelledAt,
        Bill bill) {

    /** Itemised bill. Orders from POST /api/orders: subtotal = total, other parts 0. */
    public record Bill(BigDecimal subtotal, BigDecimal discount, BigDecimal deliveryFee, BigDecimal taxes,
                       String couponCode) {
    }
}
