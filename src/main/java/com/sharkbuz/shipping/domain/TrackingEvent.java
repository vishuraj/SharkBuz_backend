package com.sharkbuz.shipping.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tracking_events", indexes = @Index(name = "ix_tracking_shipment_time", columnList = "shipment_id,eventTime"))
@Getter
@Setter
public class TrackingEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shipment_id")
    private Shipment shipment;
    @Column(nullable = false, length = 30)
    private String eventCode;
    @Column(length = 300)
    private String description;
    @Column(length = 120)
    private String location;
    @Column(nullable = false)
    private Instant eventTime = Instant.now();
}
