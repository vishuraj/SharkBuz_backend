package com.sharkbuz.catalogue.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sharkbuz.shared.Json;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Configurable option such as colour, size, fabric, fit or quality (FR-CAT-02). */
@Entity
@Table(name = "product_options")
@Getter
@Setter
public class ProductOption {
    /** One selectable value. {@code priceDelta} is added to the unit price. */
    public record Value(String value, String label, BigDecimal priceDelta, String hex, String description) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id")
    private Product product;
    /** Machine code: color, size, fabric, fit, quality, style. */
    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 60)
    private String name;
    /** SWATCH | CHIPS | SELECT */
    @Column(nullable = false, length = 12)
    private String displayType = "CHIPS";
    /** Variant-defining options (colour/size) produce SKUs; others are surcharges only. */
    private boolean variantDefining;
    private int sortOrder;
    @Column(columnDefinition = "TEXT", nullable = false)
    private String valuesJson = "[]";

    public List<Value> values() {
        List<Value> v = Json.read(valuesJson, new TypeReference<List<Value>>() {
        });
        return v == null ? List.of() : v;
    }

    public void values(List<Value> values) {
        this.valuesJson = Json.write(values);
    }
}
