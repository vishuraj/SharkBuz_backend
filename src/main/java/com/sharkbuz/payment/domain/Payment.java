package com.sharkbuz.payment.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Entity
@Table(name = "payments",
        uniqueConstraints = {@UniqueConstraint(name = "uk_payments_provider_ref", columnNames = "providerRef"),
                @UniqueConstraint(name = "uk_payments_idem", columnNames = "idempotencyKey")},
        indexes = @Index(name = "ix_payments_order", columnList = "orderId"))
@Getter
@Setter
public class Payment extends BaseEntity {
    /** Payment state machine (SRS 8.6). */
    public enum Status { INITIATED, PENDING, CAPTURED, FAILED, CANCELLED, REFUND_PENDING, PARTIALLY_REFUNDED, REFUNDED }

    @Column(nullable = false)
    private UUID orderId;
    @Column(nullable = false, length = 24)
    private String orderNumber;
    @Column(nullable = false, length = 30)
    private String provider;
    @Column(nullable = false, length = 60)
    private String providerRef;
    @Column(length = 20)
    private String method;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal amount;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal refundedAmount = BigDecimal.ZERO;
    @Column(nullable = false, length = 3)
    private String currency = "INR";
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.INITIATED;
    @Column(nullable = false, length = 120)
    private String idempotencyKey;
    private Instant capturedAt;
    @Column(length = 300)
    private String failureReason;

    public interface Repo extends JpaRepository<Payment, UUID> {
        Optional<Payment> findByProviderRef(String providerRef);

        List<Payment> findByOrderIdOrderByCreatedAtDesc(UUID orderId);

        Optional<Payment> findByIdempotencyKey(String key);

        List<Payment> findByStatusAndCreatedAtBefore(Status status, Instant before);
    }
}
