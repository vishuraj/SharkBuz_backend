package com.sharkbuz.pricing.application;

import com.sharkbuz.pricing.domain.PricingSettings;
import com.sharkbuz.pricing.domain.PricingSettings.QuantityBand;
import com.sharkbuz.pricing.domain.Promotion;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.Money;
import com.sharkbuz.shared.audit.AuditService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PricingSettingsService {
    private final PricingSettings.Repo repo;
    private final Promotion.Repo promotions;
    private final AuditService audit;

    public record SettingsRequest(@NotNull @DecimalMin("0") BigDecimal freeShippingThreshold,
                                  @NotNull @DecimalMin("0") BigDecimal standardShippingFee,
                                  @NotNull @DecimalMin("0") BigDecimal expressShippingFee,
                                  @NotNull @DecimalMin("0") BigDecimal codFee,
                                  @NotNull @DecimalMin("0") BigDecimal personalisationFee,
                                  @Min(0) int freeElements, @Min(1) int standardDeliveryDays,
                                  @Min(1) int expressDeliveryDays, @Valid List<QuantityBand> quantityBands,
                                  Instant effectiveFrom) {
    }

    public record SettingsView(UUID id, int ruleVersion, Instant effectiveFrom, BigDecimal freeShippingThreshold,
                               BigDecimal standardShippingFee, BigDecimal expressShippingFee, BigDecimal codFee,
                               BigDecimal personalisationFee, int freeElements, int standardDeliveryDays,
                               int expressDeliveryDays, List<QuantityBand> quantityBands, String createdBy) {
        public static SettingsView of(PricingSettings s) {
            return new SettingsView(s.getId(), s.getRuleVersion(), s.getEffectiveFrom(), s.getFreeShippingThreshold(),
                    s.getStandardShippingFee(), s.getExpressShippingFee(), s.getCodFee(), s.getPersonalisationFee(),
                    s.getFreeElements(), s.getStandardDeliveryDays(), s.getExpressDeliveryDays(), s.bands(), s.getCreatedBy());
        }
    }

    public record PromotionRequest(@NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{3,30}$") String code,
                                   @Size(max = 200) String description,
                                   @NotNull Promotion.DiscountType discountType,
                                   @NotNull @DecimalMin("0.01") BigDecimal value, BigDecimal minOrderValue,
                                   BigDecimal maxDiscount, Instant startsAt, Instant endsAt, Integer usageLimit,
                                   boolean active) {
    }

    public PricingSettings current() {
        return repo.findTopByEffectiveFromLessThanEqualOrderByEffectiveFromDescRuleVersionDesc(Instant.now())
                .orElseThrow(() -> new IllegalStateException("Pricing rules are not configured"));
    }

    public List<SettingsView> history() {
        return repo.findTop20ByOrderByRuleVersionDesc().stream().map(SettingsView::of).toList();
    }

    /** Inserts a new effective-dated rule version; old versions are kept for traceability. */
    @Transactional
    public SettingsView publish(SettingsRequest r) {
        int next = repo.findTopByOrderByRuleVersionDesc().map(x -> x.getRuleVersion() + 1).orElse(1);
        PricingSettings s = new PricingSettings();
        s.setRuleVersion(next);
        s.setEffectiveFrom(r.effectiveFrom() == null ? Instant.now() : r.effectiveFrom());
        s.setFreeShippingThreshold(Money.round(r.freeShippingThreshold()));
        s.setStandardShippingFee(Money.round(r.standardShippingFee()));
        s.setExpressShippingFee(Money.round(r.expressShippingFee()));
        s.setCodFee(Money.round(r.codFee()));
        s.setPersonalisationFee(Money.round(r.personalisationFee()));
        s.setFreeElements(r.freeElements());
        s.setStandardDeliveryDays(r.standardDeliveryDays());
        s.setExpressDeliveryDays(r.expressDeliveryDays());
        List<QuantityBand> bands = r.quantityBands() == null ? List.of() :
                r.quantityBands().stream().sorted(Comparator.comparingInt(QuantityBand::minQty)).toList();
        s.setQuantityBandsJson(Json.write(bands));
        s.setCreatedBy(CurrentUser.get().map(p -> p.email()).orElse("system"));
        repo.save(s);
        audit.record("PRICING_RULES_PUBLISHED", "PricingSettings", s.getRuleVersion(), null, SettingsView.of(s));
        return SettingsView.of(s);
    }

    public List<Promotion> promotions() {
        return promotions.findAllByOrderByCreatedAtDesc();
    }

    @Transactional
    public Promotion savePromotion(UUID id, PromotionRequest r) {
        Promotion p = id == null ? new Promotion() : promotions.findById(id).orElseThrow(() -> ApiException.notFound("Promotion"));
        String code = r.code().trim().toUpperCase();
        promotions.findByCodeIgnoreCase(code).filter(x -> !x.getId().equals(id)).ifPresent(x -> {
            throw ApiException.conflict("CODE_TAKEN", "Promo code already exists");
        });
        String before = id == null ? null : Json.write(snapshot(p));
        p.setCode(code);
        p.setDescription(r.description());
        p.setDiscountType(r.discountType());
        p.setValue(Money.round(r.value()));
        p.setMinOrderValue(r.minOrderValue());
        p.setMaxDiscount(r.maxDiscount());
        p.setStartsAt(r.startsAt());
        p.setEndsAt(r.endsAt());
        p.setUsageLimit(r.usageLimit());
        p.setActive(r.active());
        promotions.save(p);
        audit.record(id == null ? "PROMOTION_CREATED" : "PROMOTION_UPDATED", "Promotion", p.getId(), before, snapshot(p));
        return p;
    }

    private static Object snapshot(Promotion p) {
        return java.util.Map.of("code", String.valueOf(p.getCode()), "type", String.valueOf(p.getDiscountType()),
                "value", String.valueOf(p.getValue()), "active", p.isActive());
    }
}
