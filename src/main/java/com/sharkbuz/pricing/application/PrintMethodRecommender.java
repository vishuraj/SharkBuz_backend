package com.sharkbuz.pricing.application;

import com.sharkbuz.catalogue.domain.Product;
import com.sharkbuz.catalogue.domain.ProductPrintMethod;
import com.sharkbuz.design.application.DesignValidationService.ArtworkSummary;
import com.sharkbuz.shared.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Deterministic print-method rules engine (SRS 8.5). Precedence:
 * (1) partner/product compatibility, (2) substrate & colour suitability, (3) artwork constraints,
 * (4) quantity thresholds, (5) lead time, (6) landed cost and configured quality preference.
 * No universal DTF/DTG rule is hard-coded - all constraints come from product/partner configuration.
 */
@Component
public class PrintMethodRecommender {

    public record Option(String code, String label, String description, BigDecimal printPerUnit, int leadTimeDays,
                         int qualityScore, boolean recommended) {
    }

    public record Excluded(String code, String label, String reason) {
    }

    public record Recommendation(ProductPrintMethod selected, String reason, boolean overridden,
                                 List<Option> compatible, List<Excluded> excluded) {
        public boolean printable() {
            return selected != null;
        }
    }

    public Recommendation recommend(Product product, String garmentHex, ArtworkSummary art, int quantity,
                                    String preferredCode) {
        int areas = Math.max(1, art.areasUsed().size());
        boolean dark = isDark(garmentHex);
        List<ProductPrintMethod> compatible = new ArrayList<>();
        List<Excluded> excluded = new ArrayList<>();

        for (ProductPrintMethod m : product.getPrintMethods()) {
            String label = m.getPrintMethod().getCustomerLabel();
            if (!m.isActive() || !m.getPrintMethod().isActive()) continue;
            if (dark && !m.isSupportsDarkGarments()) {
                excluded.add(new Excluded(m.getPrintMethod().getCode(), label, "Not suitable for dark colours"));
            } else if (art.hasPhoto() && !m.isSupportsPhoto()) {
                excluded.add(new Excluded(m.getPrintMethod().getCode(), label, "Not suitable for photos or gradients"));
            } else if (m.getMaxColors() != null && art.estimatedColors() > m.getMaxColors()) {
                excluded.add(new Excluded(m.getPrintMethod().getCode(), label, "Supports up to " + m.getMaxColors() + " colours"));
            } else if (quantity < m.getMinQty()) {
                excluded.add(new Excluded(m.getPrintMethod().getCode(), label, "Available from " + m.getMinQty() + " pieces"));
            } else if (quantity > m.getMaxQty()) {
                excluded.add(new Excluded(m.getPrintMethod().getCode(), label, "Available up to " + m.getMaxQty() + " pieces"));
            } else {
                compatible.add(m);
            }
        }

        Comparator<ProductPrintMethod> order = Comparator
                .comparing((ProductPrintMethod m) -> unitCost(m, areas, art.hasPhoto(), quantity))
                .thenComparing(m -> -m.getQualityScore())
                .thenComparingInt(ProductPrintMethod::getLeadTimeDays)
                .thenComparingInt(ProductPrintMethod::getPriority);
        compatible.sort(order);

        if (compatible.isEmpty()) {
            return new Recommendation(null, "No print method can produce this design on the selected product. " +
                    "Our team can help - please contact support.", false, List.of(), excluded);
        }

        ProductPrintMethod best = compatible.get(0);
        ProductPrintMethod chosen = best;
        boolean overridden = false;
        if (preferredCode != null && !preferredCode.isBlank()) {
            Optional<ProductPrintMethod> pref = compatible.stream()
                    .filter(m -> m.getPrintMethod().getCode().equalsIgnoreCase(preferredCode)).findFirst();
            if (pref.isPresent()) {
                chosen = pref.get();
                overridden = chosen != best;
            }
        }

        String reason = overridden ? "You chose " + chosen.getPrintMethod().getCustomerLabel() + "."
                : reasonFor(best, art, quantity, dark, compatible.size());

        ProductPrintMethod finalChosen = chosen;
        List<Option> options = compatible.stream().map(m -> new Option(m.getPrintMethod().getCode(),
                m.getPrintMethod().getCustomerLabel(), m.getPrintMethod().getDescription(),
                unitCost(m, areas, art.hasPhoto(), quantity), m.getLeadTimeDays(), m.getQualityScore(),
                m == finalChosen)).toList();
        return new Recommendation(chosen, reason, overridden, options, excluded);
    }

    /** Landed print cost per unit: per-area charges + photo surcharge + amortised setup fee. */
    public static BigDecimal unitCost(ProductPrintMethod m, int areas, boolean photo, int qty) {
        BigDecimal perArea = m.getPricePerArea().add(photo ? m.getPhotoSurcharge() : BigDecimal.ZERO);
        BigDecimal setup = m.getSetupFee().divide(BigDecimal.valueOf(Math.max(qty, 1)), 2, RoundingMode.HALF_UP);
        return Money.round(perArea.multiply(BigDecimal.valueOf(areas)).add(setup));
    }

    private static String reasonFor(ProductPrintMethod m, ArtworkSummary art, int qty, boolean dark, int alternatives) {
        List<String> why = new ArrayList<>();
        if (m.getSetupFee().signum() > 0 && qty >= m.getMinQty()) why.add("best value for " + qty + " pieces");
        if (art.hasPhoto()) why.add("reproduces photos and gradients well");
        else if (art.estimatedColors() <= 2) why.add("crisp, solid colours for text and simple artwork");
        if (dark) why.add("vibrant on dark fabric");
        if (why.isEmpty()) why.add("the best balance of quality, price and delivery time");
        String s = "We recommend " + m.getPrintMethod().getCustomerLabel() + " — " + String.join(", ", why) + ".";
        return alternatives > 1 ? s : s + " It is the only finish available for this design.";
    }

    /** Relative luminance threshold for "dark" garments. */
    public static boolean isDark(String hex) {
        if (hex == null || !hex.matches("#?[0-9a-fA-F]{6}")) return false;
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        int r = Integer.parseInt(h.substring(0, 2), 16), g = Integer.parseInt(h.substring(2, 4), 16),
                b = Integer.parseInt(h.substring(4, 6), 16);
        double lum = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0;
        return lum < 0.45;
    }

    public static String label(ProductPrintMethod m) {
        return m == null ? null : m.getPrintMethod().getCustomerLabel();
    }
}
