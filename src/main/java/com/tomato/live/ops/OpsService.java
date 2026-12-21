package com.tomato.live.ops;

import com.tomato.live.dispatch.DecisionRepository;
import com.tomato.live.dispatch.DispatchJobRepository;
import com.tomato.live.dispatch.OfferRepository.OfferStats;
import com.tomato.live.location.RiderLocationStore;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderRepository;
import com.tomato.live.support.DelayClassifier;
import com.tomato.live.support.DelayClassifier.Assessment;
import com.tomato.live.support.DelayReason;
import com.tomato.live.tracking.TrackingHub;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class OpsService {

    static final int MAX_ORDERS_IN_REPORT = 5000;
    static final int MAX_MAP_ITEMS = 500;

    private final OpsRepository ops;
    private final OrderRepository orders;
    private final DecisionRepository decisions;
    private final DispatchJobRepository jobs;
    private final RiderLocationStore locations;
    private final TrackingHub hub;
    private final ObjectMapper json;
    private final Clock clock;

    public OpsService(OpsRepository ops, OrderRepository orders, DecisionRepository decisions,
                      DispatchJobRepository jobs, RiderLocationStore locations, TrackingHub hub,
                      ObjectMapper json, Clock clock) {
        this.ops = ops;
        this.orders = orders;
        this.decisions = decisions;
        this.jobs = jobs;
        this.locations = locations;
        this.hub = hub;
        this.json = json;
        this.clock = clock;
    }

    public Map<String, Object> invariants() {
        Map<String, Long> checks = ops.invariants();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", checks.values().stream().allMatch(v -> v == 0));
        body.put("checks", checks);
        body.put("orders_by_status", ops.ordersByStatus());
        body.put("open_dispatch_jobs", jobs.count());
        body.put("online_riders", locations.onlineCount());
        body.put("open_sse_connections", hub.openConnections());
        body.put("checked_at", clock.instant());
        return body;
    }

    /** Counts orders by delay reason. Two queries total, then O(orders) in-memory classification. */
    public Map<String, Object> delays() {
        List<Order> recent = orders.recentAndOpen(MAX_ORDERS_IN_REPORT);
        Map<UUID, OfferStats> stats = ops.offerStats(recent.stream().map(Order::id).toList());
        Instant now = clock.instant();
        Map<DelayReason, Integer> counts = new EnumMap<>(DelayReason.class);
        for (DelayReason r : DelayReason.values()) {
            counts.put(r, 0);
        }
        List<Map<String, Object>> lateOrders = new ArrayList<>();
        for (Order o : recent) {
            OfferStats s = stats.getOrDefault(o.id(), new OfferStats(0, false));
            Assessment a = DelayClassifier.classify(o, new DelayClassifier.Signals(s.expired(), s.hasPending()), now);
            counts.merge(a.reason(), 1, Integer::sum);
            if (a.late() && !o.status().isTerminal() && lateOrders.size() < 50) {
                lateOrders.add(Map.of("order_id", o.id(), "status", o.status().name(),
                        "delay_reason", a.reason().name(), "explanation", a.explanation()));
            }
        }
        return Map.of("orders_considered", recent.size(), "by_reason", counts, "late_open_orders", lateOrders);
    }

    public List<Map<String, Object>> decisions(UUID orderId) {
        List<DecisionRepository.Decision> rows = orderId == null ? decisions.recent(50) : decisions.forOrder(orderId);
        return rows.stream().map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.id());
            m.put("order_id", d.orderId());
            m.put("offer_id", d.offerId());
            m.put("chosen_rider_id", d.chosenRiderId());
            m.put("radius_m", d.radiusM());
            m.put("outcome", d.outcome());
            m.put("detail", json.readTree(d.candidatesJson()));
            m.put("at", d.at());
            return m;
        }).toList();
    }

    public Map<String, Object> map() {
        return Map.of(
                "riders", locations.onlinePositions(MAX_MAP_ITEMS).stream()
                        .map(r -> Map.of("rider_id", r.riderId(), "lat", r.point().lat(), "lng", r.point().lng())).toList(),
                "orders", ops.openOrders(MAX_MAP_ITEMS));
    }
}
