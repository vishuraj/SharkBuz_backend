package com.sharkbuz.payment.api;

import com.sharkbuz.payment.application.PaymentService;
import com.sharkbuz.payment.application.PaymentService.InitiateResult;
import com.sharkbuz.payment.application.PaymentService.SandboxSession;
import com.sharkbuz.shared.errors.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService payments;

    @Value("${sharkbuz.payment.provider}")
    private String providerCode;

    public record InitiateRequest(@NotBlank String orderNumber, String method) {
    }

    public record SandboxCompleteRequest(boolean success) {
    }

    @PostMapping("/payments")
    public InitiateResult initiate(@Valid @RequestBody InitiateRequest r,
                                   @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        return payments.initiate(r.orderNumber(), r.method(), key);
    }

    /** Signed payment event from the provider. Raw body is required for signature verification. */
    @PostMapping("/webhooks/payments/{provider}")
    public Map<String, String> webhook(@PathVariable String provider, @RequestBody String body,
                                       @RequestHeader(value = "X-SharkBuz-Signature", required = false) String sig) {
        payments.handleWebhook(provider, body, sig);
        return Map.of("status", "ok");
    }

    // ---- sandbox hosted checkout (only active when the sandbox provider is configured)

    @GetMapping("/payments/sandbox/{ref}")
    public SandboxSession sandbox(@PathVariable String ref) {
        requireSandbox();
        return payments.sandboxSession(ref);
    }

    @PostMapping("/payments/sandbox/{ref}/complete")
    public Map<String, Object> sandboxComplete(@PathVariable String ref, @RequestBody SandboxCompleteRequest r) {
        requireSandbox();
        return payments.sandboxComplete(ref, r.success());
    }

    private void requireSandbox() {
        if (!"sandbox".equals(providerCode)) throw ApiException.notFound("Sandbox");
    }
}
