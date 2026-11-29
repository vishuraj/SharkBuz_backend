package com.sharkbuz.order.application;

import com.sharkbuz.notification.application.NotificationService;
import com.sharkbuz.order.domain.Order;
import com.sharkbuz.order.domain.OrderEvent;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.shared.audit.AuditService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.security.AuthPrincipal;
import com.sharkbuz.shared.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/** Order aggregate state transitions, timeline and milestone notifications. */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {
    private static final Map<OrderStatus, String> CUSTOMER_MESSAGES = Map.of(
            OrderStatus.PAID, "Payment received - thank you! Your order is confirmed.",
            OrderStatus.ACCEPTED, "Your order has been accepted and sent for production.",
            OrderStatus.IN_PRODUCTION, "Your items are being printed.",
            OrderStatus.READY_TO_SHIP, "Quality checked and packed - ready to ship.",
            OrderStatus.SHIPPED, "Your order is on its way!",
            OrderStatus.DELIVERED, "Delivered. We hope you love it!",
            OrderStatus.CANCELLED, "Your order has been cancelled.",
            OrderStatus.REFUNDED, "Your refund has been processed.",
            OrderStatus.PAYMENT_FAILED, "Payment did not go through. You can retry from your order page.");

    private final Order.Repo orders;
    private final NotificationService notifications;
    private final AuditService audit;

    public Order byNumber(String orderNumber) {
        return orders.findByOrderNumber(orderNumber).orElseThrow(() -> ApiException.notFound("Order"));
    }

    public Order byId(UUID id) {
        return orders.findById(id).orElseThrow(() -> ApiException.notFound("Order"));
    }

    /** Customers see only their own orders; staff can see all. */
    public Order accessible(String orderNumber) {
        AuthPrincipal p = CurrentUser.require();
        Order o = byNumber(orderNumber);
        if (!o.getUserId().equals(p.id()) && !p.isStaff()) throw ApiException.notFound("Order");
        return o;
    }

    @Transactional
    public void transition(Order o, OrderStatus next, String message) {
        if (o.getStatus() == next) return;
        if (!o.getStatus().canMoveTo(next)) {
            throw ApiException.conflict("INVALID_TRANSITION",
                    "Order " + o.getOrderNumber() + " cannot move from " + o.getStatus() + " to " + next);
        }
        OrderStatus old = o.getStatus();
        o.setStatus(next);
        String text = message != null ? message : CUSTOMER_MESSAGES.getOrDefault(next, "Status updated to " + next);
        event(o, next.name(), text, true);
        audit.record("ORDER_STATUS", "Order", o.getOrderNumber(), old, next);
        if (CUSTOMER_MESSAGES.containsKey(next)) {
            notifications.notify(o.getUserId(), o.getCustomerEmail(), "ORDER_" + next.name(),
                    "Order " + o.getOrderNumber() + ": " + humanize(next), CUSTOMER_MESSAGES.get(next));
        }
        log.info("Order {} {} -> {}", o.getOrderNumber(), old, next);
    }

    public void event(Order o, String status, String message, boolean customerVisible) {
        OrderEvent e = new OrderEvent();
        e.setOrder(o);
        e.setStatus(status);
        e.setMessage(message);
        e.setCustomerVisible(customerVisible);
        e.setActor(CurrentUser.get().map(AuthPrincipal::email).orElse("system"));
        o.getEvents().add(e);
    }

    public static String humanize(OrderStatus s) {
        String t = s.name().replace('_', ' ').toLowerCase();
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }
}
