package com.sharkbuz.catalogue.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class CatalogueRepositories {
    private CatalogueRepositories() {
    }

    public interface CategoryRepository extends JpaRepository<Category, UUID> {
        List<Category> findByActiveTrueOrderByDisplayOrderAsc();

        List<Category> findAllByOrderByDisplayOrderAsc();

        Optional<Category> findBySlug(String slug);

        boolean existsBySlug(String slug);
    }

    public interface ProductRepository extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {
        Optional<Product> findBySlug(String slug);

        boolean existsBySlug(String slug);

        List<Product> findByFeaturedTrueAndStatusIn(Collection<Product.Status> statuses);

        long countByCategoryIdAndStatusIn(UUID categoryId, Collection<Product.Status> statuses);

        Page<Product> findByStatusIn(Collection<Product.Status> statuses, Pageable pageable);
    }

    public interface ProductVariantRepository extends JpaRepository<ProductVariant, UUID> {
        Optional<ProductVariant> findBySku(String sku);
    }

    public interface PrintMethodRepository extends JpaRepository<PrintMethod, UUID> {
        Optional<PrintMethod> findByCode(String code);

        List<PrintMethod> findAllByOrderByCodeAsc();
    }
}
