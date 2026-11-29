package com.sharkbuz.identity.domain;

import com.sharkbuz.shared.BaseEntity;
import com.sharkbuz.shared.security.Role;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

@Entity
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(name = "uk_users_email", columnNames = "email"),
        @UniqueConstraint(name = "uk_users_mobile", columnNames = "mobile")})
@Getter
@Setter
public class User extends BaseEntity {
    public enum Status { ACTIVE, DISABLED }

    @Column(nullable = false, length = 160)
    private String email;
    @Column(length = 20)
    private String mobile;
    @Column(nullable = false, length = 120)
    private String fullName;
    @Column(nullable = false)
    private String passwordHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private Set<Role> roles = EnumSet.of(Role.CUSTOMER);

    /** Consent and privacy preferences (FR-AUTH-04). */
    private boolean marketingConsent;
    private Instant termsAcceptedAt;
    private boolean emailVerified;
    private Instant lastLoginAt;
    /** For PRINT_PARTNER users: the partner account they may act for. */
    private java.util.UUID partnerId;
}
