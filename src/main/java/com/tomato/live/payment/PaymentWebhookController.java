package com.tomato.live.payment;

import com.tomato.live.common.ApiException;
import com.tomato.live.payment.PaymentService.WebhookResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Payments")
public class PaymentWebhookController {

    static final int MAX_BODY_BYTES = 64 * 1024;

    private final SignatureVerifier verifier;
    private final PaymentService payments;
    private final MockPaymentProvider mockProvider;

    public PaymentWebhookController(SignatureVerifier verifier, PaymentService payments, MockPaymentProvider mockProvider) {
        this.verifier = verifier;
        this.payments = payments;
        this.mockProvider = mockProvider;
    }

    /** The app's "Pay" button: the mock provider signs and sends a real webhook event for this order. */
    @PostMapping("/api/payments/mock/{orderId}/pay")
    @Operation(summary = "Demo payment: the mock provider pays the order total via a signed webhook event")
    public WebhookResult mockPay(@PathVariable java.util.UUID orderId, com.tomato.live.auth.CurrentUser user) {
        return mockProvider.pay(user, orderId);
    }

    /** byte[] body = the exact bytes the provider signed. Verify first, parse second. */
    @PostMapping("/api/payments/webhook")
    @Operation(summary = "Mock payment provider webhook. Header X-Signature: t=<unix>,v1=<hex HMAC-SHA256(secret, \"<t>.<raw body>\")>")
    public WebhookResult webhook(@RequestHeader(value = "X-Signature", required = false) String signature,
                                 @RequestBody(required = false) byte[] rawBody) {
        byte[] body = rawBody == null ? new byte[0] : rawBody;
        if (body.length > MAX_BODY_BYTES) {
            throw ApiException.badRequest("PAYLOAD_TOO_LARGE", "Webhook body is too large");
        }
        verifier.verify(signature, body);
        return payments.handle(body);
    }
}
