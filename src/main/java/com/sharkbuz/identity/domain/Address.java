package com.sharkbuz.identity.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Entity
@Table(name = "addresses", indexes = @Index(name = "ix_addresses_user", columnList = "userId"))
@Getter
@Setter
public class Address extends BaseEntity {
    @Column(nullable = false)
    private UUID userId;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(nullable = false, length = 20)
    private String phone;
    @Column(nullable = false)
    private String line1;
    private String line2;
    @Column(nullable = false, length = 80)
    private String city;
    @Column(nullable = false, length = 80)
    private String state;
    @Column(nullable = false, length = 12)
    private String postalCode;
    @Column(nullable = false, length = 2)
    private String country = "IN";
    private boolean isDefault;
}
