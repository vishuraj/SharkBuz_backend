package com.sharkbuz.admin.api;

import com.sharkbuz.catalogue.api.CatalogueDtos.*;
import com.sharkbuz.catalogue.application.CatalogueService;
import com.sharkbuz.catalogue.domain.PrintMethod;
import com.sharkbuz.catalogue.domain.Product;
import com.sharkbuz.shared.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','CATALOGUE_MANAGER')")
public class AdminCatalogueController {
    private final CatalogueService catalogue;

    @GetMapping("/categories")
    public List<CategoryView> categories() {
        return catalogue.allCategories();
    }

    @PostMapping("/categories")
    public CategoryView createCategory(@Valid @RequestBody CategoryUpsert r) {
        return catalogue.saveCategory(null, r);
    }

    @PutMapping("/categories/{id}")
    public CategoryView updateCategory(@PathVariable UUID id, @Valid @RequestBody CategoryUpsert r) {
        return catalogue.saveCategory(id, r);
    }

    @GetMapping("/products")
    public PageResponse<ProductSummary> products(@RequestParam(required = false) String q,
                                                 @RequestParam(required = false) String category,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "50") int size) {
        return catalogue.search(category, q, null, null, null, null, null, "name", page, size, true, status);
    }

    @GetMapping("/products/{id}")
    public AdminProductView product(@PathVariable UUID id) {
        return catalogue.adminProduct(id);
    }

    @PostMapping("/products")
    public ProductDetail create(@Valid @RequestBody ProductUpsert r) {
        return catalogue.saveProduct(null, r);
    }

    @PutMapping("/products/{id}")
    public ProductDetail update(@PathVariable UUID id, @Valid @RequestBody ProductUpsert r) {
        return catalogue.saveProduct(id, r);
    }

    @PostMapping("/products/{id}/status/{status}")
    public void status(@PathVariable UUID id, @PathVariable Product.Status status) {
        catalogue.setStatus(id, status);
    }

    @PutMapping("/products/{id}/stock")
    public void stock(@PathVariable UUID id, @Valid @RequestBody List<VariantStockUpdate> updates) {
        catalogue.updateStock(id, updates);
    }

    @GetMapping("/print-methods")
    public List<PrintMethod> printMethods() {
        return catalogue.allPrintMethods();
    }

    @PostMapping("/print-methods")
    public PrintMethod createMethod(@Valid @RequestBody PrintMethodUpsert r) {
        return catalogue.savePrintMethod(null, r);
    }

    @PutMapping("/print-methods/{id}")
    public PrintMethod updateMethod(@PathVariable UUID id, @Valid @RequestBody PrintMethodUpsert r) {
        return catalogue.savePrintMethod(id, r);
    }
}
