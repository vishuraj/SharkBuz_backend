package com.sharkbuz.order.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sharkbuz.design.application.AssetService;
import com.sharkbuz.order.domain.Order;
import com.sharkbuz.order.domain.OrderItem;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.payment.domain.Payment;
import com.sharkbuz.payment.domain.Refund;
import com.sharkbuz.production.domain.ProductionJob;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.PageResponse;
import com.sharkbuz.shipping.domain.Shipment;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read models for customer and operations order screens. */
@Service
@RequiredArgsConstructor
public class OrderQueryService {
    private final Order.Repo orders;
    private final OrderService orderService;
    private final AssetService assets;
    private final Shipment.Repo shipments;
    private final ProductionJob.Repo jobs;
    private final Payment.Repo payments;
    private final Refund.Repo refunds;

    public record OrderSummary(UUID id, String orderNumber, String status, String paymentStatus, String paymentMethod,
                               BigDecimal total, int itemCount, String firstProduct, String previewUrl,
                               String mockupType, String colorHex, String customerName, String customerEmail,
                               Instant createdAt, LocalDate expectedDeliveryDate) {
    }

    public record ItemView(UUID id, UUID productId, String productName, String mockupType, String colorHex, String sku,
                           Map<String, Object> labels, UUID designId, UUID designVersionId, String previewUrl,
                           String printMethodCode, String printMethodLabel, String recommendationReason, int quantity,
                           BigDecimal unitPrice, BigDecimal lineTotal, BigDecimal taxRate, String productionStatus,
                           Object priceLines) {
    }

    public record EventView(String status, String message, String actor, boolean customerVisible, Instant createdAt) {
    }

    public record TrackingView(String provider, String awb, String service, String status, LocalDate expectedDelivery,
                               Instant dispatchedAt, Instant deliveredAt, List<Map<String, Object>> events) {
    }

    public record JobView(UUID id, UUID orderItemId, String productName, String sku, int quantity, String status,
                          String methodCode, String partnerName, String externalJobRef, boolean superseded,
                          UUID reprintOf, String lastNote, LocalDate dueDate, Instant createdAt, List<String> next) {
        public static JobView of(ProductionJob j) {
            return new JobView(j.getId(), j.getOrderItemId(), j.getProductName(), j.getSku(), j.getQuantity(),
                    j.getStatus().name(), j.getMethodCode(), j.getPartnerName(), j.getExternalJobRef(), j.isSuperseded(),
                    j.getReprintOf(), j.getLastNote(), j.getDueDate(), j.getCreatedAt(),
                    j.getStatus().next().stream().map(Enum::name).toList());
        }
    }

    public record OrderDetail(UUID id, String orderNumber, String status, String paymentStatus, String paymentMethod,
                              String customerName, String customerEmail, Object address, List<ItemView> items,
                              BigDecimal subtotal, BigDecimal discount, String promoCode, BigDecimal tax,
                              BigDecimal shipping, BigDecimal codFee, BigDecimal total, BigDecimal refundedAmount,
                              String delivery, LocalDate expectedDeliveryDate, Instant createdAt, Instant paidAt,
                              String cancelReason, String customerNote, int ruleVersion, List<EventView> timeline,
                              TrackingView tracking, boolean canCancel, boolean canPay, List<String> nextStatuses,
                              List<JobView> jobs, List<Map<String, Object>> payments, List<Map<String, Object>> refunds) {
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderSummary> mine(UUID userId, int page, int size) {
        return PageResponse.of(orders.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(page, Math.min(size, 50))), this::summary);
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderSummary> search(String q, OrderStatus status, Order.PaymentStatus paymentStatus,
                                             Instant from, Instant to, int page, int size) {
        Specification<Order> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (status != null) ps.add(cb.equal(root.get("status"), status));
            if (paymentStatus != null) ps.add(cb.equal(root.get("paymentStatus"), paymentStatus));
            if (from != null) ps.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            if (to != null) ps.add(cb.lessThan(root.get("createdAt"), to));
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase() + "%";
                ps.add(cb.or(cb.like(cb.lower(root.get("orderNumber")), like),
                        cb.like(cb.lower(root.get("customerEmail")), like),
                        cb.like(cb.lower(root.get("customerName")), like)));
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };
        return PageResponse.of(orders.findAll(spec, PageRequest.of(page, Math.min(size, 100), Sort.by("createdAt").descending())), this::summary);
    }

