package com.sharkbuz.pricing.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sharkbuz.catalogue.application.CatalogueService;
import com.sharkbuz.catalogue.application.CatalogueService.ResolvedConfiguration;
import com.sharkbuz.catalogue.domain.Product;
import com.sharkbuz.catalogue.domain.ProductPrintMethod;
import com.sharkbuz.design.application.DesignService;
import com.sharkbuz.design.application.DesignValidationService;
import com.sharkbuz.design.application.DesignValidationService.ArtworkSummary;
import com.sharkbuz.design.application.DesignValidationService.ValidationResult;
import com.sharkbuz.design.domain.Design;
import com.sharkbuz.design.domain.DesignVersion;
import com.sharkbuz.pricing.application.PricingEngine.Delivery;
import com.sharkbuz.pricing.application.PricingEngine.PricedLine;
import com.sharkbuz.pricing.application.PricingEngine.Totals;
import com.sharkbuz.pricing.application.PrintMethodRecommender.Excluded;
import com.sharkbuz.pricing.application.PrintMethodRecommender.Option;
import com.sharkbuz.pricing.application.PrintMethodRecommender.Recommendation;
import com.sharkbuz.pricing.domain.PricingSettings;
import com.sharkbuz.pricing.domain.Quote;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.Money;
import com.sharkbuz.shared.errors.ApiException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Dynamic pricing (SRS 8.4). Never trusts client totals: every number is computed here. */
@Service
@RequiredArgsConstructor
public class QuoteService {
    private final CatalogueService catalogue;
    private final DesignService designs;
    private final DesignValidationService validator;
    private final PrintMethodRecommender recommender;
    private final PricingEngine engine;
    private final PricingSettingsService settings;
    private final Quote.Repo quotes;

    @Value("${sharkbuz.quote.ttl-minutes}")
    private long ttlMinutes;

    public record QuoteRequest(@NotNull UUID productId, Map<String, String> selections,
                               @Min(1) @Max(10000) int quantity, UUID designVersionId, String canvasJson,
                               String methodCode, String promoCode, Delivery delivery) {
    }

    public record Line(String code, String label, BigDecimal amount) {
    }

    public record QuoteView(UUID id, UUID productId, String productName, UUID variantId, String sku,
                            Map<String, String> selections, Map<String, String> selectionLabels, int quantity,
                            String currency, BigDecimal unitPrice, List<Line> lines, BigDecimal subtotal,
                            BigDecimal discount, BigDecimal tax, BigDecimal taxRate, BigDecimal shipping,
                            BigDecimal total, BigDecimal freeShippingRemaining, String promoCode, String promoMessage,
                            boolean printable, String blockingReason, String printMethodCode, String printMethodLabel,
                            String recommendationReason, boolean methodOverridden, List<Option> methodOptions,
                            List<Excluded> excludedMethods, ArtworkSummary artwork, boolean estimate,
                            int ruleVersion, int deliveryDays, Instant expiresAt, String taxNote) {
    }

