package com.sharkbuz.order.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Immutable order line: snapshots price, tax, variant, print method, recommendation and
 * design version at the time of purchase (SRS 7.4).
 */
@Entity
@Table(name = "order_items")
@Getter
@Setter
public class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    private Order order;
    @Column(nullable = false)
    private UUID productId;
    @Column(nullable = false, length = 160)
    private String productName;
    @Column(length = 40)
    private String mockupType;
    @Column(length = 9)
    private String colorHex;
    @Column(nullable = false)
    private UUID variantId;
    @Column(nullable = false, length = 80)
    private String sku;
    @Column(columnDefinition = "TEXT", nullable = false)
    private String variantSnapshotJson;
    private UUID designId;
    private UUID designVersionId;
    private UUID previewAssetId;
    @Column(length = 30)
    private String printMethodCode;
    @Column(length = 80)
    private String printMethodLabel;
    @Column(length = 300)
    private String recommendationReason;
    private int ruleVersion;
    private int quantity;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal unitPrice;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal lineTotal;
    @Column(precision = 5, scale = 2, nullable = false)
    private BigDecimal taxRate;
    @Column(columnDefinition = "TEXT")
    private String priceLinesJson;
    /** Design document + print-area geometry frozen for production. */
    @Column(columnDefinition = "TEXT")
    private String productionSnapshotJson;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public interface Repo extends JpaRepository<OrderItem, UUID> {
    }
}
