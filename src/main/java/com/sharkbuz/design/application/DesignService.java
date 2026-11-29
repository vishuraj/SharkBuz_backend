package com.sharkbuz.design.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sharkbuz.catalogue.application.CatalogueService;
import com.sharkbuz.catalogue.domain.Product;
import com.sharkbuz.design.application.DesignValidationService.ValidationResult;
import com.sharkbuz.design.domain.Design;
import com.sharkbuz.design.domain.DesignAsset;
import com.sharkbuz.design.domain.DesignVersion;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.errors.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DesignService {
    private final Design.Repo designs;
    private final DesignVersion.Repo versions;
    private final DesignAsset.Repo assets;
    private final CatalogueService catalogue;
    private final DesignValidationService validator;
    private final AssetService assetService;

    public record DesignView(UUID id, String name, UUID productId, String productName, String productSlug,
                             String mockupType, UUID currentVersionId, Integer versionNo, String canvasJson,
                             Map<String, String> selections, String validationStatus, String previewUrl,
                             Instant updatedAt) {
    }

    public record VersionView(UUID id, UUID designId, int versionNo, String validationStatus,
                              ValidationResult validation, String previewUrl, Instant createdAt) {
    }

    @Transactional
    public DesignView create(UUID userId, UUID productId, String name) {
        Product p = catalogue.get(productId);
        if (!p.isCustomisable()) throw ApiException.badRequest("NOT_CUSTOMISABLE", "This product cannot be customised");
        Design d = new Design();
        d.setUserId(userId);
        d.setProductId(productId);
        d.setName(name == null || name.isBlank() ? "My " + p.getName() : name.trim());
        designs.save(d);
        return view(d, p, null);
    }

    @Transactional
    public VersionView saveVersion(UUID userId, UUID designId, String canvasJson, Map<String, String> selections,
                                   UUID previewAssetId, String name) {
        Design d = owned(userId, designId);
        Product p = catalogue.get(d.getProductId());
        ValidationResult result = validator.validate(p, canvasJson);
        // Ensure every referenced artwork belongs to this customer (access check on every asset).
        assertAssetsOwned(userId, canvasJson);
        if (previewAssetId != null) {
            DesignAsset preview = assets.findById(previewAssetId).orElseThrow(() -> ApiException.notFound("Preview"));
            if (!userId.equals(preview.getOwnerId())) throw ApiException.forbidden("Preview does not belong to you");
        }
        int next = versions.findTopByDesignIdOrderByVersionNoDesc(designId).map(v -> v.getVersionNo() + 1).orElse(1);
        DesignVersion v = new DesignVersion();
        v.setDesignId(designId);
        v.setVersionNo(next);
        v.setCanvasJson(canvasJson);
        v.setSelectionsJson(Json.write(selections == null ? Map.of() : selections));
        v.setValidationStatus(DesignVersion.ValidationStatus.valueOf(result.status()));
        v.setValidationJson(Json.write(result));
        v.setPreviewAssetId(previewAssetId);
        versions.save(v);
        d.setCurrentVersionId(v.getId());
        if (previewAssetId != null) d.setPreviewAssetId(previewAssetId);
        if (name != null && !name.isBlank()) d.setName(name.trim());
        d.setUpdatedAt(Instant.now());
        return versionView(v);
    }

    private void assertAssetsOwned(UUID userId, String canvasJson) {
        try {
            var root = Json.MAPPER.readTree(canvasJson);
            root.path("areas").forEach(area -> area.path("elements").forEach(el -> {
                if ("image".equals(el.path("type").asText())) {
                    try {
                        UUID id = UUID.fromString(el.path("assetId").asText());
                        assets.findById(id).ifPresent(a -> {
                            if (a.getOwnerId() != null && !a.getOwnerId().equals(userId))
                                throw ApiException.forbidden("An image in this design does not belong to you");
                        });
                    } catch (IllegalArgumentException ignored) {
                        // reported by validation as MISSING_ARTWORK
                    }
                }
            }));
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.badRequest("INVALID_DESIGN", "Design document is not valid");
        }
    }

    @Transactional(readOnly = true)
    public List<DesignView> mine(UUID userId) {
        return designs.findByUserIdAndArchivedFalseOrderByUpdatedAtDesc(userId).stream()
                .map(d -> view(d, catalogue.get(d.getProductId()),
                        d.getCurrentVersionId() == null ? null : versions.findById(d.getCurrentVersionId()).orElse(null)))
                .toList();
    }

    @Transactional(readOnly = true)
    public DesignView get(UUID userId, UUID designId) {
        Design d = owned(userId, designId);
        return view(d, catalogue.get(d.getProductId()),
                d.getCurrentVersionId() == null ? null : versions.findById(d.getCurrentVersionId()).orElse(null));
    }

    @Transactional
    public void archive(UUID userId, UUID designId) {
        owned(userId, designId).setArchived(true);
    }

    public DesignVersion version(UUID versionId) {
        return versions.findById(versionId).orElseThrow(() -> ApiException.notFound("Design version"));
    }

    public Design design(UUID designId) {
        return designs.findById(designId).orElseThrow(() -> ApiException.notFound("Design"));
    }

    public ValidationResult validationOf(DesignVersion v) {
        return Json.read(v.getValidationJson(), ValidationResult.class);
    }

    private Design owned(UUID userId, UUID designId) {
        return designs.findByIdAndUserId(designId, userId).orElseThrow(() -> ApiException.notFound("Design"));
    }

    private DesignView view(Design d, Product p, DesignVersion v) {
        Map<String, String> sel = v == null ? Map.of() :
                Json.read(v.getSelectionsJson(), new TypeReference<Map<String, String>>() {
                });
        return new DesignView(d.getId(), d.getName(), p.getId(), p.getName(), p.getSlug(), p.getMockupType(),
                d.getCurrentVersionId(), v == null ? null : v.getVersionNo(), v == null ? null : v.getCanvasJson(),
                sel, v == null ? null : v.getValidationStatus().name(), assetService.url(d.getPreviewAssetId()),
                d.getUpdatedAt());
    }

    private VersionView versionView(DesignVersion v) {
        return new VersionView(v.getId(), v.getDesignId(), v.getVersionNo(), v.getValidationStatus().name(),
                validationOf(v), assetService.url(v.getPreviewAssetId()), v.getCreatedAt());
    }
}
