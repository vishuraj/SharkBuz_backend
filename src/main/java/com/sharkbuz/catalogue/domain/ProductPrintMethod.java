package com.sharkbuz.catalogue.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Product x print method capability with partner-supplied constraints and costs.
 * These rows feed the deterministic recommendation engine (SRS 8.5).
 */
@Entity
@Table(name = "product_print_methods")
@Getter
@Setter
public class ProductPrintMethod {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id")
    private Product product;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "print_method_id")
    private PrintMethod printMethod;
    private UUID partnerId;
    /** Lower = preferred when everything else is equal. */
    private int priority = 10;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal pricePerArea = BigDecimal.ZERO;
    /** Extra charge per area when artwork contains photos / full colour raster. */
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal photoSurcharge = BigDecimal.ZERO;
    /** One-off per order line (e.g. screen setup). */
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal setupFee = BigDecimal.ZERO;
    private int minQty = 1;
    private int maxQty = 10000;
    /** Null = unlimited colours. */
    private Integer maxColors;
    private boolean supportsPhoto = true;
    private boolean supportsDarkGarments = true;
    private int leadTimeDays = 3;
    /** 1-5 durability/finish score used as a tie-breaker. */
    private int qualityScore = 3;
    private boolean active = true;
}
