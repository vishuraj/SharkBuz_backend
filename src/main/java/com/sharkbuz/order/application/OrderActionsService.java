package com.sharkbuz.order.application;

import com.sharkbuz.order.domain.Order;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.payment.application.PaymentService;
import com.sharkbuz.production.application.ProductionService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.security.AuthPrincipal;
import com.sharkbuz.shared.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;

/** Cancellation, hold and refund orchestration across order, payment and production (FR-CHK-06). */
@Service
@RequiredArgsConstructor
public class OrderActionsService {
    private final OrderService orders;
    private final PaymentService payments;
    private final ProductionService production;

    @Transactional
    public void cancel(String orderNumber, String reason, boolean byStaff) {
        Order o = orders.accessible(orderNumber);
        AuthPrincipal p = CurrentUser.require();
        if (!byStaff && !o.getUserId().equals(p.id())) throw ApiException.notFound("Order");
        if (!byStaff && !o.getStatus().customerCancellable())
            throw ApiException.conflict("NOT_CANCELLABLE", "Personalised items can't be cancelled once printing has started. Please contact support.");
        if (!o.getStatus().canMoveTo(OrderStatus.CANCELLED))
            throw ApiException.conflict("NOT_CANCELLABLE", "Order cannot be cancelled in status " + o.getStatus());
        boolean paid = o.getPaymentStatus() == Order.PaymentStatus.CAPTURED;
        o.setCancelledAt(Instant.now());
        o.setCancelReason(reason == null || reason.isBlank() ? (byStaff ? "Cancelled by SharkBuz" : "Cancelled by customer") : reason);
        production.cancelForOrder(o.getId());
        orders.transition(o, OrderStatus.CANCELLED, "Order cancelled: " + o.getCancelReason());
        if (paid) payments.refund(o.getId(), null, "Order cancelled");
        else if (o.getPaymentStatus() != Order.PaymentStatus.COD_PENDING) o.setPaymentStatus(Order.PaymentStatus.CANCELLED);
    }

    @Transactional
    public void setStatus(String orderNumber, OrderStatus status, String note) {
        if (status == OrderStatus.CANCELLED) {
            cancel(orderNumber, note, true);
            return;
        }
        if (status == OrderStatus.REFUND_PENDING || status == OrderStatus.REFUNDED || status == OrderStatus.PAID)
            throw ApiException.badRequest("USE_DEDICATED_ACTION", "Use the payment/refund actions for this change");
        Order o = orders.byNumber(orderNumber);
        orders.transition(o, status, note == null || note.isBlank() ? null : note);
    }

    @Transactional
    public void refund(String orderNumber, BigDecimal amount, String reason) {
        Order o = orders.byNumber(orderNumber);
        payments.refund(o.getId(), amount, reason);
    }

    @Transactional
    public void note(String orderNumber, String note, boolean customerVisible) {
        Order o = orders.byNumber(orderNumber);
        orders.event(o, "NOTE", note, customerVisible);
    }
}
