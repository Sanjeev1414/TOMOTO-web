package com.tomato.live.payment;

import com.tomato.live.common.ApiException;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderRepository;
import com.tomato.live.order.OrderStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Handles a VERIFIED webhook. Marks the order paid; never moves its status (the restaurant does that).
 * The event id is stored in the SAME transaction as "paid", so either both happen or neither.
 */
@Service
public class PaymentService {

    public record WebhookResult(String eventId, String outcome, UUID orderId) {
    }

    static final String SUCCEEDED = "payment.succeeded";

    private final PaymentRepository payments;
    private final OrderRepository orders;
    private final ObjectMapper json;

    public PaymentService(PaymentRepository payments, OrderRepository orders, ObjectMapper json) {
        this.payments = payments;
        this.orders = orders;
        this.json = json;
    }

    @Transactional
    public WebhookResult handle(byte[] rawBody) {
        Event event = parse(rawBody);
        Order order = orders.findById(event.orderId())
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Webhook refers to an unknown order"));
        if (!SUCCEEDED.equals(event.type())) {
            return payments.recordIfNew(event.id(), order.id(), event.type(), event.amount(), "IGNORED_TYPE")
                    ? new WebhookResult(event.id(), "ignored_type", order.id())
                    : duplicate(event, order);
        }
        if (event.amount() == null || order.total().compareTo(event.amount()) != 0) {
            // Rolls back the whole transaction: nothing is stored, the order stays unpaid.
            throw ApiException.conflict("AMOUNT_MISMATCH", "Paid amount does not match the order total",
                    Map.of("order_total", order.total(), "amount", String.valueOf(event.amount())));
        }
        if (!payments.recordIfNew(event.id(), order.id(), event.type(), event.amount(), "PROCESSING")) {
            return duplicate(event, order); // replayed event id: 200, change nothing
        }
        Order locked = orders.lockById(order.id()).orElseThrow(); // event row first, then order row
        String outcome;
        if (locked.paid()) {
            outcome = "ALREADY_PAID";
        } else if (locked.status() == OrderStatus.CANCELLED) {
            outcome = "ORDER_CANCELLED";
        } else {
            orders.markPaid(locked.id());
            orders.insertEvent(locked.id(), null, "PAID", null, null, "payment event " + event.id());
            outcome = "PAID";
        }
        payments.setOutcome(event.id(), outcome);
        return new WebhookResult(event.id(), outcome.toLowerCase(), locked.id());
    }

    private WebhookResult duplicate(Event event, Order order) {
        return new WebhookResult(event.id(), "duplicate_ignored", order.id());
    }

    private record Event(String id, String type, UUID orderId, BigDecimal amount) {
    }

    /** Parsed only AFTER the signature was verified over the raw bytes. */
    private Event parse(byte[] rawBody) {
        JsonNode root;
        try {
            root = json.readTree(rawBody);
        } catch (RuntimeException e) {
            throw ApiException.badRequest("MALFORMED_JSON", "Webhook body is not valid JSON");
        }
        String id = text(root.get("id"));
        String type = text(root.get("type"));
        JsonNode data = root.get("data");
        String orderId = data == null ? null : text(data.get("order_id"));
        if (id == null || id.isBlank() || id.length() > 200 || type == null || orderId == null) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Webhook needs id, type and data.order_id");
        }
        UUID order;
        try {
            order = UUID.fromString(orderId);
        } catch (IllegalArgumentException e) {
            throw ApiException.notFound("ORDER_NOT_FOUND", "Webhook refers to an unknown order");
        }
        JsonNode amountNode = data.get("amount");
        BigDecimal amount = null;
        if (amountNode != null && !amountNode.isNull()) {
            try {
                amount = amountNode.isNumber() ? amountNode.decimalValue() : new BigDecimal(amountNode.asString());
            } catch (RuntimeException e) {
                throw ApiException.badRequest("VALIDATION_ERROR", "data.amount must be a number");
            }
        }
        return new Event(id, type, order, amount);
    }

    private static String text(JsonNode node) {
        return node == null || node.isNull() ? null : node.asString();
    }
}
