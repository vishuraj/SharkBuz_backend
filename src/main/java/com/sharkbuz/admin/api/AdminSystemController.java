package com.sharkbuz.admin.api;

import com.sharkbuz.identity.api.IdentityDtos.UserView;
import com.sharkbuz.identity.domain.IdentityRepositories.UserRepository;
import com.sharkbuz.identity.domain.User;
import com.sharkbuz.order.application.OrderQueryService;
import com.sharkbuz.order.domain.Order;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.production.domain.ProductionJob;
import com.sharkbuz.shared.PageResponse;
import com.sharkbuz.shared.audit.AuditLog;
import com.sharkbuz.shared.audit.AuditService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.events.OutboxEvent;
import com.sharkbuz.shared.events.OutboxService;
import com.sharkbuz.shared.security.CurrentUser;
import com.sharkbuz.shared.security.Role;
import com.sharkbuz.support.domain.SupportCase;
import com.sharkbuz.support.domain.SupportService;
import com.sharkbuz.support.domain.SupportService.CaseView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminSystemController {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final List<Order.PaymentStatus> REVENUE = List.of(Order.PaymentStatus.CAPTURED,
            Order.PaymentStatus.COD_COLLECTED, Order.PaymentStatus.PARTIALLY_REFUNDED);

    private final Order.Repo orders;
    private final OrderQueryService orderQueries;
    private final ProductionJob.Repo jobs;
    private final SupportCase.Repo cases;
    private final SupportService support;
    private final UserRepository users;
    private final AuditService audit;
    private final OutboxService outbox;
    private final OutboxService.OutboxRepository outboxRepo;

    public record RolesRequest(@NotEmpty Set<Role> roles, User.Status status, UUID partnerId) {
    }

    public record CaseUpdateRequest(SupportCase.Status status, SupportCase.Priority priority, Boolean assignToMe,
                                    String resolution) {
    }

    /** Dashboard: orders, revenue, pending production, exceptions and SLA (FR-ADM-01). */
    @GetMapping("/dashboard")
    @Transactional(readOnly = true)
    public Map<String, Object> dashboard() {
        Instant today = LocalDate.now(IST).atStartOfDay(IST).toInstant();
        Instant month = LocalDate.now(IST).withDayOfMonth(1).atStartOfDay(IST).toInstant();
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (OrderStatus s : OrderStatus.values()) byStatus.put(s.name(), orders.countByStatus(s));
        long pendingProduction = jobs.countByStatusInAndSupersededFalse(EnumSet.of(ProductionJob.Status.CREATED,
                ProductionJob.Status.SUBMITTED, ProductionJob.Status.ACKNOWLEDGED, ProductionJob.Status.QUEUED,
                ProductionJob.Status.PRINTING, ProductionJob.Status.QC_PENDING));
        long exceptions = byStatus.get("ON_HOLD") + byStatus.get("PAYMENT_FAILED") + byStatus.get("REFUND_PENDING")
                + jobs.countByStatusInAndSupersededFalse(EnumSet.of(ProductionJob.Status.FAILED, ProductionJob.Status.CREATED));
        Instant from = LocalDate.now(IST).minusDays(13).atStartOfDay(IST).toInstant();
        List<Order> recent = orders.findByCreatedAtBetweenOrderByCreatedAtAsc(from, Instant.now());
        Map<LocalDate, BigDecimal> daily = new TreeMap<>();
        Map<LocalDate, Long> dailyCount = new TreeMap<>();
        for (int i = 13; i >= 0; i--) {
            daily.put(LocalDate.now(IST).minusDays(i), BigDecimal.ZERO);
            dailyCount.put(LocalDate.now(IST).minusDays(i), 0L);
        }
        for (Order o : recent) {
            LocalDate d = o.getCreatedAt().atZone(IST).toLocalDate();
            dailyCount.merge(d, 1L, Long::sum);
            if (REVENUE.contains(o.getPaymentStatus())) daily.merge(d, o.getTotal(), BigDecimal::add);
        }
        List<Map<String, Object>> series = daily.entrySet().stream().map(e -> Map.<String, Object>of(
                "date", e.getKey().toString(), "revenue", e.getValue(), "orders", dailyCount.get(e.getKey()))).toList();
        long late = recent.stream().filter(o -> o.getExpectedDeliveryDate() != null
                && o.getExpectedDeliveryDate().isBefore(LocalDate.now(IST))
                && !EnumSet.of(OrderStatus.DELIVERED, OrderStatus.CANCELLED, OrderStatus.REFUNDED).contains(o.getStatus())).count();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ordersToday", orders.countSince(today));
        m.put("ordersThisMonth", orders.countSince(month));
        m.put("revenueToday", orders.revenueSince(REVENUE, today));
        m.put("revenueThisMonth", orders.revenueSince(REVENUE, month));
        m.put("pendingProduction", pendingProduction);
        m.put("exceptions", exceptions);
        m.put("slaBreaches", late);
        m.put("openCases", cases.countByStatusIn(EnumSet.of(SupportCase.Status.OPEN, SupportCase.Status.IN_PROGRESS)));
        m.put("deadLetters", outboxRepo.countByStatus(OutboxEvent.Status.DEAD));
        m.put("ordersByStatus", byStatus);
        m.put("series", series);
        m.put("recentOrders", orders.findTop8ByOrderByCreatedAtDesc().stream().map(orderQueries::summary).toList());
        return m;
    }

    // ---------------------------------------------------------------- users & roles

    @GetMapping("/users")
    @PreAuthorize("hasAnyRole('ADMIN','SYSTEM_ADMIN','SUPPORT_AGENT')")
    public PageResponse<UserView> users(@RequestParam(defaultValue = "") String q,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(users.search(q, PageRequest.of(page, Math.min(size, 100))), UserView::of);
    }

    @PutMapping("/users/{id}/roles")
    @PreAuthorize("hasAnyRole('ADMIN','SYSTEM_ADMIN')")
    @Transactional
    public UserView roles(@PathVariable UUID id, @Valid @RequestBody RolesRequest r) {
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        if (u.getId().equals(CurrentUser.require().id()) && !r.roles().contains(Role.ADMIN) && u.getRoles().contains(Role.ADMIN))
            throw ApiException.badRequest("SELF_DEMOTION", "You cannot remove your own admin role");
        Set<Role> before = EnumSet.copyOf(u.getRoles());
        u.setRoles(EnumSet.copyOf(r.roles()));
        if (r.status() != null) u.setStatus(r.status());
        u.setPartnerId(r.partnerId());
        audit.record("ROLES_CHANGED", "User", u.getEmail(), before, r.roles());
        return UserView.of(u);
    }

    // ---------------------------------------------------------------- support

    @GetMapping("/support/cases")
    @PreAuthorize("hasAnyRole('ADMIN','SUPPORT_AGENT','PRODUCTION_MANAGER')")
    public PageResponse<CaseView> cases(@RequestParam(required = false) SupportCase.Status status,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "50") int size) {
        return support.list(status, page, size);
    }

    @PatchMapping("/support/cases/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPPORT_AGENT','PRODUCTION_MANAGER')")
    public CaseView updateCase(@PathVariable UUID id, @RequestBody CaseUpdateRequest r) {
        return support.update(id, r.status(), r.priority(), r.assignToMe(), r.resolution());
    }

    // ---------------------------------------------------------------- audit & outbox

    @GetMapping("/audit-logs")
    @PreAuthorize("hasAnyRole('ADMIN','SYSTEM_ADMIN','FINANCE_OPERATOR')")
    public PageResponse<AuditLog> auditLogs(@RequestParam(required = false) String entityType,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(audit.list(entityType, PageRequest.of(page, Math.min(size, 200))), a -> a);
    }

    @GetMapping("/outbox")
    @PreAuthorize("hasAnyRole('ADMIN','SYSTEM_ADMIN')")
    public List<OutboxEvent> outbox(@RequestParam(defaultValue = "DEAD") OutboxEvent.Status status) {
        return outboxRepo.findByStatusOrderByCreatedAtDesc(status, PageRequest.of(0, 100));
    }

    @PostMapping("/outbox/{id}/replay")
    @PreAuthorize("hasAnyRole('ADMIN','SYSTEM_ADMIN')")
    public void replay(@PathVariable UUID id) {
        outbox.replay(id);
        audit.record("OUTBOX_REPLAY", "OutboxEvent", id, null, null);
    }

    // ---------------------------------------------------------------- reports

    /** Operational / finance export with permission checks (FR-ADM-05). */
    @GetMapping("/reports/orders.csv")
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE_OPERATOR')")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> ordersCsv(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (to.isBefore(from) || from.plusDays(366).isBefore(to)) throw ApiException.badRequest("RANGE", "Choose a range up to one year");
        List<Order> list = orders.findByCreatedAtBetweenOrderByCreatedAtAsc(from.atStartOfDay(IST).toInstant(),
                to.plusDays(1).atStartOfDay(IST).toInstant());
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(IST);
        StringBuilder sb = new StringBuilder("order_number,created_at,customer,email,status,payment_status,payment_method,items,subtotal,discount,tax,shipping,cod_fee,total,refunded,promo\n");
        for (Order o : list) {
            sb.append(String.join(",", o.getOrderNumber(), f.format(o.getCreatedAt()), csv(o.getCustomerName()),
                    csv(o.getCustomerEmail()), o.getStatus().name(), o.getPaymentStatus().name(), o.getPaymentMethod(),
                    String.valueOf(o.getItems().stream().mapToInt(i -> i.getQuantity()).sum()),
                    o.getSubtotal().toPlainString(), o.getDiscount().toPlainString(), o.getTax().toPlainString(),
                    o.getShipping().toPlainString(), o.getCodFee().toPlainString(), o.getTotal().toPlainString(),
                    String.valueOf(o.getRefundedAmount()), csv(o.getPromoCode()))).append('\n');
        }
        audit.record("REPORT_EXPORT", "Report", "orders.csv", null, Map.of("from", from.toString(), "to", to.toString()));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=sharkbuz-orders-" + from + "-to-" + to + ".csv")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Quote values and neutralise spreadsheet formula injection. */
    private static String csv(String v) {
        if (v == null) return "";
        String s = v;
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
