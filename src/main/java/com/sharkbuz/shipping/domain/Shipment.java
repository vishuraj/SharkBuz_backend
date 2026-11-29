package com.sharkbuz.shipping.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Entity
@Table(name = "shipments", uniqueConstraints = @UniqueConstraint(name = "uk_shipments_awb", columnNames = "awb"),
        indexes = @Index(name = "ix_shipments_order", columnList = "orderId"))
@Getter
@Setter
public class Shipment extends BaseEntity {
    /** Shipment state machine (SRS 8.6). */
    public enum Status {
        CREATED, LABEL_CREATED, PICKUP_SCHEDULED, IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERED, EXCEPTION, RTO, LOST;

        private static final Map<Status, Set<Status>> ALLOWED = Map.of(
                CREATED, EnumSet.of(LABEL_CREATED, EXCEPTION),
                LABEL_CREATED, EnumSet.of(PICKUP_SCHEDULED, EXCEPTION),
                PICKUP_SCHEDULED, EnumSet.of(IN_TRANSIT, EXCEPTION),
                IN_TRANSIT, EnumSet.of(OUT_FOR_DELIVERY, DELIVERED, EXCEPTION, RTO, LOST),
                OUT_FOR_DELIVERY, EnumSet.of(DELIVERED, EXCEPTION, RTO),
                EXCEPTION, EnumSet.of(PICKUP_SCHEDULED, IN_TRANSIT, OUT_FOR_DELIVERY, RTO, LOST),
                DELIVERED, EnumSet.noneOf(Status.class),
                RTO, EnumSet.noneOf(Status.class),
                LOST, EnumSet.noneOf(Status.class));

        public boolean canMoveTo(Status s) {
            return ALLOWED.getOrDefault(this, Set.of()).contains(s);
        }

        public Set<Status> next() {
            return ALLOWED.getOrDefault(this, Set.of());
        }
    }

    @Column(nullable = false)
    private UUID orderId;
    @Column(nullable = false, length = 24)
    private String orderNumber;
    @Column(nullable = false, length = 40)
    private String provider;
    @Column(nullable = false, length = 40)
    private String awb;
    @Column(nullable = false, length = 20)
    private String service;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.CREATED;
    private String labelKey;
    private int weightGrams;
    private LocalDate expectedDelivery;
    private Instant pickupScheduledAt;
    private Instant dispatchedAt;
    private Instant deliveredAt;

    @OneToMany(mappedBy = "shipment", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("eventTime ASC")
    private List<TrackingEvent> events = new ArrayList<>();

    public interface Repo extends JpaRepository<Shipment, UUID> {
        Optional<Shipment> findFirstByOrderIdOrderByCreatedAtDesc(UUID orderId);

        Optional<Shipment> findByAwb(String awb);

        Page<Shipment> findAllByOrderByCreatedAtDesc(Pageable pageable);

        Page<Shipment> findByStatusOrderByCreatedAtDesc(Status status, Pageable pageable);
    }
}
