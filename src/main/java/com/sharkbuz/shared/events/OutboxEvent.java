package com.sharkbuz.shared.events;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Transactional outbox row (SRS 7.4): written in the same transaction as the domain change. */
@Entity
@Table(name = "outbox_events", indexes = @Index(name = "ix_outbox_status_due", columnList = "status,nextAttemptAt"))
@Getter
@Setter
public class OutboxEvent {
    public enum Status { PENDING, PUBLISHED, DEAD }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private String aggregateType;
    @Column(nullable = false)
    private String aggregateId;
    @Column(nullable = false)
    private String eventType;
    @Column(columnDefinition = "TEXT")
    private String payload;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING;
    private int attempts;
    private Instant nextAttemptAt = Instant.now();
    @Column(length = 1000)
    private String lastError;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();
    private Instant publishedAt;
}
