package com.sharkbuz.payment.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.sharkbuz.order.application.OrderService;
import com.sharkbuz.order.domain.Order;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.payment.domain.Payment;
import com.sharkbuz.payment.domain.Refund;
import com.sharkbuz.shared.Hmac;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.Money;
import com.sharkbuz.shared.audit.AuditService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.events.IdempotencyService;
import com.sharkbuz.shared.events.OutboxService;
import com.sharkbuz.shared.security.AuthPrincipal;
import com.sharkbuz.shared.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Payments (FR-CHK-04..06). The browser redirect is never proof of payment: order state only
 * changes on a verified, signed, idempotently processed webhook or provider reconciliation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {
    private final Payment.Repo payments;
    private final Refund.Repo refunds;
    private final PaymentProvider provider;
    private final SandboxPaymentProvider sandbox;
    private final OrderService orders;
    private final OutboxService outbox;
    private final IdempotencyService idempotency;
    private final AuditService audit;

    @Value("${sharkbuz.payment.webhook-secret}")
    private String webhookSecret;

    public record InitiateResult(String providerRef, String redirectUrl, BigDecimal amount, String orderNumber) {
    }

    public record SandboxSession(String providerRef, String orderNumber, BigDecimal amount, String currency,
                                 String status, String merchant, String method) {
    }

    @Transactional
    public InitiateResult initiate(String orderNumber, String method, String idempotencyKey) {
        Order o = orders.accessible(orderNumber);
        AuthPrincipal p = CurrentUser.require();
        if (!o.getUserId().equals(p.id())) throw ApiException.forbidden("Only the customer can pay for this order");
        if (o.getStatus() != OrderStatus.PENDING_PAYMENT && o.getStatus() != OrderStatus.PAYMENT_FAILED)
            throw ApiException.conflict("NOT_PAYABLE", "This order does not need payment");
        if ("COD".equals(o.getPaymentMethod())) throw ApiException.conflict("COD_ORDER", "This is a cash-on-delivery order");

        String key = "pay:" + o.getId() + ":" + (idempotencyKey == null ? UUID.randomUUID() : idempotencyKey);
        var existing = payments.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            Payment ex = existing.get();
            return new InitiateResult(ex.getProviderRef(), "/pay/" + ex.getProviderRef(), ex.getAmount(), o.getOrderNumber());
        }
        if (o.getStatus() == OrderStatus.PAYMENT_FAILED) orders.transition(o, OrderStatus.PENDING_PAYMENT, "Payment retried");

        PaymentProvider.CheckoutSession session = provider.createCheckout(o.getOrderNumber(), o.getTotal(), o.getCurrency(), method);
        Payment pay = new Payment();
        pay.setOrderId(o.getId());
        pay.setOrderNumber(o.getOrderNumber());
        pay.setProvider(provider.code());
        pay.setProviderRef(session.providerRef());
        pay.setMethod(method == null ? o.getPaymentMethod() : method.toUpperCase());
        pay.setAmount(o.getTotal());
        pay.setStatus(Payment.Status.PENDING);
        pay.setIdempotencyKey(key);
        payments.save(pay);
        o.setPaymentStatus(Order.PaymentStatus.PENDING);
        return new InitiateResult(session.providerRef(), session.redirectUrl(), o.getTotal(), o.getOrderNumber());
    }

    // ------------------------------------------------------------------ sandbox hosted page

    public SandboxSession sandboxSession(String ref) {
        Payment pay = payments.findByProviderRef(ref).orElseThrow(() -> ApiException.notFound("Payment session"));
        return new SandboxSession(ref, pay.getOrderNumber(), pay.getAmount(), pay.getCurrency(), pay.getStatus().name(),
                "SharkBuz", pay.getMethod());
    }

    /**
     * Simulates the gateway: records the outcome and delivers a signed webhook exactly as a real
     * provider would. The webhook path performs all verification.
     */
    @Transactional
    public Map<String, Object> sandboxComplete(String ref, boolean success) {
        Payment pay = payments.findByProviderRef(ref).orElseThrow(() -> ApiException.notFound("Payment session"));
        String type = success ? "payment.captured" : "payment.failed";
        sandbox.recordOutcome(ref, success ? "CAPTURED" : "FAILED");
        String body = Json.write(Map.of("id", "evt_" + UUID.randomUUID(), "type", type,
                "data", Map.of("providerRef", ref, "amount", pay.getAmount().toPlainString(), "currency", pay.getCurrency(),
                        "reason", success ? "" : "Payment declined by bank (sandbox)")));
        handleWebhook("sandbox", body, Hmac.sign(webhookSecret, body));
        return Map.of("orderNumber", pay.getOrderNumber(), "status", success ? "CAPTURED" : "FAILED");
    }

    // ------------------------------------------------------------------ webhook

    @Transactional
    public void handleWebhook(String providerCode, String rawBody, String signature) {
        if (!provider.code().equals(providerCode)) throw ApiException.notFound("Provider");
        if (!Hmac.verify(webhookSecret, rawBody, signature))
            throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_SIGNATURE", "Invalid webhook signature");
        JsonNode node;
        try {
            node = Json.MAPPER.readTree(rawBody);
        } catch (Exception e) {
            throw ApiException.badRequest("MALFORMED", "Malformed webhook");
        }
        String eventId = node.path("id").asText();
        if (eventId.isBlank()) throw ApiException.badRequest("MALFORMED", "Missing event id");
        if (idempotency.seen("PAYMENT_WEBHOOK", eventId)) {
            log.info("Duplicate payment webhook {} ignored", eventId);
            return;
        }
        idempotency.remember("PAYMENT_WEBHOOK", eventId, Hmac.sha256(rawBody.getBytes()), null);

        String ref = node.path("data").path("providerRef").asText();
        Payment pay = payments.findByProviderRef(ref).orElseThrow(() -> ApiException.notFound("Payment"));
        String type = node.path("type").asText();
        if ("payment.captured".equals(type)) {
            BigDecimal amount = new BigDecimal(node.path("data").path("amount").asText("0"));
            if (amount.compareTo(pay.getAmount()) != 0) {
                log.error("Amount mismatch on {}: expected {} got {}", ref, pay.getAmount(), amount);
                pay.setFailureReason("Amount mismatch");
                return;
            }
            capture(pay);
        } else if ("payment.failed".equals(type)) {
            fail(pay, node.path("data").path("reason").asText("Payment failed"));
        }
    }

    private void capture(Payment pay) {
        if (pay.getStatus() == Payment.Status.CAPTURED) return; // captured once only
        pay.setStatus(Payment.Status.CAPTURED);
        pay.setCapturedAt(Instant.now());
        Order o = orders.byId(pay.getOrderId());
        o.setPaymentStatus(Order.PaymentStatus.CAPTURED);
        o.setPaidAt(Instant.now());
        if (o.getStatus() == OrderStatus.CANCELLED) {
            // Paid after cancellation: refund automatically.
            refundInternal(o, pay, pay.getAmount(), "Payment received after cancellation");
            return;
        }
        orders.transition(o, OrderStatus.PAID, null);
        outbox.publish("Order", o.getId(), "ORDER_READY_FOR_PRODUCTION", Map.of("orderId", o.getId().toString()));
    }

    private void fail(Payment pay, String reason) {
        if (pay.getStatus() == Payment.Status.CAPTURED || pay.getStatus() == Payment.Status.FAILED) return;
        pay.setStatus(Payment.Status.FAILED);
        pay.setFailureReason(reason);
        Order o = orders.byId(pay.getOrderId());
        o.setPaymentStatus(Order.PaymentStatus.FAILED);
        if (o.getStatus() == OrderStatus.PENDING_PAYMENT) orders.transition(o, OrderStatus.PAYMENT_FAILED, null);
    }

    /** Reconciliation: payments pending > 2 min are checked against the provider (SRS 11.3). */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    @Transactional
    public void reconcile() {
        for (Payment p : payments.findByStatusAndCreatedAtBefore(Payment.Status.PENDING, Instant.now().minus(2, ChronoUnit.MINUTES))) {
            provider.fetchStatus(p.getProviderRef()).ifPresent(status -> {
                log.warn("Reconciling payment {} -> {}", p.getProviderRef(), status);
                if ("CAPTURED".equals(status)) capture(p);
                else if ("FAILED".equals(status)) fail(p, "Reconciled as failed");
            });
        }
    }

    // ------------------------------------------------------------------ refunds

    @Transactional
    public Refund refund(UUID orderId, BigDecimal amount, String reason) {
        Order o = orders.byId(orderId);
        Payment pay = payments.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .filter(p -> p.getStatus() == Payment.Status.CAPTURED || p.getStatus() == Payment.Status.PARTIALLY_REFUNDED)
                .findFirst().orElse(null);
        BigDecimal refundable = o.getTotal().subtract(Money.nz(o.getRefundedAmount()));
        BigDecimal amt = amount == null ? refundable : Money.round(amount);
        if (amt.signum() <= 0 || amt.compareTo(refundable) > 0)
            throw ApiException.badRequest("INVALID_AMOUNT", "Refund amount must be between ₹0.01 and ₹" + refundable);
        if (pay == null && o.getPaymentStatus() != Order.PaymentStatus.COD_COLLECTED)
            throw ApiException.conflict("NOTHING_TO_REFUND", "No captured payment found for this order");
        return refundInternal(o, pay, amt, reason);
    }

    private Refund refundInternal(Order o, Payment pay, BigDecimal amt, String reason) {
        if (o.getStatus().canMoveTo(OrderStatus.REFUND_PENDING)) orders.transition(o, OrderStatus.REFUND_PENDING, "Refund of ₹" + amt + " initiated");
        Refund r = new Refund();
        r.setOrderId(o.getId());
        r.setPaymentId(pay == null ? null : pay.getId());
        r.setAmount(amt);
        r.setReason(reason);
        r.setCreatedBy(CurrentUser.get().map(AuthPrincipal::email).orElse("system"));
        r.setProviderRef(pay == null ? "manual-cod" : provider.refund(pay.getProviderRef(), amt));
        r.setStatus(Refund.Status.PROCESSED);
        refunds.save(r);

        o.setRefundedAmount(Money.nz(o.getRefundedAmount()).add(amt));
        boolean full = o.getRefundedAmount().compareTo(o.getTotal()) >= 0;
        if (pay != null) {
            pay.setRefundedAmount(pay.getRefundedAmount().add(amt));
            pay.setStatus(full ? Payment.Status.REFUNDED : Payment.Status.PARTIALLY_REFUNDED);
        }
        o.setPaymentStatus(full ? Order.PaymentStatus.REFUNDED : Order.PaymentStatus.PARTIALLY_REFUNDED);
        if (o.getStatus() == OrderStatus.REFUND_PENDING) {
            if (full) orders.transition(o, OrderStatus.REFUNDED, "Refund of ₹" + amt + " processed to the original payment method");
            else orders.event(o, "REFUND", "Partial refund of ₹" + amt + " processed", true);
        }
        audit.record("REFUND", "Order", o.getOrderNumber(), null, Map.of("amount", amt.toPlainString(), "reason", String.valueOf(reason)));
        return r;
    }

    public List<Payment> forOrder(UUID orderId) {
        return payments.findByOrderIdOrderByCreatedAtDesc(orderId);
    }

    public List<Refund> refundsFor(UUID orderId) {
        return refunds.findByOrderIdOrderByCreatedAtDesc(orderId);
    }
}
