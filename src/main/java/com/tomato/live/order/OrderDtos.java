package com.tomato.live.order;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Request/response bodies for orders. JSON is snake_case; @JsonAlias also accepts camelCase,
 * because the brief does not fix the request bodies (see docs/DECISIONS.md).
 */
public final class OrderDtos {

    private OrderDtos() {
    }

    public record LatLng(
            @NotNull @DecimalMin("-90") @DecimalMax("90") @JsonAlias("latitude") Double lat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") @JsonAlias({"lon", "longitude"}) Double lng) {
    }

    public record ItemRequest(
            @JsonAlias({"menuItemId", "item_id", "itemId", "id"}) UUID menuItemId,
            @Size(max = 100) String name,
            @Min(1) @Max(20) @JsonAlias({"qty", "count"}) Integer quantity) {
    }

    public record CreateOrderRequest(
            @NotNull @JsonAlias("restaurantId") UUID restaurantId,
            @Valid @Size(max = 50) List<ItemRequest> items,
            @Valid @JsonAlias({"drop", "dropoff_location", "dropoffLocation", "delivery", "delivery_location",
                    "deliveryLocation", "address"}) LatLng dropoff) {
    }

    public record StatusChangeRequest(
            @NotBlank @Size(max = 20) @JsonAlias({"to", "new_status", "newStatus"}) String status,
            @Size(max = 300) String reason) {
    }

    public record ItemLine(UUID menuItemId, String name, int quantity, BigDecimal unitPrice, BigDecimal lineTotal) {
    }

    public record Eta(long seconds, Instant at, String phase, String note) {
    }

    public record OrderResponse(
            UUID id,
            String status,
            BigDecimal total,
            String currency,
            boolean paid,
            UUID customerId,
            UUID restaurantId,
            UUID riderId,
            List<ItemLine> items,
            LatLng pickup,
            LatLng dropoff,
            LatLng riderLocation,
            Eta eta,
            Instant createdAt,
            Instant paidAt,
            Instant acceptedAt,
            Instant readyAt,
            Instant firstOfferAt,
            Instant assignedAt,
            Instant pickedUpAt,
            Instant deliveredAt,
            Instant cancelledAt,
            BigDecimal subtotal,
            BigDecimal discount,
            BigDecimal deliveryFee,
            BigDecimal taxes,
            String couponCode) {
    }
}
