package com.sharkbuz.catalogue.api;

import com.sharkbuz.catalogue.api.CatalogueDtos.*;
import com.sharkbuz.catalogue.application.CatalogueService;
import com.sharkbuz.shared.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CatalogueController {
    private final CatalogueService catalogue;

    @GetMapping("/categories")
    public List<CategoryView> categories() {
        return catalogue.activeCategories();
    }

    @GetMapping("/products")
    public PageResponse<ProductSummary> products(@RequestParam(required = false) String category,
                                                 @RequestParam(required = false) String q,
                                                 @RequestParam(required = false) String type,
                                                 @RequestParam(required = false) Boolean featured,
                                                 @RequestParam(required = false) Boolean customisable,
                                                 @RequestParam(required = false) BigDecimal minPrice,
                                                 @RequestParam(required = false) BigDecimal maxPrice,
                                                 @RequestParam(required = false) String sort,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "24") int size) {
        return catalogue.search(category, q, type, featured, customisable, minPrice, maxPrice, sort, page, size, false, null);
    }

    @GetMapping("/products/{idOrSlug}")
    public ProductDetail product(@PathVariable String idOrSlug) {
        return catalogue.productDetail(idOrSlug, false);
    }

    @GetMapping("/print-methods")
    public List<MethodView> printMethods() {
        return catalogue.printMethods();
    }

    /** Landing page payload: featured products and categories (FR-CAT-05). */
    @GetMapping("/home")
    public Map<String, Object> home() {
        return Map.of("featured", catalogue.featured(), "categories", catalogue.activeCategories());
    }
}