    @Transactional(readOnly = true)
    public OrderDetail detail(String orderNumber, boolean staff) {
        Order o = orderService.accessible(orderNumber);
        List<ProductionJob> orderJobs = jobs.findByOrderIdOrderByCreatedAtAsc(o.getId());
        List<ItemView> items = o.getItems().stream().map(i -> item(i, orderJobs)).toList();
        List<EventView> timeline = o.getEvents().stream().filter(e -> staff || e.isCustomerVisible())
                .map(e -> new EventView(e.getStatus(), e.getMessage(), staff ? e.getActor() : null, e.isCustomerVisible(), e.getCreatedAt()))
                .toList();
        boolean canPay = (o.getStatus() == OrderStatus.PENDING_PAYMENT || o.getStatus() == OrderStatus.PAYMENT_FAILED)
                && !"COD".equals(o.getPaymentMethod());
        List<Map<String, Object>> pays = staff ? payments.findByOrderIdOrderByCreatedAtDesc(o.getId()).stream()
                .map(p -> Map.<String, Object>of("provider", p.getProvider(), "providerRef", p.getProviderRef(),
                        "amount", p.getAmount(), "status", p.getStatus().name(), "method", String.valueOf(p.getMethod()),
                        "createdAt", p.getCreatedAt(), "capturedAt", String.valueOf(p.getCapturedAt()))).toList() : List.of();
        List<Map<String, Object>> refs = refunds.findByOrderIdOrderByCreatedAtDesc(o.getId()).stream()
                .map(r -> Map.<String, Object>of("amount", r.getAmount(), "status", r.getStatus().name(),
                        "reason", String.valueOf(r.getReason()), "createdAt", r.getCreatedAt())).toList();
        return new OrderDetail(o.getId(), o.getOrderNumber(), o.getStatus().name(), o.getPaymentStatus().name(),
                o.getPaymentMethod(), o.getCustomerName(), o.getCustomerEmail(), Json.read(o.getAddressSnapshotJson(), Map.class),
                items, o.getSubtotal(), o.getDiscount(), o.getPromoCode(), o.getTax(), o.getShipping(), o.getCodFee(),
                o.getTotal(), o.getRefundedAmount(), o.getDelivery(), o.getExpectedDeliveryDate(), o.getCreatedAt(),
                o.getPaidAt(), o.getCancelReason(), o.getCustomerNote(), o.getRuleVersion(), timeline, tracking(o.getId()),
                o.getStatus().customerCancellable(), canPay, o.getStatus().next().stream().map(Enum::name).toList(),
                staff ? orderJobs.stream().map(JobView::of).toList() : List.of(), pays, refs);
    }

    @Transactional(readOnly = true)
    public TrackingView tracking(String orderNumber) {
        Order o = orderService.accessible(orderNumber);
        return tracking(o.getId());
    }

    private TrackingView tracking(UUID orderId) {
        return shipments.findFirstByOrderIdOrderByCreatedAtDesc(orderId).map(s -> new TrackingView(s.getProvider(),
                s.getAwb(), s.getService(), s.getStatus().name(), s.getExpectedDelivery(), s.getDispatchedAt(),
                s.getDeliveredAt(), s.getEvents().stream().map(e -> Map.<String, Object>of("code", e.getEventCode(),
                        "description", String.valueOf(e.getDescription()), "location", String.valueOf(e.getLocation()),
                        "time", e.getEventTime())).toList())).orElse(null);
    }

    private ItemView item(OrderItem i, List<ProductionJob> orderJobs) {
        Map<String, Object> snap = Json.read(i.getVariantSnapshotJson(), new TypeReference<Map<String, Object>>() {
        });
        @SuppressWarnings("unchecked")
        Map<String, Object> labels = snap == null ? Map.of() : (Map<String, Object>) snap.getOrDefault("labels", Map.of());
        String prodStatus = orderJobs.stream().filter(j -> j.getOrderItemId().equals(i.getId()) && !j.isSuperseded())
                .reduce((a, b) -> b).map(j -> j.getStatus().name()).orElse(null);
        return new ItemView(i.getId(), i.getProductId(), i.getProductName(), i.getMockupType(), i.getColorHex(), i.getSku(),
                labels, i.getDesignId(), i.getDesignVersionId(), assets.url(i.getPreviewAssetId()), i.getPrintMethodCode(),
                i.getPrintMethodLabel(), i.getRecommendationReason(), i.getQuantity(), i.getUnitPrice(), i.getLineTotal(),
                i.getTaxRate(), prodStatus, Json.read(i.getPriceLinesJson(), Object.class));
    }

    public OrderSummary summary(Order o) {
        OrderItem first = o.getItems().isEmpty() ? null : o.getItems().get(0);
        return new OrderSummary(o.getId(), o.getOrderNumber(), o.getStatus().name(), o.getPaymentStatus().name(),
                o.getPaymentMethod(), o.getTotal(), o.getItems().stream().mapToInt(OrderItem::getQuantity).sum(),
                first == null ? null : first.getProductName(), first == null ? null : assets.url(first.getPreviewAssetId()),
                first == null ? null : first.getMockupType(), first == null ? null : first.getColorHex(),
                o.getCustomerName(), o.getCustomerEmail(), o.getCreatedAt(), o.getExpectedDeliveryDate());
    }
}
