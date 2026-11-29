package com.sharkbuz.catalogue.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sharkbuz.shared.Json;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Sellable SKU = product + variant-defining option combination (FR-CAT-03). */
@Entity
@Table(name = "product_variants", uniqueConstraints = @UniqueConstraint(name = "uk_variants_sku", columnNames = "sku"))
@Getter
@Setter
public class ProductVariant {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id")
    private Product product;
    @Column(nullable = false, length = 80)
    private String sku;
    @Column(columnDefinition = "TEXT", nullable = false)
    private String optionValuesJson;
    @Column(precision = 12, scale = 2)
    private BigDecimal priceDelta = BigDecimal.ZERO;
    private int stock = 1000;
    private int weightGrams = 200;
    /** Supplier/partner SKU mapping. */
    @Column(length = 80)
    private String supplierSku;
    private boolean active = true;

    public Map<String, String> optionValues() {
        Map<String, String> m = Json.read(optionValuesJson, new TypeReference<TreeMap<String, String>>() {
        });
        return m == null ? Map.of() : m;
    }

    public void optionValues(Map<String, String> values) {
        this.optionValuesJson = Json.write(new TreeMap<>(values));
    }
}
