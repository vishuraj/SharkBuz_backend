package com.sharkbuz.payment.application;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Payment gateway adapter (SRS 12). Hosted/secure flow only - card data never touches SharkBuz
 * (FR-CHK-04). Implement for Razorpay/Cashfree by mapping their order/checkout/refund APIs.
 */
public interface PaymentProvider {
    record CheckoutSession(String providerRef, String redirectUrl) {
    }

    String code();

    CheckoutSession createCheckout(String orderNumber, BigDecimal amount, String currency, String method);

    /** Used by reconciliation when a webhook is delayed or lost. */
    Optional<String> fetchStatus(String providerRef);

    String refund(String providerRef, BigDecimal amount);
}
