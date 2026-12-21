package com.tomato.live.order;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.order.OrderDtos.CreateOrderRequest;
import com.tomato.live.order.OrderDtos.OrderResponse;
import com.tomato.live.order.OrderDtos.StatusChangeRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** HTTP only: read JSON, validate, call the service, return JSON. No business rules here. */
@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders")
public class OrderController {

    private final OrderService orderService;
    private final OrderMapper mapper;

    public OrderController(OrderService orderService, OrderMapper mapper) {
        this.orderService = orderService;
        this.mapper = mapper;
    }

    @PostMapping
    @Operation(summary = "Place an order (customer). Requires Idempotency-Key. 201 = created, 200 = replay of the same request.")
    public ResponseEntity<OrderResponse> create(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                                @Valid @RequestBody CreateOrderRequest body,
                                                CurrentUser user) {
        OrderService.CreateResult result = orderService.create(user, idempotencyKey, body);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .header("Idempotent-Replayed", String.valueOf(!result.created()))
                .body(mapper.toResponse(result.order()));
    }

    @GetMapping("/mine")
    @Operation(summary = "My orders (customer), newest first, with restaurant name and item summary")
    public Map<String, List<Map<String, Object>>> mine(CurrentUser user) {
        return Map.of("orders", orderService.myOrders(user));
    }

    @GetMapping("/{orderId}")
    @Operation(summary = "Get one order (its customer, restaurant, rider, or an admin)")
    public OrderResponse get(@PathVariable UUID orderId, CurrentUser user) {
        return mapper.toResponse(orderService.get(user, orderId));
    }

    @PostMapping("/{orderId}/status")
    @Operation(summary = "Change status. Body: {\"status\": \"ACCEPTED\"}. Illegal transition = 409, wrong role/owner = 403.")
    public OrderResponse changeStatus(@PathVariable UUID orderId, @Valid @RequestBody StatusChangeRequest body,
                                      CurrentUser user) {
        return mapper.toResponse(orderService.changeStatus(user, orderId, body));
    }

    @GetMapping("/{orderId}/timeline")
    @Operation(summary = "Every status change with time and actor")
    public Map<String, List<OrderRepository.OrderEvent>> timeline(@PathVariable UUID orderId, CurrentUser user) {
        return Map.of("events", orderService.timeline(user, orderId));
    }
}
