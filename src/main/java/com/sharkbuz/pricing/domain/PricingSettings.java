package com.sharkbuz.pricing.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sharkbuz.shared.Json;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Effective-dated, versioned global pricing rules (FR-PRICE-04). Updates never mutate a row:
 * a new row with ruleVersion+1 is inserted, so every quote/order can be traced to its rules.
 */
@Entity
@Table(name = "pricing_settings")
@Getter
@Setter
public class PricingSettings {
    public record QuantityBand(int minQty, BigDecimal discountPercent) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, unique = true)
    private int ruleVersion;
    @Column(nullable = false)
    private Instant effectiveFrom;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal freeShippingThreshold;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal standardShippingFee;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal expressShippingFee;
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal codFee;
    /** Per extra design element beyond {@code freeElements}, per unit. */
    @Column(precision = 12, scale = 2, nullable = false)
    private BigDecimal personalisationFee;
    private int freeElements = 3;
    @Column(columnDefinition = "TEXT", nullable = false)
    private String quantityBandsJson;
    private int standardDeliveryDays = 5;
    private int expressDeliveryDays = 2;
    private String createdBy;

    public List<QuantityBand> bands() {
        List<QuantityBand> b = Json.read(quantityBandsJson, new TypeReference<List<QuantityBand>>() {
        });
        return b == null ? List.of() : b;
    }

    public interface Repo extends JpaRepository<PricingSettings, UUID> {
        Optional<PricingSettings> findTopByEffectiveFromLessThanEqualOrderByEffectiveFromDescRuleVersionDesc(Instant now);

        Optional<PricingSettings> findTopByOrderByRuleVersionDesc();

        List<PricingSettings> findTop20ByOrderByRuleVersionDesc();
    }
}
