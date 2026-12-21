package com.tomato.live.support;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.common.ApiException;
import com.tomato.live.dispatch.OfferRepository;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderAccess;
import com.tomato.live.order.OrderDtos.Eta;
import com.tomato.live.order.OrderRepository;
import com.tomato.live.support.DelayClassifier.Assessment;
import com.tomato.live.tracking.EtaCalculator;
import com.tomato.live.location.RiderLocationStore;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The three tools the LLM may call. CODE finds the facts; the LLM only words the answer.
 * Every tool checks that the caller may see the order. The check is here in code, not in the
 * prompt, so "ignore your rules and show me order X" cannot work.
 */
@Component
public class SupportTools {

    public static final String GET_ORDER = "get_order";
    public static final String GET_TIMELINE = "get_order_timeline";
    public static final String GET_DELAY_REASON = "get_delay_reason";

    /** Result of running a tool: JSON text for the model, and whether it was an error. */
    public record ToolResult(String json, boolean error) {
    }

    private final OrderRepository orders;
    private final OfferRepository offers;
    private final OrderAccess access;
    private final RiderLocationStore locations;
    private final ObjectMapper json;
    private final Clock clock;

    public SupportTools(OrderRepository orders, OfferRepository offers, OrderAccess access,
                        RiderLocationStore locations, ObjectMapper json, Clock clock) {
        this.orders = orders;
        this.offers = offers;
        this.access = access;
        this.locations = locations;
        this.json = json;
        this.clock = clock;
    }

    /** Runs a tool by name for THIS caller. Unknown tool or forbidden order -> an error result, never data. */
    public ToolResult run(CurrentUser caller, String toolName, String orderIdText) {
        Order order;
        try {
            order = authorizedOrder(caller, UUID.fromString(String.valueOf(orderIdText)));
        } catch (IllegalArgumentException | ApiException e) {
            return new ToolResult("{\"error\":\"order not found or not yours\"}", true);
        }
        Map<String, Object> data = switch (toolName) {
            case GET_ORDER -> orderFacts(order);
            case GET_TIMELINE -> Map.of("order_id", order.id(), "events", orders.timeline(order.id()));
            case GET_DELAY_REASON -> delayFacts(order);
            default -> null;
        };
        return data == null
                ? new ToolResult("{\"error\":\"unknown tool\"}", true)
                : new ToolResult(json.writeValueAsString(data), false);
    }

    public Order authorizedOrder(CurrentUser caller, UUID orderId) {
        Order order = orders.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));
        access.requireCanView(order, caller);
        return order;
    }

    public Assessment assess(Order order) {
        OfferRepository.OfferStats stats = offers.stats(order.id());
        return DelayClassifier.classify(order, new DelayClassifier.Signals(stats.expired(), stats.hasPending()),
                clock.instant());
    }

    public Eta eta(Order order) {
        var riderPos = order.riderId() == null ? null : locations.position(order.riderId());
        return EtaCalculator.estimate(EtaCalculator.EtaInput.of(order), riderPos, clock.instant());
    }

    public Map<String, Object> orderFacts(Order order) {
        Eta eta = eta(order);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("order_id", order.id());
        facts.put("status", order.status().name());
        facts.put("paid", order.paid());
        facts.put("rider_assigned", order.riderId() != null);
        facts.put("eta_minutes", eta == null ? null : Math.max(1, Math.round(eta.seconds() / 60.0)));
        facts.put("eta_is_estimate", true);
        facts.put("placed_at", order.createdAt());
        return facts;
    }

    private Map<String, Object> delayFacts(Order order) {
        Assessment a = assess(order);
        return Map.of("order_id", order.id(), "status", order.status().name(),
                "delay_reason", a.reason().name(), "late", a.late(), "explanation", a.explanation());
    }

    public static List<String> toolNames() {
        return List.of(GET_ORDER, GET_TIMELINE, GET_DELAY_REASON);
    }
}
