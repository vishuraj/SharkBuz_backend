package com.sharkbuz.admin.api;

import com.sharkbuz.order.application.OrderActionsService;
import com.sharkbuz.order.application.OrderQueryService;
import com.sharkbuz.order.application.OrderQueryService.OrderDetail;
import com.sharkbuz.order.application.OrderQueryService.OrderSummary;
import com.sharkbuz.order.domain.Order;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.shared.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;

@RestController
@RequestMapping("/api/v1/admin/orders")
@RequiredArgsConstructor
public class AdminOrderController {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private final OrderQueryService queries;
    private final OrderActionsService actions;

    public record StatusRequest(@NotNull OrderStatus status, @Size(max = 300) String note) {
    }

    public record RefundRequest(BigDecimal amount, @NotBlank @Size(max = 300) String reason) {
    }

    public record NoteRequest(@NotBlank @Size(max = 400) String note, boolean customerVisible) {
    }

    /** Search/filter orders by date, status, customer and payment status (FR-ADM-02). */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','SUPPORT_AGENT','FINANCE_OPERATOR','QC_OPERATOR')")
    public PageResponse<OrderSummary> search(@RequestParam(required = false) String q,
                                             @RequestParam(required = false) OrderStatus status,
                                             @RequestParam(required = false) Order.PaymentStatus paymentStatus,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "25") int size) {
        return queries.search(q, status, paymentStatus, from == null ? null : from.atStartOfDay(IST).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(IST).toInstant(), page, size);
    }

    @GetMapping("/{orderNumber}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','SUPPORT_AGENT','FINANCE_OPERATOR','QC_OPERATOR')")
    public OrderDetail detail(@PathVariable String orderNumber) {
        return queries.detail(orderNumber, true);
    }

    @PostMapping("/{orderNumber}/status")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','SUPPORT_AGENT')")
    public OrderDetail status(@PathVariable String orderNumber, @Valid @RequestBody StatusRequest r) {
        actions.setStatus(orderNumber, r.status(), r.note());
        return queries.detail(orderNumber, true);
    }

    @PostMapping("/{orderNumber}/refund")
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE_OPERATOR')")
    public OrderDetail refund(@PathVariable String orderNumber, @Valid @RequestBody RefundRequest r) {
        actions.refund(orderNumber, r.amount(), r.reason());
        return queries.detail(orderNumber, true);
    }

    @PostMapping("/{orderNumber}/notes")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','SUPPORT_AGENT','FINANCE_OPERATOR')")
    public OrderDetail note(@PathVariable String orderNumber, @Valid @RequestBody NoteRequest r) {
        actions.note(orderNumber, r.note(), r.customerVisible());
        return queries.detail(orderNumber, true);
    }
}
