package com.sharkbuz.payment.application;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sandbox gateway that mimics a hosted checkout: the browser is redirected to /pay/{ref},
 * the "gateway" records the outcome and then calls our webhook with an HMAC signature.
 */
@Component
public class SandboxPaymentProvider implements PaymentProvider {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Map<String, String> outcomes = new ConcurrentHashMap<>();

    @Override
    public String code() {
        return "sandbox";
    }

    @Override
    public CheckoutSession createCheckout(String orderNumber, BigDecimal amount, String currency, String method) {
        String ref = "pay_" + Long.toHexString(RANDOM.nextLong()).replace("-", "") + Long.toHexString(System.nanoTime());
        return new CheckoutSession(ref, "/pay/" + ref);
    }

    public void recordOutcome(String ref, String status) {
        outcomes.put(ref, status);
    }

    @Override
    public Optional<String> fetchStatus(String providerRef) {
        return Optional.ofNullable(outcomes.get(providerRef));
    }

    @Override
    public String refund(String providerRef, BigDecimal amount) {
        return "rfnd_" + Long.toHexString(RANDOM.nextLong()).replace("-", "");
    }
}
