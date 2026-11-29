package com.sharkbuz.pricing.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Server-side persisted, versioned, expiring quote for one configured item (FR-PRICE-03, SRS 8.4). */
@Entity
@Table(name = "quotes")
@Getter
@Setter
public class Quote {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID userId;
    @Column(nullable = false)
    private UUID productId;
    @Column(nullable = false)
    private UUID variantId;
    @Column(nullable = false, length = 80)
    private String sku;
    private int quantity;
    @Column(columnDefinition = "TEXT")
    private String selectionsJson;
    private UUID designVersionId;
    @Column(length = 30)
    private String printMethodCode;
    @Column(length = 300)
    private String recommendationReason;
    private boolean methodOverridden;
    private boolean printable;
    @Column(length = 300)
    private String blockingReason;
    @Column(nullable = false, length = 3)
    private String currency = "INR";
    @Column(precision = 12, scale = 2)
    private BigDecimal unitPrice;
    /** Net item amount after quantity discount, before promo/tax/shipping - used by cart pricing. */
    @Column(precision = 12, scale = 2)
    private BigDecimal itemNet;
    @Column(precision = 12, scale = 2)
    private BigDecimal subtotal;
    @Column(precision = 12, scale = 2)
    private BigDecimal discount;
    @Column(precision = 12, scale = 2)
    private BigDecimal tax;
    @Column(precision = 12, scale = 2)
    private BigDecimal shipping;
    @Column(precision = 12, scale = 2)
    private BigDecimal total;
    @Column(precision = 5, scale = 2)
    private BigDecimal taxRate;
    private int ruleVersion;
    @Column(columnDefinition = "TEXT")
    private String linesJson;
    @Column(columnDefinition = "TEXT")
    private String artworkSummaryJson;
    @Column(nullable = false)
    private Instant expiresAt;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public boolean isExpired() {
        return Instant.now().isAfter(expiresAt);
    }

    public interface Repo extends JpaRepository<Quote, UUID> {
    }
}
