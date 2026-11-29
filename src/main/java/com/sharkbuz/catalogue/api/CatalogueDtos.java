package com.sharkbuz.catalogue.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sharkbuz.catalogue.domain.*;
import com.sharkbuz.shared.Json;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CatalogueDtos {
    private CatalogueDtos() {
    }

    public record CategoryView(UUID id, UUID parentId, String name, String slug, String description, String icon,
                               int displayOrder, boolean active, long productCount) {
        public static CategoryView of(Category c, long count) {
            return new CategoryView(c.getId(), c.getParentId(), c.getName(), c.getSlug(), c.getDescription(), c.getIcon(),
                    c.getDisplayOrder(), c.isActive(), count);
        }
    }

    public record ProductSummary(UUID id, String name, String slug, String categoryName, String categorySlug,
                                 String shortDescription, String productType, String status, BigDecimal basePrice,
                                 BigDecimal mrp, boolean featured, boolean customisable, String badge, String mockupType,
                                 String defaultColor, List<String> colors, int leadTimeDays) {
        public static ProductSummary of(Product p) {
            List<String> colors = p.getOptions().stream().filter(o -> "color".equals(o.getCode())).findFirst()
                    .map(o -> o.values().stream().map(ProductOption.Value::hex).toList()).orElse(List.of());
            return new ProductSummary(p.getId(), p.getName(), p.getSlug(), p.getCategory().getName(),
                    p.getCategory().getSlug(), p.getShortDescription(), p.getProductType(), p.getStatus().name(),
                    p.getBasePrice(), p.getMrp(), p.isFeatured(), p.isCustomisable(), p.getBadge(), p.getMockupType(),
                    p.getDefaultColor(), colors, p.getLeadTimeDays());
        }
    }

    public record OptionView(String code, String name, String displayType, boolean variantDefining,
                             List<ProductOption.Value> values) {
        public static OptionView of(ProductOption o) {
            return new OptionView(o.getCode(), o.getName(), o.getDisplayType(), o.isVariantDefining(), o.values());
        }
    }

    public record VariantView(UUID id, String sku, Map<String, String> options, BigDecimal priceDelta, int stock,
                              boolean active) {
        public static VariantView of(ProductVariant v) {
            return new VariantView(v.getId(), v.getSku(), v.optionValues(), v.getPriceDelta(), v.getStock(), v.isActive());
        }
    }

    public record PrintAreaView(UUID id, String code, String name, String view, int widthMm, int heightMm,
                                double boxX, double boxY, double boxW, double boxH, int safeInsetMm, int minDpi) {
        public static PrintAreaView of(PrintArea a) {
            return new PrintAreaView(a.getId(), a.getCode(), a.getName(), a.getView(), a.getWidthMm(), a.getHeightMm(),
                    a.getBoxX(), a.getBoxY(), a.getBoxW(), a.getBoxH(), a.getSafeInsetMm(), a.getMinDpi());
        }
    }

    /** Customer-safe view: no costs or partner details. */
    public record MethodView(String code, String label, String description, String bestFor) {
    }

    public record ProductDetail(UUID id, String name, String slug, UUID categoryId, String categoryName,
                                String categorySlug, String shortDescription, String description, String productType,
                                String status, BigDecimal basePrice, BigDecimal mrp, BigDecimal taxRate, String hsnCode,
                                boolean featured, boolean customisable, String badge, String mockupType,
                                String defaultColor, int leadTimeDays, int minQty, int maxQty, List<String> highlights,
                                List<OptionView> options, List<VariantView> variants, List<PrintAreaView> printAreas,
                                List<MethodView> printMethods) {
        public static ProductDetail of(Product p) {
            List<String> highlights = Json.read(p.getHighlightsJson(), new TypeReference<List<String>>() {
            });
            return new ProductDetail(p.getId(), p.getName(), p.getSlug(), p.getCategory().getId(), p.getCategory().getName(),
                    p.getCategory().getSlug(), p.getShortDescription(), p.getDescription(), p.getProductType(),
                    p.getStatus().name(), p.getBasePrice(), p.getMrp(), p.getTaxRate(), p.getHsnCode(), p.isFeatured(),
                    p.isCustomisable(), p.getBadge(), p.getMockupType(), p.getDefaultColor(), p.getLeadTimeDays(),
                    p.getMinQty(), p.getMaxQty(), highlights == null ? List.of() : highlights,
                    p.getOptions().stream().map(OptionView::of).toList(),
                    p.getVariants().stream().filter(ProductVariant::isActive).map(VariantView::of).toList(),
                    p.getPrintAreas().stream().map(PrintAreaView::of).toList(),
                    p.getPrintMethods().stream().filter(m -> m.isActive() && m.getPrintMethod().isActive())
                            .map(m -> new MethodView(m.getPrintMethod().getCode(), m.getPrintMethod().getCustomerLabel(),
                                    m.getPrintMethod().getDescription(), m.getPrintMethod().getBestFor())).toList());
        }
    }

    // ---------- admin ----------

    public record CategoryUpsert(UUID parentId, @NotBlank @Size(max = 120) String name, @Size(max = 140) String slug,
                                 @Size(max = 500) String description, String icon, int displayOrder, boolean active) {
    }

    public record OptionUpsert(@NotBlank String code, @NotBlank String name, String displayType, boolean variantDefining,
                               @NotEmpty List<ProductOption.Value> values) {
    }

    public record PrintAreaUpsert(@NotBlank String code, @NotBlank String name, String view, @Positive int widthMm,
                                  @Positive int heightMm, double boxX, double boxY, double boxW, double boxH,
                                  int safeInsetMm, int minDpi) {
    }

    public record ProductMethodUpsert(@NotBlank String methodCode, int priority, @NotNull BigDecimal pricePerArea,
                                      BigDecimal photoSurcharge, BigDecimal setupFee, int minQty, int maxQty,
                                      Integer maxColors, boolean supportsPhoto, boolean supportsDarkGarments,
                                      int leadTimeDays, int qualityScore, UUID partnerId, boolean active) {
    }

    public record ProductUpsert(@NotNull UUID categoryId, @NotBlank @Size(max = 160) String name,
                                @Size(max = 180) String slug, @Size(max = 300) String shortDescription,
                                String description, @NotBlank String productType, @NotNull Product.Status status,
                                @NotNull @DecimalMin("0.00") BigDecimal basePrice, BigDecimal mrp,
                                @NotNull @DecimalMin("0.00") @DecimalMax("28.00") BigDecimal taxRate, String hsnCode,
                                boolean featured, boolean customisable, String badge, @NotBlank String mockupType,
                                String defaultColor, @Min(1) int leadTimeDays, @Min(1) int minQty, @Min(1) int maxQty,
                                List<String> highlights, @Valid List<OptionUpsert> options,
                                @Valid List<PrintAreaUpsert> printAreas, @Valid List<ProductMethodUpsert> printMethods) {
    }

    public record AdminProductView(ProductDetail product, List<ProductMethodUpsert> methodConfig) {
    }

    public record PrintMethodUpsert(@NotBlank String code, @NotBlank String name, @NotBlank String customerLabel,
                                    String description, String bestFor, boolean active) {
    }

    public record VariantStockUpdate(@NotNull UUID variantId, @Min(0) int stock, boolean active) {
    }
}
