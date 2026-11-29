package com.sharkbuz.order.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Order timeline entry shown to customers and operations. */
@Entity
@Table(name = "order_events")
@Getter
@Setter
public class OrderEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    private Order order;
    @Column(length = 30)
    private String status;
    @Column(nullable = false, length = 400)
    private String message;
    private boolean customerVisible = true;
    @Column(length = 160)
    private String actor;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}
