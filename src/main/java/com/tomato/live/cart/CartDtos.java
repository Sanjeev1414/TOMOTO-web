package com.tomato.live.cart;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.tomato.live.cart.BillCalculator.Bill;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class CartDtos {

    private CartDtos() {
    }

    /** quantity 0 removes the item. replace=true empties a cart from another restaurant first. */
    public record SetItem(@NotNull @JsonAlias("menuItemId") UUID menuItemId,
                          @NotNull @Min(0) @Max(20) Integer quantity,
                          Boolean replace) {
    }

    public record ApplyCoupon(@NotBlank @Size(max = 30) String code) {
    }

    public record CartLine(UUID menuItemId, String name, String emoji, boolean veg, BigDecimal unitPrice,
                           int quantity, BigDecimal lineTotal, boolean available) {
    }

    public record RestaurantRef(UUID id, String name, String emoji, String area) {
    }

    public record Cart(RestaurantRef restaurant, List<CartLine> items, int itemCount, Bill bill,
                       DeliverTo deliverTo, boolean canCheckout) {
        public static Cart empty() {
            return new Cart(null, List.of(), 0, null, null, false);
        }
    }

    public record DeliverTo(String label, String line, String area) {
    }

    public record CouponView(String code, String title, String description, boolean eligible, String message) {
    }
}
