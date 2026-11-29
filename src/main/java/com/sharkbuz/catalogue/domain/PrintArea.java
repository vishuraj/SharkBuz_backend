package com.sharkbuz.catalogue.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/**
 * Region where artwork may be printed (FR-CAT-04). Physical size in mm drives DPI validation;
 * the mockup box (fractions 0..1 of the mockup canvas) drives the studio overlay.
 */
@Entity
@Table(name = "print_areas")
@Getter
@Setter
public class PrintArea {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id")
    private Product product;
    /** FRONT, BACK, LEFT_SLEEVE, WRAP ... */
    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 60)
    private String name;
    /** Which mockup view the area belongs to: front | back. */
    @Column(name = "view_side", nullable = false, length = 10)
    private String view = "front";
    private int widthMm;
    private int heightMm;
    private double boxX;
    private double boxY;
    private double boxW;
    private double boxH;
    /** Safe-area inset in mm from each edge. */
    private int safeInsetMm = 5;
    /** Minimum effective resolution of raster artwork at print size. */
    private int minDpi = 150;
    private int sortOrder;
}
