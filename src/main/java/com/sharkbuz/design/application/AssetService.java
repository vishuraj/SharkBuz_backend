package com.sharkbuz.design.application;

import com.sharkbuz.design.domain.DesignAsset;
import com.sharkbuz.shared.Hmac;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.storage.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Upload validation and storage (FR-DES-01, SRS 13): magic-byte type detection, size limits,
 * decompression-bomb guard via header-only dimension read, and SVG script/external-reference rejection.
 */
@Service
@RequiredArgsConstructor
public class AssetService {
    private static final int MAX_DIMENSION = 12000;
    private static final Pattern SVG_DANGER = Pattern.compile(
            "(<script|<foreignobject|<iframe|<embed|<object|<!entity|<!doctype|\\son[a-z]+\\s*=|javascript:|" +
                    "(xlink:)?href\\s*=\\s*[\"']\\s*(https?:|//|file:|data:text)|@import|url\\(\\s*[\"']?\\s*(https?:|//))",
            Pattern.CASE_INSENSITIVE);

    private final StorageService storage;
    private final DesignAsset.Repo assets;

    @Value("${sharkbuz.storage.max-upload-bytes}")
    private long maxBytes;

    public record AssetView(UUID id, String url, String mimeType, Integer width, Integer height, long sizeBytes,
                            String assetType, String originalName) {
    }

    @Transactional
    public AssetView uploadArtwork(UUID ownerId, String originalName, byte[] data) {
        if (data == null || data.length == 0) throw ApiException.badRequest("EMPTY_FILE", "The file is empty");
        if (data.length > maxBytes) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE",
                "Files must be " + (maxBytes / 1024 / 1024) + " MB or smaller");
        String mime = detect(data);
        if (mime == null) throw ApiException.badRequest("UNSUPPORTED_TYPE", "Please upload a PNG, JPG or SVG file");
        Integer w = null, h = null;
        if ("image/svg+xml".equals(mime)) {
            String svg = new String(data, StandardCharsets.UTF_8);
            if (SVG_DANGER.matcher(svg).find())
                throw ApiException.badRequest("UNSAFE_SVG", "This SVG contains scripts or external references and cannot be used");
        } else {
            int[] dims = dimensions(data);
            w = dims[0];
            h = dims[1];
            if (w > MAX_DIMENSION || h > MAX_DIMENSION)
                throw ApiException.badRequest("IMAGE_TOO_LARGE", "Images must be at most " + MAX_DIMENSION + " px on each side");
            if (w < 50 || h < 50) throw ApiException.badRequest("IMAGE_TOO_SMALL", "Image is too small to print");
        }
        return store(ownerId, sanitizeName(originalName), data, mime, DesignAsset.Type.ARTWORK, w, h);
    }

    /** Stores the browser-rendered mockup preview (clearly typed PREVIEW, never used for production). */
    @Transactional
    public AssetView uploadPreview(UUID ownerId, String dataUrl) {
        if (dataUrl == null || !dataUrl.startsWith("data:image/png;base64,"))
            throw ApiException.badRequest("INVALID_PREVIEW", "Preview must be a PNG data URL");
        byte[] data = Base64.getDecoder().decode(dataUrl.substring("data:image/png;base64,".length()));
        if (data.length > 4 * 1024 * 1024) throw ApiException.badRequest("PREVIEW_TOO_LARGE", "Preview too large");
        if (!"image/png".equals(detect(data))) throw ApiException.badRequest("INVALID_PREVIEW", "Preview must be PNG");
        int[] dims = dimensions(data);
        return store(ownerId, "preview.png", data, "image/png", DesignAsset.Type.PREVIEW, dims[0], dims[1]);
    }

    private AssetView store(UUID ownerId, String name, byte[] data, String mime, DesignAsset.Type type, Integer w, Integer h) {
        String ext = switch (mime) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpg";
            default -> "svg";
        };
        DesignAsset a = new DesignAsset();
        a.setOwnerId(ownerId);
        a.setObjectKey(storage.put(type.name().toLowerCase(Locale.ROOT), ext, data));
        a.setMimeType(mime);
        a.setSizeBytes(data.length);
        a.setChecksum(Hmac.sha256(data));
        a.setAssetType(type);
        a.setWidthPx(w);
        a.setHeightPx(h);
        a.setOriginalName(name);
        assets.save(a);
        return view(a);
    }

    public AssetView view(DesignAsset a) {
        return new AssetView(a.getId(), storage.signedUrl(a.getId()), a.getMimeType(), a.getWidthPx(), a.getHeightPx(),
                a.getSizeBytes(), a.getAssetType().name(), a.getOriginalName());
    }

    public String url(UUID assetId) {
        return assetId == null ? null : storage.signedUrl(assetId);
    }

    public DesignAsset get(UUID id) {
        return assets.findById(id).orElseThrow(() -> ApiException.notFound("Asset"));
    }

    public byte[] content(DesignAsset a) {
        return storage.get(a.getObjectKey());
    }

    public boolean verify(UUID id, long exp, String sig) {
        return storage.verify(id, exp, sig);
    }

    static String detect(byte[] d) {
        if (d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') return "image/png";
        if (d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) return "image/jpeg";
        String head = new String(d, 0, Math.min(d.length, 1024), StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
        if (head.startsWith("\uFEFF")) head = head.substring(1);
        if ((head.startsWith("<?xml") || head.startsWith("<svg")) && head.contains("<svg")) return "image/svg+xml";
        return null;
    }

    /** Reads dimensions from the header only - never decodes the full bitmap. */
    private static int[] dimensions(byte[] data) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw ApiException.badRequest("CORRUPT_IMAGE", "The image could not be read");
            ImageReader r = readers.next();
            try {
                r.setInput(in, true, true);
                return new int[]{r.getWidth(0), r.getHeight(0)};
            } finally {
                r.dispose();
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.badRequest("CORRUPT_IMAGE", "The image could not be read");
        }
    }

    private static String sanitizeName(String n) {
        if (n == null) return "artwork";
        String s = n.replaceAll("[^A-Za-z0-9._ -]", "_");
        return s.length() > 120 ? s.substring(s.length() - 120) : s;
    }
}
