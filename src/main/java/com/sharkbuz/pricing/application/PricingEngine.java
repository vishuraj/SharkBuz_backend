package com.sharkbuz.pricing.application;

import com.sharkbuz.pricing.domain.PricingSettings;
import com.sharkbuz.pricing.domain.Promotion;
import com.sharkbuz.shared.Money;
import com.sharkbuz.shared.errors.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

/**
 * Order-level totals: promotion, GST, shipping and COD fee. Shared by single-item quotes and
 * checkout so the customer always sees the same arithmetic. Prices are exclusive of GST,
 * which is itemised separately (FR-PRICE-05).
 */
@Component
@RequiredArgsConstructor
public class PricingEngine {
    public enum Delivery { STANDARD, EXPRESS }

    public record PricedLine(BigDecimal itemNet, BigDecimal taxRate) {
    }

    public record Totals(BigDecimal subtotal, BigDecimal discount, String promoCode, String promoMessage,
                         BigDecimal tax, BigDecimal shipping, BigDecimal codFee, BigDecimal total,
                         BigDecimal freeShippingRemaining, int ruleVersion, int deliveryDays) {
    }

    private final Promotion.Repo promotions;

    public Totals totals(List<PricedLine> lines, String promoCode, Delivery delivery, boolean cod,
                         PricingSettings s, boolean strictPromo) {
        BigDecimal subtotal = Money.round(lines.stream().map(PricedLine::itemNet).reduce(BigDecimal.ZERO, BigDecimal::add));

        BigDecimal discount = Money.ZERO;
        String applied = null, message = null;
        if (promoCode != null && !promoCode.isBlank()) {
            Promotion p = promotions.findByCodeIgnoreCase(promoCode.trim()).orElse(null);
            if (p == null || !p.isLive(Instant.now())) {
                message = "Promo code is invalid or has expired";
                if (strictPromo) throw ApiException.badRequest("INVALID_PROMO", message);
            } else if (p.getMinOrderValue() != null && subtotal.compareTo(p.getMinOrderValue()) < 0) {
                message = "Add items worth ₹" + p.getMinOrderValue().subtract(subtotal).setScale(0, RoundingMode.UP) + " more to use " + p.getCode();
                if (strictPromo) throw ApiException.badRequest("PROMO_MIN_VALUE", message);
            } else {
                discount = p.getDiscountType() == Promotion.DiscountType.PERCENT
                        ? Money.percent(subtotal, p.getValue()) : Money.round(p.getValue());
                if (p.getMaxDiscount() != null && discount.compareTo(p.getMaxDiscount()) > 0) discount = Money.round(p.getMaxDiscount());
                if (discount.compareTo(subtotal) > 0) discount = subtotal;
                applied = p.getCode();
                message = p.getDescription() != null ? p.getDescription() : "Promo applied";
            }
        }

        // GST on the discounted value of each line, discount apportioned pro-rata.
        BigDecimal tax = Money.ZERO;
        if (subtotal.signum() > 0) {
            BigDecimal factor = BigDecimal.ONE.subtract(discount.divide(subtotal, 8, RoundingMode.HALF_UP));
            for (PricedLine l : lines) tax = tax.add(Money.percent(l.itemNet().multiply(factor), l.taxRate()));
        }
        tax = Money.round(tax);

        BigDecimal afterDiscount = subtotal.subtract(discount);
        BigDecimal shipping = afterDiscount.compareTo(s.getFreeShippingThreshold()) >= 0 ? Money.ZERO : s.getStandardShippingFee();
        if (delivery == Delivery.EXPRESS) shipping = shipping.add(s.getExpressShippingFee());
        BigDecimal remaining = afterDiscount.compareTo(s.getFreeShippingThreshold()) >= 0 ? Money.ZERO
                : s.getFreeShippingThreshold().subtract(afterDiscount);
        BigDecimal codFee = cod ? s.getCodFee() : Money.ZERO;
        BigDecimal total = Money.round(afterDiscount.add(tax).add(shipping).add(codFee));
        int days = delivery == Delivery.EXPRESS ? s.getExpressDeliveryDays() : s.getStandardDeliveryDays();
        return new Totals(subtotal, discount, applied, message, tax, Money.round(shipping), Money.round(codFee), total,
                Money.round(remaining), s.getRuleVersion(), days);
    }
}
