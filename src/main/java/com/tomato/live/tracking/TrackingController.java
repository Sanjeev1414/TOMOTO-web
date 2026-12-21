package com.tomato.live.tracking;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.order.OrderRepository;
import com.tomato.live.order.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@RestController
@Tag(name = "Live tracking")
public class TrackingController {

    private final OrderService orderService;
    private final OrderRepository orders;
    private final TrackingHub hub;

    public TrackingController(OrderService orderService, OrderRepository orders, TrackingHub hub) {
        this.orderService = orderService;
        this.orders = orders;
        this.hub = hub;
    }

    @GetMapping(value = "/api/orders/{orderId}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Server-Sent Events: 'snapshot' first, then 'status', 'rider_assigned', 'location' "
            + "(each with a fresh ETA) and a 'heartbeat' every 15 s. Token via Authorization header or ?access_token=.")
    public SseEmitter track(@PathVariable UUID orderId, CurrentUser user) {
        orderService.get(user, orderId); // 404 / 403 checks happen before the stream opens
        return hub.subscribe(orderId, () -> orders.findById(orderId).orElseThrow());
    }
}
