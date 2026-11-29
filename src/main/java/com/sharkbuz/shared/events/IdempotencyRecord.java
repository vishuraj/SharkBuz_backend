package com.sharkbuz.shared.events;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Prevents duplicate orders, payments, refunds, webhook processing and production jobs (SRS 8.7). */
@Entity
@Table(name = "idempotency_records",
        uniqueConstraints = @UniqueConstraint(name = "uk_idem_scope_key", columnNames = {"scope", "idempotencyKey"}))
@Getter
@Setter
public class IdempotencyRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, length = 60)
    private String scope;
    @Column(nullable = false, length = 200)
    private String idempotencyKey;
    private String requestHash;
    @Column(columnDefinition = "TEXT")
    private String responseJson;
    private Instant expiresAt;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}
