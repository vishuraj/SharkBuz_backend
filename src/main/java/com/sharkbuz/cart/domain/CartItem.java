package com.sharkbuz.cart.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Cart line referencing the exact variant, immutable design version and server quote (FR-CHK-01). */
@Entity
@Table(name = "cart_items")
@Getter
@Setter
public class CartItem {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cart_id")
    private Cart cart;
    @Column(nullable = false)
    private UUID productId;
    @Column(nullable = false)
    private UUID variantId;
    @Column(nullable = false, length = 80)
    private String sku;
    @Column(columnDefinition = "TEXT")
    private String selectionsJson;
    private UUID designVersionId;
    @Column(nullable = false)
    private UUID quoteId;
    private int quantity;
    /** Customer-chosen print method override, null = use recommendation. */
    @Column(length = 30)
    private String preferredMethod;
    @Column(precision = 12, scale = 2)
    private BigDecimal unitPrice;
    @Column(precision = 12, scale = 2)
    private BigDecimal itemNet;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}
