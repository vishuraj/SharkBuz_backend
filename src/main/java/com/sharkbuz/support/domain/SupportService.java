package com.sharkbuz.support.domain;

import com.sharkbuz.notification.application.NotificationService;
import com.sharkbuz.order.application.OrderService;
import com.sharkbuz.order.domain.Order;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.PageResponse;
import com.sharkbuz.shared.audit.AuditService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.events.OutboxEvent;
import com.sharkbuz.shared.events.OutboxHandler;
import com.sharkbuz.shared.security.AuthPrincipal;
import com.sharkbuz.shared.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SupportService {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SupportCase.Repo cases;
    private final OrderService orders;
    private final NotificationService notifications;
    private final AuditService audit;

    public record MessageView(String authorName, boolean staff, boolean internal, String body, Instant createdAt) {
    }

    public record CaseView(UUID id, String caseNumber, String subject, String category, String status, String priority,
                           String orderNumber, String customerEmail, String assignedToEmail, String resolution,
                           boolean systemGenerated, Instant createdAt, Instant updatedAt, List<MessageView> messages) {
        static CaseView of(SupportCase c, boolean staff) {
            return new CaseView(c.getId(), c.getCaseNumber(), c.getSubject(), c.getCategory(), c.getStatus().name(),
                    c.getPriority().name(), c.getOrderNumber(), c.getCustomerEmail(), c.getAssignedToEmail(),
                    c.getResolution(), c.isSystemGenerated(), c.getCreatedAt(), c.getUpdatedAt(),
                    c.getMessages().stream().filter(m -> staff || !m.isInternal())
                            .map(m -> new MessageView(m.getAuthorName(), m.isStaff(), m.isInternal(), m.getBody(), m.getCreatedAt()))
                            .toList());
        }
    }

    @Transactional
    public CaseView open(String subject, String category, String orderNumber, String message) {
        AuthPrincipal p = CurrentUser.require();
        SupportCase c = new SupportCase();
        c.setCaseNumber(nextNumber());
        c.setUserId(p.id());
        c.setCustomerEmail(p.email());
        c.setSubject(subject.trim());
        c.setCategory(category == null ? "GENERAL" : category);
        if (orderNumber != null && !orderNumber.isBlank()) {
            Order o = orders.accessible(orderNumber.trim());
            c.setOrderId(o.getId());
            c.setOrderNumber(o.getOrderNumber());
            if ("DAMAGED".equals(category) || "WRONG_ITEM".equals(category)) c.setPriority(SupportCase.Priority.HIGH);
        }
        addMessage(c, p, message, false, false);
        cases.save(c);
        notifications.notify(p.id(), p.email(), "CASE_OPENED", "We've received your request " + c.getCaseNumber(),
                "Our support team will get back to you within 24 hours.");
        return CaseView.of(c, false);
    }

    @Transactional
    public SupportCase system(Order o, String subject, String category, SupportCase.Priority priority, String body) {
        SupportCase c = new SupportCase();
        c.setCaseNumber(nextNumber());
        c.setUserId(o.getUserId());
        c.setCustomerEmail(o.getCustomerEmail());
        c.setOrderId(o.getId());
        c.setOrderNumber(o.getOrderNumber());
        c.setSubject(subject);
        c.setCategory(category);
        c.setPriority(priority);
        c.setSystemGenerated(true);
        CaseMessage m = new CaseMessage();
        m.setSupportCase(c);
        m.setAuthorName("SharkBuz system");
        m.setStaff(true);
        m.setInternal(true);
        m.setBody(body);
        c.getMessages().add(m);
        return cases.save(c);
    }

    @Transactional(readOnly = true)
    public List<CaseView> mine() {
        return cases.findByUserIdOrderByCreatedAtDesc(CurrentUser.require().id()).stream().map(c -> CaseView.of(c, false)).toList();
    }

    @Transactional(readOnly = true)
    public CaseView get(UUID id) {
        AuthPrincipal p = CurrentUser.require();
        SupportCase c = load(id, p);
        return CaseView.of(c, p.isStaff());
    }

    @Transactional
    public CaseView reply(UUID id, String body, boolean internal) {
        AuthPrincipal p = CurrentUser.require();
        SupportCase c = load(id, p);
        boolean staff = p.isStaff();
        addMessage(c, p, body, staff, staff && internal);
        if (staff && !internal) {
            c.setStatus(SupportCase.Status.WAITING_ON_CUSTOMER);
            if (c.getUserId() != null) notifications.notify(c.getUserId(), c.getCustomerEmail(), "CASE_REPLY",
                    "Update on " + c.getCaseNumber(), body.length() > 200 ? body.substring(0, 200) + "..." : body);
        } else if (!staff) {
            c.setStatus(SupportCase.Status.OPEN);
        }
        c.setUpdatedAt(Instant.now());
        return CaseView.of(c, staff);
    }

    @Transactional(readOnly = true)
    public PageResponse<CaseView> list(SupportCase.Status status, int page, int size) {
        var p = PageRequest.of(page, Math.min(size, 100));
        var result = status == null ? cases.findAllByOrderByCreatedAtDesc(p) : cases.findByStatusOrderByCreatedAtDesc(status, p);
        return PageResponse.of(result, c -> CaseView.of(c, true));
    }

    @Transactional
    public CaseView update(UUID id, SupportCase.Status status, SupportCase.Priority priority, Boolean assignToMe, String resolution) {
        AuthPrincipal p = CurrentUser.require();
        SupportCase c = cases.findById(id).orElseThrow(() -> ApiException.notFound("Case"));
        String before = c.getStatus() + "/" + c.getPriority();
        if (status != null) c.setStatus(status);
        if (priority != null) c.setPriority(priority);
        if (Boolean.TRUE.equals(assignToMe)) {
            c.setAssignedTo(p.id());
            c.setAssignedToEmail(p.email());
            if (c.getStatus() == SupportCase.Status.OPEN) c.setStatus(SupportCase.Status.IN_PROGRESS);
        }
        if (resolution != null) c.setResolution(resolution);
        audit.record("CASE_UPDATED", "SupportCase", c.getCaseNumber(), before, c.getStatus() + "/" + c.getPriority());
        return CaseView.of(c, true);
    }

    private SupportCase load(UUID id, AuthPrincipal p) {
        SupportCase c = cases.findById(id).orElseThrow(() -> ApiException.notFound("Case"));
        if (!p.isStaff() && !p.id().equals(c.getUserId())) throw ApiException.notFound("Case");
        return c;
    }

    private void addMessage(SupportCase c, AuthPrincipal p, String body, boolean staff, boolean internal) {
        if (body == null || body.isBlank()) throw ApiException.badRequest("MESSAGE_REQUIRED", "Message is required");
        CaseMessage m = new CaseMessage();
        m.setSupportCase(c);
        m.setAuthorId(p.id());
        m.setAuthorName(staff ? p.name() + " (SharkBuz)" : p.name());
        m.setStaff(staff);
        m.setInternal(internal);
        m.setBody(body.length() > 3000 ? body.substring(0, 3000) : body);
        c.getMessages().add(m);
    }

    private String nextNumber() {
        String n;
        do n = "CS-" + (100000 + RANDOM.nextInt(900000)); while (cases.existsByCaseNumber(n));
        return n;
    }

    /** Creates operations cases for courier exceptions and production failures (SRS 11.3). */
    @Component
    @RequiredArgsConstructor
    public static class ShipmentExceptionHandler implements OutboxHandler {
        private final SupportService support;
        private final OrderService orders;

        @Override
        public String eventType() {
            return "SHIPMENT_EXCEPTION";
        }

        @Override
        public void handle(OutboxEvent e) {
            Map<?, ?> m = Json.read(e.getPayload(), Map.class);
            Order o = orders.byId(UUID.fromString(String.valueOf(m.get("orderId"))));
            support.system(o, "Courier " + m.get("status") + " for " + o.getOrderNumber(), "SHIPPING",
                    SupportCase.Priority.HIGH, "Courier reported " + m.get("status") + " on AWB " + m.get("awb") + ". Contact customer and courier.");
        }
    }

    @Component
    @RequiredArgsConstructor
    public static class ProductionFailedHandler implements OutboxHandler {
        private final SupportService support;
        private final OrderService orders;

        @Override
        public String eventType() {
            return "PRODUCTION_FAILED";
        }

        @Override
        public void handle(OutboxEvent e) {
            Map<?, ?> m = Json.read(e.getPayload(), Map.class);
            Order o = orders.byId(UUID.fromString(String.valueOf(m.get("orderId"))));
            support.system(o, "Production failure on " + o.getOrderNumber(), "PRODUCTION", SupportCase.Priority.URGENT,
                    "Job " + m.get("jobId") + " failed: " + m.get("note") + ". Decide reprint or refund per policy.");
        }
    }
}
