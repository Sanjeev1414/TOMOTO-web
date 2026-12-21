package com.tomato.live.payment;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.common.ApiException;
import com.tomato.live.demo.DemoAutomation;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderRepository;
import com.tomato.live.order.OrderStatus;
import com.tomato.live.payment.PaymentService.WebhookResult;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.HexFormat;
import java.util.UUID;

/**
 * The "Pay" button in the app. Plays the payment provider: builds the same event JSON a real provider
 * would send, signs it with the webhook secret, and pushes it through the SAME verify + process code
 * as POST /api/payments/webhook. Nothing about payment is trusted from the browser.
 */
@Component
public class MockPaymentProvider {

    private final SignatureVerifier verifier;
    private final PaymentService payments;
    private final OrderRepository orders;
    private final Clock clock;
    private final DemoAutomation demo;

    public MockPaymentProvider(SignatureVerifier verifier, PaymentService payments, OrderRepository orders, Clock clock,
                               DemoAutomation demo) {
        this.demo = demo;
        this.verifier = verifier;
        this.payments = payments;
        this.orders = orders;
        this.clock = clock;
    }

    public WebhookResult pay(CurrentUser customer, UUID orderId) {
        Order order = orders.findById(orderId)
                .filter(o -> o.customerId().equals(customer.id()))
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found"));
        if (order.paid()) {
            throw ApiException.conflict("ALREADY_PAID", "This order is already paid");
        }
        if (order.status() != OrderStatus.PLACED) {
            throw ApiException.conflict("NOT_PAYABLE", "Only a placed order can be paid");
        }
        String body = "{\"id\":\"evt_mock_" + UUID.randomUUID() + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                + order.id() + "\",\"amount\":" + order.total().toPlainString() + "}}";
        byte[] raw = body.getBytes(StandardCharsets.UTF_8);
        String t = String.valueOf(clock.instant().getEpochSecond());
        String header = "t=" + t + ",v1=" + HexFormat.of().formatHex(verifier.hmac(t, raw));
        verifier.verify(header, raw);   // same checks as a real webhook
        WebhookResult result = payments.handle(raw);
        if (order.demo()) {
            demo.wake();
        }
        return result;
    }
}
