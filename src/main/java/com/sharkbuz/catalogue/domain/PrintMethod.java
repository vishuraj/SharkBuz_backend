package com.sharkbuz.catalogue.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/** Print technology. Customers see {@code customerLabel}, never the jargon (FR-PRN-02). */
@Entity
@Table(name = "print_methods", uniqueConstraints = @UniqueConstraint(name = "uk_print_methods_code", columnNames = "code"))
@Getter
@Setter
public class PrintMethod {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 80)
    private String name;
    @Column(nullable = false, length = 80)
    private String customerLabel;
    @Column(length = 400)
    private String description;
    @Column(length = 200)
    private String bestFor;
    private boolean active = true;
}
