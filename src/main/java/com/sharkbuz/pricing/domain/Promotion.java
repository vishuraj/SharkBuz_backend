package com.sharkbuz.pricing.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Entity
@Table(name = "promotions", uniqueConstraints = @UniqueConstraint(name = "uk_promotions_code", columnNames = "code"))
@Getter
@Setter
public class Promotion extends BaseEntity {
    public enum DiscountType { PERCENT, FLAT }

    @Column(nullable = false, length = 30)
    private String code;
    @Column(length = 200)
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private DiscountType discountType;
    @Column(name = "discount_value", precision = 12, scale = 2, nullable = false)
    private BigDecimal value;
    @Column(precision = 12, scale = 2)
    private BigDecimal minOrderValue;
    @Column(precision = 12, scale = 2)
    private BigDecimal maxDiscount;
    private Instant startsAt;
    private Instant endsAt;
    private Integer usageLimit;
    private int usedCount;
    private boolean active = true;

    public boolean isLive(Instant now) {
        return active && (startsAt == null || !now.isBefore(startsAt)) && (endsAt == null || now.isBefore(endsAt))
                && (usageLimit == null || usedCount < usageLimit);
    }

    public interface Repo extends JpaRepository<Promotion, java.util.UUID> {
        Optional<Promotion> findByCodeIgnoreCase(String code);

        List<Promotion> findAllByOrderByCreatedAtDesc();
    }
}
