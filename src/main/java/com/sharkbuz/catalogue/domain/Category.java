package com.sharkbuz.catalogue.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Entity
@Table(name = "categories", uniqueConstraints = @UniqueConstraint(name = "uk_categories_slug", columnNames = "slug"))
@Getter
@Setter
public class Category extends BaseEntity {
    private UUID parentId;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(nullable = false, length = 140)
    private String slug;
    @Column(length = 500)
    private String description;
    /** Icon key understood by the storefront (e.g. "shirt", "mug", "bag"). */
    @Column(length = 40)
    private String icon;
    private int displayOrder;
    private boolean active = true;
}