    @Transactional
    public QuoteView quote(QuoteRequest r, UUID userId) {
        Product p = catalogue.get(r.productId());
        if (!p.isOrderable()) throw ApiException.badRequest("NOT_AVAILABLE", p.getName() + " is not available to order yet");
        int qty = r.quantity();
        if (qty < p.getMinQty()) throw ApiException.badRequest("MIN_QTY", "Minimum order quantity is " + p.getMinQty());
        if (qty > p.getMaxQty()) throw ApiException.badRequest("MAX_QTY",
                "For more than " + p.getMaxQty() + " pieces please raise a bulk enquiry");
        ResolvedConfiguration cfg = catalogue.resolve(p, r.selections());
        if (cfg.variant().getStock() < qty) throw ApiException.badRequest("OUT_OF_STOCK",
                "Only " + cfg.variant().getStock() + " pieces available in this option");

        // Artwork facts: saved version > unsaved canvas > default single-area estimate.
        ArtworkSummary art;
        boolean estimate = false;
        String blocking = null;
        if (r.designVersionId() != null) {
            DesignVersion v = designs.version(r.designVersionId());
            Design d = designs.design(v.getDesignId());
            if (userId == null || !d.getUserId().equals(userId)) throw ApiException.forbidden("Design does not belong to you");
            if (!d.getProductId().equals(p.getId())) throw ApiException.badRequest("DESIGN_MISMATCH", "Design is for a different product");
            ValidationResult vr = designs.validationOf(v);
            art = vr.summary();
            if (!vr.printable()) blocking = vr.errors().get(0).message();
        } else if (r.canvasJson() != null && !r.canvasJson().isBlank()) {
            ValidationResult vr = validator.validate(p, r.canvasJson());
            art = vr.summary();
            if (art.areasUsed().isEmpty()) {
                art = defaultArt(p);
                estimate = true;
            }
        } else {
            art = defaultArt(p);
            estimate = true;
        }

        Recommendation rec = recommender.recommend(p, cfg.colorHex(), art, qty, r.methodCode());
        PricingSettings s = settings.current();
        List<Line> lines = new ArrayList<>();
        BigDecimal q = BigDecimal.valueOf(qty);

        BigDecimal productAmount = Money.round(cfg.unitBasePrice().multiply(q));
        lines.add(new Line("PRODUCT", p.getName() + " (" + String.join(" / ", cfg.labels().values()) + ") × " + qty, productAmount));

        BigDecimal itemNet = productAmount;
        String methodCode = null, methodLabel = null;
        if (rec.printable()) {
            ProductPrintMethod m = rec.selected();
            methodCode = m.getPrintMethod().getCode();
            methodLabel = m.getPrintMethod().getCustomerLabel();
            int areas = Math.max(1, art.areasUsed().size());
            BigDecimal perUnit = m.getPricePerArea().add(art.hasPhoto() ? m.getPhotoSurcharge() : BigDecimal.ZERO)
                    .multiply(BigDecimal.valueOf(areas));
            BigDecimal printAmount = Money.round(perUnit.multiply(q));
            lines.add(new Line("PRINT", "Printing: " + methodLabel + " · " + areas + (areas > 1 ? " sides" : " side") + " × " + qty, printAmount));
            itemNet = itemNet.add(printAmount);
            if (m.getSetupFee().signum() > 0) {
                lines.add(new Line("SETUP", "One-time setup", Money.round(m.getSetupFee())));
                itemNet = itemNet.add(m.getSetupFee());
            }
        } else {
            blocking = blocking == null ? rec.reason() : blocking;
        }

        int elements = art.imageElements() + art.textElements();
        int extra = Math.max(0, elements - s.getFreeElements());
        if (extra > 0 && s.getPersonalisationFee().signum() > 0) {
            BigDecimal pers = Money.round(s.getPersonalisationFee().multiply(BigDecimal.valueOf(extra)).multiply(q));
            lines.add(new Line("PERSONALISATION", "Extra design elements (" + extra + ") × " + qty, pers));
            itemNet = itemNet.add(pers);
        }

        BigDecimal bandPct = s.bands().stream().filter(b -> qty >= b.minQty())
                .map(PricingSettings.QuantityBand::discountPercent).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        if (bandPct.signum() > 0) {
            BigDecimal qd = Money.percent(itemNet, bandPct);
            lines.add(new Line("QTY_DISCOUNT", "Bulk saving (" + bandPct.stripTrailingZeros().toPlainString() + "% off for " + qty + "+)", qd.negate()));
            itemNet = itemNet.subtract(qd);
        }
        itemNet = Money.round(itemNet);

        Totals t = engine.totals(List.of(new PricedLine(itemNet, p.getTaxRate())), r.promoCode(),
                r.delivery() == null ? Delivery.STANDARD : r.delivery(), false, s, false);
        if (t.discount().signum() > 0) lines.add(new Line("PROMO", "Promo " + t.promoCode(), t.discount().negate()));
        lines.add(new Line("TAX", "GST (" + p.getTaxRate().stripTrailingZeros().toPlainString() + "%)", t.tax()));
        lines.add(new Line("SHIPPING", t.shipping().signum() == 0 ? "Shipping (free)" : "Shipping", t.shipping()));

        Quote quote = new Quote();
        quote.setUserId(userId);
        quote.setProductId(p.getId());
        quote.setVariantId(cfg.variant().getId());
        quote.setSku(cfg.variant().getSku());
        quote.setQuantity(qty);
        quote.setSelectionsJson(Json.write(cfg.selections()));
        quote.setDesignVersionId(r.designVersionId());
        quote.setPrintMethodCode(methodCode);
        quote.setRecommendationReason(rec.reason());
        quote.setMethodOverridden(rec.overridden());
        quote.setPrintable(blocking == null);
        quote.setBlockingReason(blocking);
        quote.setUnitPrice(Money.round(itemNet.divide(q, 2, java.math.RoundingMode.HALF_UP)));
        quote.setItemNet(itemNet);
        quote.setSubtotal(t.subtotal());
        quote.setDiscount(t.discount());
        quote.setTax(t.tax());
        quote.setTaxRate(p.getTaxRate());
        quote.setShipping(t.shipping());
        quote.setTotal(t.total());
        quote.setRuleVersion(s.getRuleVersion());
        quote.setLinesJson(Json.write(lines));
        quote.setArtworkSummaryJson(Json.write(art));
        quote.setExpiresAt(Instant.now().plus(ttlMinutes, ChronoUnit.MINUTES));
        quotes.save(quote);

        return new QuoteView(quote.getId(), p.getId(), p.getName(), cfg.variant().getId(), cfg.variant().getSku(),
                cfg.selections(), cfg.labels(), qty, quote.getCurrency(), quote.getUnitPrice(), lines, t.subtotal(),
                t.discount(), t.tax(), p.getTaxRate(), t.shipping(), t.total(), t.freeShippingRemaining(), t.promoCode(),
                t.promoMessage(), blocking == null, blocking, methodCode, methodLabel, rec.reason(), rec.overridden(),
                rec.compatible(), rec.excluded(), art, estimate, s.getRuleVersion(), t.deliveryDays(),
                quote.getExpiresAt(), "Prices exclude GST, which is shown separately.");
    }

    public Quote get(UUID id) {
        return quotes.findById(id).orElseThrow(() -> ApiException.notFound("Quote"));
    }

    public Map<String, String> selections(Quote q) {
        return Json.read(q.getSelectionsJson(), new TypeReference<Map<String, String>>() {
        });
    }

    public List<Line> lines(Quote q) {
        return Json.read(q.getLinesJson(), new TypeReference<List<Line>>() {
        });
    }

    private static ArtworkSummary defaultArt(Product p) {
        String first = p.getPrintAreas().isEmpty() ? "FRONT" : p.getPrintAreas().get(0).getCode();
        return new ArtworkSummary(List.of(first), 0, 1, false, 1, 0);
    }
}
