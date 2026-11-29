package com.sharkbuz.shipping.application;

import com.sharkbuz.order.application.OrderService;
import com.sharkbuz.order.domain.Order;
import com.sharkbuz.order.domain.OrderItem;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.events.OutboxEvent;
import com.sharkbuz.shared.events.OutboxHandler;
import com.sharkbuz.shared.events.OutboxService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shipping.domain.Shipment;
import com.sharkbuz.shipping.domain.TrackingEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Shipping & tracking (FR-FUL-05). Reacts to ORDER_PACKED from production via the outbox. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShippingService implements OutboxHandler {
    private final Shipment.Repo shipments;
    private final ShippingProvider provider;
    private final OrderService orders;
    private final OutboxService outbox;

    @Override
    public String eventType() {
        return "ORDER_PACKED";
    }

    @Override
    public void handle(OutboxEvent event) {
        Map<?, ?> payload = Json.read(event.getPayload(), Map.class);
        createForOrder(UUID.fromString(String.valueOf(payload.get("orderId"))));
    }

    /** Idempotent: one active shipment per order. */
    @Transactional
    public Shipment createForOrder(UUID orderId) {
        var existing = shipments.findFirstByOrderIdOrderByCreatedAtDesc(orderId);
        if (existing.isPresent() && existing.get().getStatus() != Shipment.Status.RTO) return existing.get();
        Order o = orders.byId(orderId);
        int weight = o.getItems().stream().mapToInt(i -> i.getQuantity() * weightOf(i)).sum() + 100;
        ShippingProvider.Booking b = provider.book(o.getOrderNumber(), o.getShipPostalCode(), weight, o.getDelivery());
        Shipment s = new Shipment();
        s.setOrderId(o.getId());
        s.setOrderNumber(o.getOrderNumber());
        s.setProvider(provider.code());
        s.setAwb(b.awb());
        s.setService(o.getDelivery() == null ? "STANDARD" : o.getDelivery());
        s.setLabelKey(b.labelKey());
        s.setWeightGrams(weight);
        s.setExpectedDelivery(b.expectedDelivery());
        s.setStatus(Shipment.Status.LABEL_CREATED);
        track(s, "LABEL_CREATED", "Shipping label created (AWB " + b.awb() + ")", "SharkBuz Fulfilment Hub");
        s.setStatus(Shipment.Status.PICKUP_SCHEDULED);
        s.setPickupScheduledAt(Instant.now());
        track(s, "PICKUP_SCHEDULED", "Courier pickup scheduled", "SharkBuz Fulfilment Hub");
        shipments.save(s);
        orders.event(o, "SHIPMENT", "Shipment booked with " + provider.code() + " - AWB " + b.awb(), true);
        return s;
    }

    @Transactional
    public Shipment advance(UUID shipmentId, Shipment.Status next, String location, String description) {
        Shipment s = shipments.findById(shipmentId).orElseThrow(() -> ApiException.notFound("Shipment"));
        return apply(s, next, location, description);
    }

    @Transactional
    public Shipment applyByAwb(String awb, Shipment.Status next, String location, String description) {
        Shipment s = shipments.findByAwb(awb).orElseThrow(() -> ApiException.notFound("Shipment"));
        if (s.getStatus() == next) return s;
        return apply(s, next, location, description);
    }

    private Shipment apply(Shipment s, Shipment.Status next, String location, String description) {
        if (!s.getStatus().canMoveTo(next))
            throw ApiException.conflict("INVALID_TRANSITION", "Shipment cannot move from " + s.getStatus() + " to " + next);
        s.setStatus(next);
        track(s, next.name(), description == null ? defaultText(next) : description, location);
        Order o = orders.byId(s.getOrderId());
        switch (next) {
            case IN_TRANSIT -> {
                if (s.getDispatchedAt() == null) {
                    s.setDispatchedAt(Instant.now());
                    if (o.getStatus() == OrderStatus.ON_HOLD || o.getStatus() == OrderStatus.READY_TO_SHIP)
                        orders.transition(o, OrderStatus.SHIPPED, "Shipped via " + s.getProvider() + " - AWB " + s.getAwb());
                    outbox.publish("Order", o.getId(), "SHIPMENT_DISPATCHED", Map.of("orderId", o.getId().toString()));
                }
            }
            case DELIVERED -> {
                s.setDeliveredAt(Instant.now());
                if (o.getStatus() == OrderStatus.READY_TO_SHIP) orders.transition(o, OrderStatus.SHIPPED, null);
                orders.transition(o, OrderStatus.DELIVERED, null);
                if (o.getPaymentStatus() == Order.PaymentStatus.COD_PENDING) {
                    o.setPaymentStatus(Order.PaymentStatus.COD_COLLECTED);
                    o.setPaidAt(Instant.now());
                }
            }
            case EXCEPTION, RTO, LOST -> {
                orders.event(o, "SHIPPING_" + next.name(), "Delivery issue: " + defaultText(next) +
                        ". Our support team will contact you.", true);
                outbox.publish("Order", o.getId(), "SHIPMENT_EXCEPTION", Map.of("orderId", o.getId().toString(),
                        "status", next.name(), "awb", s.getAwb()));
            }
            default -> {
            }
        }
        return s;
    }

    private void track(Shipment s, String code, String description, String location) {
        TrackingEvent e = new TrackingEvent();
        e.setShipment(s);
        e.setEventCode(code);
        e.setDescription(description);
        e.setLocation(location);
        s.getEvents().add(e);
    }

    private static String defaultText(Shipment.Status s) {
        return switch (s) {
            case IN_TRANSIT -> "Picked up and in transit";
            case OUT_FOR_DELIVERY -> "Out for delivery";
            case DELIVERED -> "Delivered";
            case EXCEPTION -> "Delivery exception reported by courier";
            case RTO -> "Returning to origin";
            case LOST -> "Shipment reported lost";
            default -> s.name();
        };
    }

    private static int weightOf(OrderItem i) {
        try {
            Map<?, ?> m = Json.read(i.getVariantSnapshotJson(), Map.class);
            return ((Number) m.get("weightGrams")).intValue();
        } catch (Exception e) {
            return 250;
        }
    }
}
