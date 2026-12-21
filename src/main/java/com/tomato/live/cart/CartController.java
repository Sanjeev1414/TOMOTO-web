package com.tomato.live.cart;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.cart.CartDtos.ApplyCoupon;
import com.tomato.live.cart.CartDtos.Cart;
import com.tomato.live.cart.CartDtos.CouponView;
import com.tomato.live.cart.CartDtos.SetItem;
import com.tomato.live.order.OrderDtos.OrderResponse;
import com.tomato.live.order.OrderMapper;
import com.tomato.live.order.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Cart & coupons")
public class CartController {

    private final CartService cart;
    private final OrderMapper mapper;

    public CartController(CartService cart, OrderMapper mapper) {
        this.cart = cart;
        this.mapper = mapper;
    }

    @GetMapping("/api/cart")
    @Operation(summary = "My cart with a server-calculated bill")
    public Cart view(CurrentUser user) {
        return cart.view(user);
    }

    @PutMapping("/api/cart/items")
    @Operation(summary = "Set an item's quantity (0 removes it). 409 CART_OTHER_RESTAURANT unless replace=true.")
    public Cart setItem(@Valid @RequestBody SetItem body, CurrentUser user) {
        return cart.setItem(user, body.menuItemId(), body.quantity(), Boolean.TRUE.equals(body.replace()));
    }

    @DeleteMapping("/api/cart")
    @Operation(summary = "Empty my cart")
    public Cart clear(CurrentUser user) {
        return cart.clear(user);
    }

    @PutMapping("/api/cart/coupon")
    @Operation(summary = "Apply a coupon: WELCOME50, FLAT75, FREEDELIVERY")
    public Cart applyCoupon(@Valid @RequestBody ApplyCoupon body, CurrentUser user) {
        return cart.applyCoupon(user, body.code());
    }

    @DeleteMapping("/api/cart/coupon")
    public Cart removeCoupon(CurrentUser user) {
        return cart.removeCoupon(user);
    }

    @GetMapping("/api/coupons")
    @Operation(summary = "Active coupons, with whether each one applies to my cart now")
    public Map<String, List<CouponView>> coupons(CurrentUser user) {
        return Map.of("coupons", cart.coupons(user));
    }

    @PostMapping("/api/cart/checkout")
    @Operation(summary = "Place the order from my cart (Idempotency-Key required). Returns the order: next step is payment.")
    public ResponseEntity<OrderResponse> checkout(@RequestHeader("Idempotency-Key") String key, CurrentUser user) {
        OrderService.CreateResult result = cart.checkout(user, key);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(mapper.toResponse(result.order()));
    }
}
