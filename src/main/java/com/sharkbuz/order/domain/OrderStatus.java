package com.sharkbuz.order.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Order state machine (SRS 8.6). */
public enum OrderStatus {
    DRAFT, PENDING_PAYMENT, PAYMENT_FAILED, PAID, ACCEPTED, IN_PRODUCTION, READY_TO_SHIP, SHIPPED, DELIVERED,
    ON_HOLD, CANCELLED, REFUND_PENDING, REFUNDED;

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = Map.ofEntries(
            Map.entry(DRAFT, EnumSet.of(PENDING_PAYMENT, CANCELLED)),
            Map.entry(PENDING_PAYMENT, EnumSet.of(PAID, PAYMENT_FAILED, ACCEPTED, CANCELLED)),
            Map.entry(PAYMENT_FAILED, EnumSet.of(PENDING_PAYMENT, PAID, CANCELLED)),
            Map.entry(PAID, EnumSet.of(ACCEPTED, ON_HOLD, CANCELLED, REFUND_PENDING)),
            Map.entry(ACCEPTED, EnumSet.of(IN_PRODUCTION, ON_HOLD, CANCELLED, REFUND_PENDING)),
            Map.entry(IN_PRODUCTION, EnumSet.of(READY_TO_SHIP, ON_HOLD, REFUND_PENDING)),
            Map.entry(READY_TO_SHIP, EnumSet.of(SHIPPED, ON_HOLD)),
            Map.entry(SHIPPED, EnumSet.of(DELIVERED, ON_HOLD)),
            Map.entry(DELIVERED, EnumSet.of(REFUND_PENDING)),
            Map.entry(ON_HOLD, EnumSet.of(ACCEPTED, IN_PRODUCTION, READY_TO_SHIP, SHIPPED, CANCELLED, REFUND_PENDING)),
            Map.entry(CANCELLED, EnumSet.of(REFUND_PENDING)),
            Map.entry(REFUND_PENDING, EnumSet.of(REFUNDED)),
            Map.entry(REFUNDED, EnumSet.noneOf(OrderStatus.class)));

    public boolean canMoveTo(OrderStatus next) {
        return ALLOWED.getOrDefault(this, Set.of()).contains(next);
    }

    public Set<OrderStatus> next() {
        return ALLOWED.getOrDefault(this, Set.of());
    }

    public boolean customerCancellable() {
        return this == PENDING_PAYMENT || this == PAYMENT_FAILED || this == PAID || this == ACCEPTED;
    }
}
