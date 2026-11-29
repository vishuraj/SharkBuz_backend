package com.sharkbuz.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "refunds")
@Getter
@Setter
public class Refund {
    public enum Status { PENDING, PROCESSED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID paymentId;
    @Column(nullable = false)
    private UUID orderId;
    @Column(length = 60)
    private String providerRef;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal amount;
    @Column(length = 300)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.PENDING;
    private String createdBy;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public interface Repo extends JpaRepository<Refund, UUID> {
        List<Refund> findByOrderIdOrderByCreatedAtDesc(UUID orderId);

        List<Refund> findTop50ByOrderByCreatedAtDesc();
    }
}
