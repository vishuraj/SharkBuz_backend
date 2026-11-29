package com.sharkbuz.catalogue.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "products",
        uniqueConstraints = @UniqueConstraint(name = "uk_products_slug", columnNames = "slug"),
        indexes = {@Index(name = "ix_products_category", columnList = "category_id"),
                @Index(name = "ix_products_status", columnList = "status")})
@Getter
@Setter
public class Product extends BaseEntity {
    public enum Status { DRAFT, ACTIVE, COMING_SOON, ARCHIVED }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id")
    private Category category;

    @Column(nullable = false, length = 160)
    private String name;
    @Column(nullable = false, length = 180)
    private String slug;
    @Column(length = 300)
    private String shortDescription;
    @Column(columnDefinition = "TEXT")
    private String description;
    /** Product family: TSHIRT, HOODIE, MUG, CAP, BAG, ... */
    @Column(nullable = false, length = 40)
    private String productType;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal basePrice;
    @Column(precision = 12, scale = 2)
    private BigDecimal mrp;
    /** GST rate in percent, e.g. 5.00 or 12.00 or 18.00. */
    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal taxRate = new BigDecimal("5.00");
    @Column(length = 12)
    private String hsnCode;

    private boolean featured;
    private boolean customisable = true;
    @Column(length = 40)
    private String badge;
    /** Mockup template key rendered by the storefront (tshirt, hoodie, mug, cap, tote, ...). */
    @Column(nullable = false, length = 40)
    private String mockupType;
    @Column(length = 9)
    private String defaultColor = "#FFFFFF";
    private int leadTimeDays = 4;
    private int minQty = 1;
    private int maxQty = 500;
    /** JSON array of bullet highlights. */
    @Column(columnDefinition = "TEXT")
    private String highlightsJson;

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<ProductOption> options = new ArrayList<>();

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sku ASC")
    private List<ProductVariant> variants = new ArrayList<>();

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<PrintArea> printAreas = new ArrayList<>();

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("priority ASC")
    private List<ProductPrintMethod> printMethods = new ArrayList<>();

    public boolean isOrderable() {
        return status == Status.ACTIVE;
    }
}
