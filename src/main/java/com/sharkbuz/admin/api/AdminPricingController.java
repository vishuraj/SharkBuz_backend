package com.sharkbuz.admin.api;

import com.sharkbuz.pricing.application.PricingSettingsService;
import com.sharkbuz.pricing.application.PricingSettingsService.PromotionRequest;
import com.sharkbuz.pricing.application.PricingSettingsService.SettingsRequest;
import com.sharkbuz.pricing.application.PricingSettingsService.SettingsView;
import com.sharkbuz.pricing.domain.Promotion;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','CATALOGUE_MANAGER','FINANCE_OPERATOR')")
public class AdminPricingController {
    private final PricingSettingsService pricing;

    @GetMapping("/pricing-rules")
    public Map<String, Object> rules() {
        return Map.of("current", SettingsView.of(pricing.current()), "history", pricing.history());
    }

    @PostMapping("/pricing-rules")
    @PreAuthorize("hasAnyRole('ADMIN','CATALOGUE_MANAGER')")
    public SettingsView publish(@Valid @RequestBody SettingsRequest r) {
        return pricing.publish(r);
    }

    @GetMapping("/promotions")
    public List<Promotion> promotions() {
        return pricing.promotions();
    }

    @PostMapping("/promotions")
    @PreAuthorize("hasAnyRole('ADMIN','CATALOGUE_MANAGER')")
    public Promotion create(@Valid @RequestBody PromotionRequest r) {
        return pricing.savePromotion(null, r);
    }

    @PutMapping("/promotions/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','CATALOGUE_MANAGER')")
    public Promotion update(@PathVariable UUID id, @Valid @RequestBody PromotionRequest r) {
        return pricing.savePromotion(id, r);
    }
}
