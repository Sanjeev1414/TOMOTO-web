package com.tomato.live.payment;

import com.tomato.live.common.ApiException;
import com.tomato.live.payment.PaymentService.WebhookResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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

    public PaymentWebhookController(SignatureVerifier verifier, PaymentService payments) {
        this.verifier = verifier;
        this.payments = payments;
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
