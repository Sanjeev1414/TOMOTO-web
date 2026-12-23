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
    @Operation(summary = "Orders, newest first, 10 per page. status: one status or ACTIVE; today=true: since midnight; year=2026")
    public Map<String, Object> orders(
            @RequestParam(required = false) @Pattern(regexp = "PLACED|ACCEPTED|READY|PICKED_UP|DELIVERED|CANCELLED|ACTIVE") String status,
            @RequestParam(required = false) @Size(max = 60) String q,
            @RequestParam(defaultValue = "false") boolean today,
            @RequestParam(required = false) @Min(2000) @Max(2100) Integer year,
            @RequestParam(name = "include_test", defaultValue = "false") boolean includeTest,
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        PageRequest p = new PageRequest(page, size);
        return p.body("orders", admin.orders(status, q, today, year, includeTest, p),
                admin.countOrders(status, q, today, year, includeTest));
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
    @Operation(summary = "Riders, busiest first, 10 per page. busy=true: only riders with load > 0")
    public Map<String, Object> riders(@RequestParam(name = "include_test", defaultValue = "false") boolean includeTest,
                                      @RequestParam(defaultValue = "false") boolean busy,
                                      @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
                                      @RequestParam(defaultValue = "10") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        PageRequest p = new PageRequest(page, size);
        // Online status lives in Redis: one ZSCORE per row of THIS page only (at most 50).
        List<Map<String, Object>> rows = admin.riders(includeTest, busy, p).stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>(r);
            m.put("online", locations.isOnline((UUID) r.get("id")));
            return m;
        }).toList();
        return p.body("riders", rows, admin.countRiders(includeTest, busy));
    }

    @GetMapping("/restaurants")
    @Operation(summary = "Restaurants, most orders today first, 10 per page")
    public Map<String, Object> restaurants(@RequestParam(name = "include_test", defaultValue = "false") boolean includeTest,
                                           @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
                                           @RequestParam(defaultValue = "10") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        PageRequest p = new PageRequest(page, size);
        return p.body("restaurants", admin.restaurants(includeTest, p), admin.countRestaurants(includeTest));
    }

    @GetMapping("/customers")
    @Operation(summary = "Customers, newest first, 10 per page. year: joined in that year")
    public Map<String, Object> customers(@RequestParam(name = "include_test", defaultValue = "false") boolean includeTest,
                                         @RequestParam(required = false) @Min(2000) @Max(2100) Integer year,
                                         @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
                                         @RequestParam(defaultValue = "10") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        PageRequest p = new PageRequest(page, size);
        return p.body("customers", admin.customers(includeTest, year, p), admin.countCustomers(includeTest, year));
    }

    @GetMapping("/payments")
    @Operation(summary = "Payment webhook events, newest first, 10 per page. year: received in that year")
    public Map<String, Object> payments(@RequestParam(required = false) @Min(2000) @Max(2100) Integer year,
                                        @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
                                        @RequestParam(defaultValue = "10") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        PageRequest p = new PageRequest(page, size);
        return p.body("payments", admin.payments(year, p), admin.countPayments(year));
    }

    @GetMapping("/years")
    @Operation(summary = "Years that have orders, newest first (for the year filter)")
    public Map<String, List<Integer>> years() {
        return Map.of("years", admin.years());
    }
}
