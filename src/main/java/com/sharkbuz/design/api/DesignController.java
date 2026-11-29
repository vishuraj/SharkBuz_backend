package com.sharkbuz.design.api;

import com.sharkbuz.design.application.AssetService;
import com.sharkbuz.design.application.AssetService.AssetView;
import com.sharkbuz.design.application.DesignService;
import com.sharkbuz.design.application.DesignService.DesignView;
import com.sharkbuz.design.application.DesignService.VersionView;
import com.sharkbuz.design.application.DesignValidationService;
import com.sharkbuz.design.application.DesignValidationService.ValidationResult;
import com.sharkbuz.design.domain.DesignAsset;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class DesignController {
    private final DesignService designs;
    private final DesignValidationService validator;
    private final AssetService assets;

    public record CreateDesignRequest(@NotNull UUID productId, @Size(max = 120) String name) {
    }

    public record SaveVersionRequest(@NotBlank String canvasJson, Map<String, String> selections, UUID previewAssetId,
                                     @Size(max = 120) String name) {
    }

    public record ValidateRequest(@NotNull UUID productId, @NotBlank String canvasJson) {
    }

    public record PreviewRequest(@NotBlank String dataUrl) {
    }

    @PostMapping("/designs")
    public DesignView create(@Valid @RequestBody CreateDesignRequest r) {
        return designs.create(CurrentUser.require().id(), r.productId(), r.name());
    }

    @GetMapping("/designs")
    public List<DesignView> mine() {
        return designs.mine(CurrentUser.require().id());
    }

    @GetMapping("/designs/{id}")
    public DesignView get(@PathVariable UUID id) {
        return designs.get(CurrentUser.require().id(), id);
    }

    @DeleteMapping("/designs/{id}")
    public void archive(@PathVariable UUID id) {
        designs.archive(CurrentUser.require().id(), id);
    }

    /** Save a new immutable version of the editable design. */
    @PutMapping("/designs/{id}/versions")
    public VersionView saveVersion(@PathVariable UUID id, @Valid @RequestBody SaveVersionRequest r) {
        return designs.saveVersion(CurrentUser.require().id(), id, r.canvasJson(), r.selections(), r.previewAssetId(), r.name());
    }

    /** Validate an unsaved design against print constraints (guest-accessible). */
    @PostMapping("/designs/validate")
    public ValidationResult validate(@Valid @RequestBody ValidateRequest r) {
        return validator.validate(r.productId(), r.canvasJson());
    }

    /** Upload artwork (PNG, JPG/JPEG, SVG). Local adapter for the presigned-upload flow. */
    @PostMapping(value = "/assets", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AssetView upload(@RequestParam("file") MultipartFile file) throws IOException {
        return assets.uploadArtwork(CurrentUser.require().id(), file.getOriginalFilename(), file.getBytes());
    }

    /** Store the rendered mockup preview (preview only, never production artwork). */
    @PostMapping("/assets/preview")
    public AssetView preview(@Valid @RequestBody PreviewRequest r) {
        return assets.uploadPreview(CurrentUser.require().id(), r.dataUrl());
    }

    /** Fresh signed URL for an asset the caller owns (signed URLs are short-lived). */
    @GetMapping("/assets/{id}")
    public AssetView asset(@PathVariable UUID id) {
        DesignAsset a = assets.get(id);
        var p = CurrentUser.require();
        if (a.getOwnerId() != null && !a.getOwnerId().equals(p.id()) && !p.isStaff()) throw ApiException.notFound("Asset");
        return assets.view(a);
    }

    /** Short-lived signed URL access to private assets. */
    @GetMapping("/assets/{id}/content")
    public ResponseEntity<byte[]> content(@PathVariable UUID id, @RequestParam long exp, @RequestParam String sig) {
        if (!assets.verify(id, exp, sig)) throw new ApiException(HttpStatus.FORBIDDEN, "LINK_EXPIRED", "This file link has expired");
        DesignAsset a = assets.get(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(a.getMimeType()))
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(30)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; img-src data:")
                .body(assets.content(a));
    }
}
