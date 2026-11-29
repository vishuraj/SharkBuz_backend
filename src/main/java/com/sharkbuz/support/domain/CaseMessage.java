package com.sharkbuz.support.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "support_case_messages")
@Getter
@Setter
public class CaseMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "case_id")
    private SupportCase supportCase;
    private UUID authorId;
    @Column(length = 120)
    private String authorName;
    private boolean staff;
    /** Internal notes are hidden from customers. */
    private boolean internal;
    @Column(nullable = false, length = 3000)
    private String body;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}
