package com.sharkbuz.catalogue.application;

import com.sharkbuz.catalogue.api.CatalogueDtos.*;
import com.sharkbuz.catalogue.domain.*;
import com.sharkbuz.catalogue.domain.CatalogueRepositories.*;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.Money;
import com.sharkbuz.shared.PageResponse;
import com.sharkbuz.shared.audit.AuditService;
import com.sharkbuz.shared.errors.ApiException;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CatalogueService {
    public static final Set<Product.Status> PUBLIC_STATUSES = EnumSet.of(Product.Status.ACTIVE, Product.Status.COMING_SOON);

    private final CategoryRepository categories;
    private final ProductRepository products;
    private final PrintMethodRepository printMethods;
    private final ProductVariantRepository variants;
    private final AuditService audit;

    // ------------------------------------------------------------------ storefront

    @Transactional(readOnly = true)
    public List<CategoryView> activeCategories() {
        return categories.findByActiveTrueOrderByDisplayOrderAsc().stream()
                .map(c -> CategoryView.of(c, products.countByCategoryIdAndStatusIn(c.getId(), PUBLIC_STATUSES)))
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductSummary> search(String category, String q, String type, Boolean featured,
                                               Boolean customisable, BigDecimal minPrice, BigDecimal maxPrice,
                                               String sort, int page, int size, boolean includeAll, String status) {
        Specification<Product> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (!includeAll) ps.add(root.get("status").in(PUBLIC_STATUSES));
            if (status != null && !status.isBlank()) ps.add(cb.equal(root.get("status"), Product.Status.valueOf(status)));
            if (category != null && !category.isBlank()) ps.add(cb.equal(root.get("category").get("slug"), category));
            if (type != null && !type.isBlank()) ps.add(cb.equal(root.get("productType"), type));
            if (Boolean.TRUE.equals(featured)) ps.add(cb.isTrue(root.get("featured")));
            if (Boolean.TRUE.equals(customisable)) ps.add(cb.isTrue(root.get("customisable")));
            if (minPrice != null) ps.add(cb.greaterThanOrEqualTo(root.get("basePrice"), minPrice));
            if (maxPrice != null) ps.add(cb.lessThanOrEqualTo(root.get("basePrice"), maxPrice));
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase() + "%";
                ps.add(cb.or(cb.like(cb.lower(root.get("name")), like),
                        cb.like(cb.lower(root.get("shortDescription")), like),
                        cb.like(cb.lower(root.get("productType")), like),
                        cb.like(cb.lower(root.get("category").get("name")), like)));
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };
        Sort s = switch (sort == null ? "" : sort) {
            case "price_asc" -> Sort.by("basePrice").ascending();
            case "price_desc" -> Sort.by("basePrice").descending();
            case "newest" -> Sort.by("createdAt").descending();
            case "name" -> Sort.by("name").ascending();
            default -> Sort.by(Sort.Order.desc("featured"), Sort.Order.asc("status"), Sort.Order.asc("name"));
        };
        var result = products.findAll(spec, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 60), s));
        return PageResponse.of(result, ProductSummary::of);
    }

    @Transactional(readOnly = true)
    public List<ProductSummary> featured() {
        return products.findByFeaturedTrueAndStatusIn(PUBLIC_STATUSES).stream()
                .sorted(Comparator.comparing((Product p) -> p.getStatus() != Product.Status.ACTIVE).thenComparing(Product::getName))
                .map(ProductSummary::of).toList();
    }

    @Transactional(readOnly = true)
    public ProductDetail productDetail(String idOrSlug, boolean includeHidden) {
        Product p = find(idOrSlug);
        if (!includeHidden && !PUBLIC_STATUSES.contains(p.getStatus())) throw ApiException.notFound("Product");
        return ProductDetail.of(p);
    }

    @Transactional(readOnly = true)
    public List<MethodView> printMethods() {
        return printMethods.findAllByOrderByCodeAsc().stream().filter(PrintMethod::isActive)
                .map(m -> new MethodView(m.getCode(), m.getCustomerLabel(), m.getDescription(), m.getBestFor())).toList();
    }

    public Product find(String idOrSlug) {
        Optional<Product> p;
        try {
            p = products.findById(UUID.fromString(idOrSlug));
        } catch (IllegalArgumentException e) {
            p = products.findBySlug(idOrSlug);
        }
        return p.orElseThrow(() -> ApiException.notFound("Product"));
    }

    public Product get(UUID id) {
        return products.findById(id).orElseThrow(() -> ApiException.notFound("Product"));
    }

    // ------------------------------------------------------------------ configuration helpers

    /** Validates selections against product options and resolves the SKU. */
    public ResolvedConfiguration resolve(Product p, Map<String, String> selections) {
        Map<String, String> sel = new HashMap<>(selections == null ? Map.of() : selections);
        Map<String, String> chosen = new LinkedHashMap<>();
        Map<String, String> labels = new LinkedHashMap<>();
        BigDecimal optionDelta = BigDecimal.ZERO;
        for (ProductOption o : p.getOptions()) {
            List<ProductOption.Value> values = o.values();
            String requested = sel.get(o.getCode());
            ProductOption.Value v = values.stream().filter(x -> x.value().equals(requested)).findFirst()
                    .orElse(requested == null && !values.isEmpty() ? values.get(0) : null);
            if (v == null) throw ApiException.badRequest("INVALID_OPTION",
                    "'" + requested + "' is not a valid " + o.getName().toLowerCase() + " for " + p.getName());
            chosen.put(o.getCode(), v.value());
            labels.put(o.getName(), v.label());
            if (v.priceDelta() != null) optionDelta = optionDelta.add(v.priceDelta());
        }
        Set<String> defining = p.getOptions().stream().filter(ProductOption::isVariantDefining)
                .map(ProductOption::getCode).collect(Collectors.toSet());
        Map<String, String> key = chosen.entrySet().stream().filter(e -> defining.contains(e.getKey()))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, TreeMap::new));
        ProductVariant variant = p.getVariants().stream().filter(ProductVariant::isActive)
                .filter(v -> v.optionValues().equals(key)).findFirst()
                .orElseThrow(() -> ApiException.badRequest("VARIANT_UNAVAILABLE", "This combination is currently unavailable"));
        BigDecimal unit = Money.round(p.getBasePrice().add(optionDelta).add(Money.nz(variant.getPriceDelta())));
        String colorHex = p.getOptions().stream().filter(o -> "color".equals(o.getCode())).findFirst()
                .flatMap(o -> o.values().stream().filter(v -> v.value().equals(chosen.get("color"))).findFirst())
                .map(ProductOption.Value::hex).orElse(p.getDefaultColor());
        return new ResolvedConfiguration(variant, chosen, labels, unit, colorHex);
    }

    public record ResolvedConfiguration(ProductVariant variant, Map<String, String> selections,
                                        Map<String, String> labels, BigDecimal unitBasePrice, String colorHex) {
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public List<CategoryView> allCategories() {
        return categories.findAllByOrderByDisplayOrderAsc().stream()
                .map(c -> CategoryView.of(c, products.countByCategoryIdAndStatusIn(c.getId(), EnumSet.allOf(Product.Status.class))))
                .toList();
    }

    @Transactional
    public CategoryView saveCategory(UUID id, CategoryUpsert r) {
        Category c = id == null ? new Category() : categories.findById(id).orElseThrow(() -> ApiException.notFound("Category"));
        String before = id == null ? null : Json.write(CategoryView.of(c, 0));
        String slug = slugify(r.slug() == null || r.slug().isBlank() ? r.name() : r.slug());
        if (!slug.equals(c.getSlug()) && categories.existsBySlug(slug)) throw ApiException.conflict("SLUG_TAKEN", "Slug already in use");
        c.setParentId(r.parentId());
        c.setName(r.name().trim());
        c.setSlug(slug);
        c.setDescription(r.description());
        c.setIcon(r.icon());
        c.setDisplayOrder(r.displayOrder());
        c.setActive(r.active());
        categories.save(c);
        audit.record(id == null ? "CATEGORY_CREATED" : "CATEGORY_UPDATED", "Category", c.getId(), before, CategoryView.of(c, 0));
        return CategoryView.of(c, 0);
    }

    @Transactional(readOnly = true)
    public AdminProductView adminProduct(UUID id) {
        Product p = get(id);
        return new AdminProductView(ProductDetail.of(p), p.getPrintMethods().stream().map(m -> new ProductMethodUpsert(
                m.getPrintMethod().getCode(), m.getPriority(), m.getPricePerArea(), m.getPhotoSurcharge(), m.getSetupFee(),
                m.getMinQty(), m.getMaxQty(), m.getMaxColors(), m.isSupportsPhoto(), m.isSupportsDarkGarments(),
                m.getLeadTimeDays(), m.getQualityScore(), m.getPartnerId(), m.isActive())).toList());
    }

    @Transactional
    public ProductDetail saveProduct(UUID id, ProductUpsert r) {
        Product p = id == null ? new Product() : get(id);
        String before = id == null ? null : Json.write(adminProduct(id));
        String slug = slugify(r.slug() == null || r.slug().isBlank() ? r.name() : r.slug());
        if (!slug.equals(p.getSlug()) && products.existsBySlug(slug)) throw ApiException.conflict("SLUG_TAKEN", "Slug already in use");
        p.setCategory(categories.findById(r.categoryId()).orElseThrow(() -> ApiException.notFound("Category")));
        p.setName(r.name().trim());
        p.setSlug(slug);
        p.setShortDescription(r.shortDescription());
        p.setDescription(r.description());
        p.setProductType(r.productType().trim().toUpperCase());
        p.setStatus(r.status());
        p.setBasePrice(Money.round(r.basePrice()));
        p.setMrp(r.mrp() == null ? null : Money.round(r.mrp()));
        p.setTaxRate(r.taxRate());
        p.setHsnCode(r.hsnCode());
        p.setFeatured(r.featured());
        p.setCustomisable(r.customisable());
        p.setBadge(r.badge());
        p.setMockupType(r.mockupType());
        p.setDefaultColor(r.defaultColor() == null ? "#FFFFFF" : r.defaultColor());
        p.setLeadTimeDays(r.leadTimeDays());
        p.setMinQty(r.minQty());
        p.setMaxQty(Math.max(r.maxQty(), r.minQty()));
        p.setHighlightsJson(Json.write(r.highlights() == null ? List.of() : r.highlights()));

        if (r.options() != null) {
            p.getOptions().clear();
            int i = 0;
            for (OptionUpsert o : r.options()) {
                ProductOption opt = new ProductOption();
                opt.setProduct(p);
                opt.setCode(o.code().trim().toLowerCase());
                opt.setName(o.name().trim());
                opt.setDisplayType(o.displayType() == null ? "CHIPS" : o.displayType());
                opt.setVariantDefining(o.variantDefining());
                opt.setSortOrder(i++);
                opt.values(o.values().stream().map(v -> new ProductOption.Value(v.value(), v.label(),
                        v.priceDelta() == null ? BigDecimal.ZERO : v.priceDelta(), v.hex(), v.description())).toList());
                p.getOptions().add(opt);
            }
        }
        if (r.printAreas() != null) {
            p.getPrintAreas().clear();
            int i = 0;
            for (PrintAreaUpsert a : r.printAreas()) {
                PrintArea area = new PrintArea();
                area.setProduct(p);
                area.setCode(a.code().trim().toUpperCase());
                area.setName(a.name());
                area.setView(a.view() == null ? "front" : a.view());
                area.setWidthMm(a.widthMm());
                area.setHeightMm(a.heightMm());
                area.setBoxX(a.boxX());
                area.setBoxY(a.boxY());
                area.setBoxW(a.boxW());
                area.setBoxH(a.boxH());
                area.setSafeInsetMm(a.safeInsetMm());
                area.setMinDpi(a.minDpi() <= 0 ? 150 : a.minDpi());
                area.setSortOrder(i++);
                p.getPrintAreas().add(area);
            }
        }
        if (r.printMethods() != null) {
            p.getPrintMethods().clear();
            for (ProductMethodUpsert m : r.printMethods()) {
                ProductPrintMethod ppm = new ProductPrintMethod();
                ppm.setProduct(p);
                ppm.setPrintMethod(printMethods.findByCode(m.methodCode())
                        .orElseThrow(() -> ApiException.badRequest("UNKNOWN_METHOD", "Unknown print method " + m.methodCode())));
                ppm.setPriority(m.priority());
                ppm.setPricePerArea(Money.round(m.pricePerArea()));
                ppm.setPhotoSurcharge(Money.round(Money.nz(m.photoSurcharge())));
                ppm.setSetupFee(Money.round(Money.nz(m.setupFee())));
                ppm.setMinQty(Math.max(1, m.minQty()));
                ppm.setMaxQty(m.maxQty() <= 0 ? 10000 : m.maxQty());
                ppm.setMaxColors(m.maxColors());
                ppm.setSupportsPhoto(m.supportsPhoto());
                ppm.setSupportsDarkGarments(m.supportsDarkGarments());
                ppm.setLeadTimeDays(Math.max(1, m.leadTimeDays()));
                ppm.setQualityScore(Math.min(5, Math.max(1, m.qualityScore())));
                ppm.setPartnerId(m.partnerId());
                ppm.setActive(m.active());
                p.getPrintMethods().add(ppm);
            }
        }
        products.save(p);
        regenerateVariants(p);
        audit.record(id == null ? "PRODUCT_CREATED" : "PRODUCT_UPDATED", "Product", p.getId(), before, ProductDetail.of(p));
        return ProductDetail.of(p);
    }

    /** Builds the SKU matrix from variant-defining options, preserving stock of existing SKUs. */
    public void regenerateVariants(Product p) {
        List<ProductOption> defining = p.getOptions().stream().filter(ProductOption::isVariantDefining).toList();
        List<Map<String, String>> combos = new ArrayList<>();
        combos.add(new TreeMap<>());
        for (ProductOption o : defining) {
            List<Map<String, String>> next = new ArrayList<>();
            for (Map<String, String> c : combos)
                for (ProductOption.Value v : o.values()) {
                    Map<String, String> m = new TreeMap<>(c);
                    m.put(o.getCode(), v.value());
                    next.add(m);
                }
            combos = next;
        }
        Map<Map<String, String>, ProductVariant> existing = new HashMap<>();
        p.getVariants().forEach(v -> existing.put(v.optionValues(), v));
        String prefix = "SB-" + p.getProductType().replaceAll("[^A-Z0-9]", "") + "-" +
                p.getSlug().replaceAll("[^a-z0-9]", "").toUpperCase();
        prefix = prefix.length() > 40 ? prefix.substring(0, 40) : prefix;
        Set<Map<String, String>> wanted = new HashSet<>(combos);
        p.getVariants().forEach(v -> v.setActive(wanted.contains(v.optionValues())));
        for (Map<String, String> combo : combos) {
            if (existing.containsKey(combo)) continue;
            ProductVariant v = new ProductVariant();
            v.setProduct(p);
            String suffix = combo.values().stream().map(x -> x.replaceAll("[^A-Za-z0-9]", "").toUpperCase())
                    .collect(Collectors.joining("-"));
            String sku = suffix.isEmpty() ? prefix : prefix + "-" + suffix;
            while (variants.findBySku(sku).isPresent()) sku = sku + "X";
            v.setSku(sku);
            v.optionValues(combo);
            v.setWeightGrams(switch (p.getMockupType()) {
                case "mug", "bottle" -> 400;
                case "hoodie" -> 550;
                case "tote", "laptopbag" -> 300;
                default -> 200;
            });
            p.getVariants().add(v);
        }
        products.save(p);
    }

    @Transactional
    public void updateStock(UUID productId, List<VariantStockUpdate> updates) {
        Product p = get(productId);
        Map<UUID, VariantStockUpdate> byId = updates.stream().collect(Collectors.toMap(VariantStockUpdate::variantId, x -> x));
        p.getVariants().forEach(v -> {
            VariantStockUpdate u = byId.get(v.getId());
            if (u != null) {
                v.setStock(u.stock());
                v.setActive(u.active());
            }
        });
        audit.record("STOCK_UPDATED", "Product", productId, null, updates);
    }

    @Transactional
    public void setStatus(UUID id, Product.Status status) {
        Product p = get(id);
        Product.Status old = p.getStatus();
        p.setStatus(status);
        audit.record("PRODUCT_STATUS", "Product", id, old, status);
    }

    @Transactional
    public PrintMethod savePrintMethod(UUID id, PrintMethodUpsert r) {
        PrintMethod m = id == null ? new PrintMethod() : printMethods.findById(id).orElseThrow(() -> ApiException.notFound("Print method"));
        m.setCode(r.code().trim().toUpperCase());
        m.setName(r.name());
        m.setCustomerLabel(r.customerLabel());
        m.setDescription(r.description());
        m.setBestFor(r.bestFor());
        m.setActive(r.active());
        printMethods.save(m);
        audit.record(id == null ? "PRINT_METHOD_CREATED" : "PRINT_METHOD_UPDATED", "PrintMethod", m.getId(), null, r);
        return m;
    }

    public List<PrintMethod> allPrintMethods() {
        return printMethods.findAllByOrderByCodeAsc();
    }

    public static String slugify(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }
}
