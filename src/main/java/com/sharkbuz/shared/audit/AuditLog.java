package com.sharkbuz.shared.audit;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "audit_logs", indexes = @Index(name = "ix_audit_entity", columnList = "entityType,entityId"))
@Getter
@Setter
public class AuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID actorId;
    private String actorEmail;
    @Column(nullable = false)
    private String action;
    @Column(nullable = false)
    private String entityType;
    private String entityId;
    @Column(columnDefinition = "TEXT")
    private String beforeJson;
    @Column(columnDefinition = "TEXT")
    private String afterJson;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}
