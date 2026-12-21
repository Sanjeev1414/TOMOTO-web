package com.tomato.live.admin;

import com.tomato.live.common.ApiException;
import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.ops.OpsService;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderMapper;
import com.tomato.live.order.OrderRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Admin dashboard API. SecurityConfig: /api/admin/** needs ROLE_ADMIN. All lists are capped. */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin")
public class AdminController {

    private final AdminRepository admin;
    private final OpsService ops;
    private final OrderRepository orders;
    private final OrderMapper mapper;
    private final RiderLocationStore locations;

    public AdminController(AdminRepository admin, OpsService ops, OrderRepository orders, OrderMapper mapper,
                           RiderLocationStore locations) {
        this.admin = admin;
        this.ops = ops;
        this.orders = orders;
        this.mapper = mapper;
        this.locations = locations;
    }

    @GetMapping("/stats")
    @Operation(summary = "Overview: today's KPIs, counts, orders per hour, safety invariants, delay reasons")
    public Map<String, Object> stats(@RequestParam(name = "include_test", defaultValue = "false") boolean includeTest) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("today", admin.todayStats(includeTest));
        Map<String, Object> counts = new LinkedHashMap<>(admin.counts(includeTest));
        counts.put("online_riders", locations.onlineCount());
        body.put("counts", counts);
        body.put("orders_per_hour", admin.ordersPerHour(includeTest));
        body.put("safety", ops.invariants());
        body.put("delays", ops.delays());
        return body;
    }

    @GetMapping("/orders")
    public Map<String, Object> orders(
            @RequestParam(required = false) @Pattern(regexp = "PLACED|ACCEPTED|READY|PICKED_UP|DELIVERED|CANCELLED") String status,
            @RequestParam(required = false) @Size(max = 60) String q,
            @RequestParam(name = "include_test", defaultValue = "false") boolean includeTest,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int offset) {
        return Map.of("orders", admin.orders(status, q, includeTest, limit, offset));
    }

    @GetMapping("/orders/{id}")
    @Operation(summary = "Everything about one order: details, people, timeline, offers, why-this-rider log, payments")
    public Map<String, Object> order(@PathVariable UUID id) {
        Order order = orders.findById(id).orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("order", mapper.toResponse(order));
        body.put("people", admin.orderPeople(id));
        body.put("timeline", orders.timeline(id));
        body.put("offers", admin.offersForOrder(id));
        body.put("decisions", ops.decisions(id));
        body.put("payments", admin.paymentsForOrder(id));
        return body;
    }

    @GetMapping("/riders")
    public Map<String, List<Map<String, Object>>> riders(@RequestParam(name = "include_test", defaultValue = "false") boolean includeTest) {
        List<Map<String, Object>> rows = admin.riders(includeTest, 200).stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>(r);
            m.put("online", locations.isOnline((UUID) r.get("id")));
            return m;
        }).toList();
        return Map.of("riders", rows);
    }

    @GetMapping("/restaurants")
    public Map<String, List<Map<String, Object>>> restaurants(@RequestParam(name = "include_test", defaultValue = "false") boolean includeTest) {
        return Map.of("restaurants", admin.restaurants(includeTest, 200));
    }

    @GetMapping("/customers")
    public Map<String, List<Map<String, Object>>> customers(@RequestParam(name = "include_test", defaultValue = "false") boolean includeTest) {
        return Map.of("customers", admin.customers(includeTest, 200));
    }

    @GetMapping("/payments")
    public Map<String, List<Map<String, Object>>> payments() {
        return Map.of("payments", admin.payments(100));
    }
}
