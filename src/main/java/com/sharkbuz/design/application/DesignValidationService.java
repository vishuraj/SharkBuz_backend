package com.sharkbuz.design.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.sharkbuz.catalogue.domain.PrintArea;
import com.sharkbuz.catalogue.domain.Product;
import com.sharkbuz.design.domain.DesignAsset;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.errors.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Server-side validation of the design document against print-area constraints (FR-DES-06/08).
 * <p>
 * Document shape (all geometry in millimetres relative to the print area's top-left corner):
 * <pre>
 * { "areas": { "FRONT": { "elements": [
 *     {"id":"e1","type":"image","assetId":"...","x":10,"y":10,"width":120,"height":90,"rotation":0},
 *     {"id":"e2","type":"text","text":"Hello","fontFamily":"Poppins","fontSize":12,"fill":"#000","x":..}
 * ]}}}
 * </pre>
 * The canvas is an authoring tool only - this service is the source of truth for printability.
 */
@Service
@RequiredArgsConstructor
public class DesignValidationService {
    private static final double TOLERANCE_MM = 0.5;

    private final DesignAsset.Repo assets;
    private final com.sharkbuz.catalogue.application.CatalogueService catalogue;

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public ValidationResult validate(UUID productId, String canvasJson) {
        return validate(catalogue.get(productId), canvasJson);
    }

    public record Issue(String area, String elementId, String code, String message) {
    }

    /** Facts about the artwork that feed pricing and print-method recommendation. */
    public record ArtworkSummary(List<String> areasUsed, int imageElements, int textElements, boolean hasPhoto,
                                 int estimatedColors, double coveragePercent) {
    }

    public record ValidationResult(String status, boolean printable, List<Issue> errors, List<Issue> warnings,
                                   ArtworkSummary summary) {
    }

    public ValidationResult validate(Product product, String canvasJson) {
        JsonNode root;
        try {
            root = Json.MAPPER.readTree(canvasJson == null ? "{}" : canvasJson);
        } catch (Exception e) {
            throw ApiException.badRequest("INVALID_DESIGN", "Design document is not valid JSON");
        }
        if (canvasJson != null && canvasJson.length() > 500_000)
            throw ApiException.badRequest("DESIGN_TOO_LARGE", "Design document is too large");

        Map<String, PrintArea> areaByCode = new HashMap<>();
        product.getPrintAreas().forEach(a -> areaByCode.put(a.getCode(), a));

        List<Issue> errors = new ArrayList<>();
        List<Issue> warnings = new ArrayList<>();
        List<String> used = new ArrayList<>();
        int images = 0, texts = 0;
        boolean photo = false;
        Set<String> colors = new HashSet<>();
        double coverage = 0;

        JsonNode areas = root.path("areas");
        Iterator<Map.Entry<String, JsonNode>> it = areas.isObject() ? areas.fields() : Collections.emptyIterator();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> entry = it.next();
            JsonNode elements = entry.getValue().path("elements");
            if (!elements.isArray() || elements.isEmpty()) continue;
            PrintArea area = areaByCode.get(entry.getKey());
            if (area == null) {
                errors.add(new Issue(entry.getKey(), null, "UNKNOWN_AREA", "This product cannot be printed on " + entry.getKey()));
                continue;
            }
            if (elements.size() > 30) errors.add(new Issue(area.getCode(), null, "TOO_MANY_ELEMENTS",
                    area.getName() + " has too many elements (max 30)"));
            used.add(area.getCode());
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (JsonNode el : elements) {
                String id = el.path("id").asText(null);
                String type = el.path("type").asText("");
                double x = el.path("x").asDouble(), y = el.path("y").asDouble();
                double w = el.path("width").asDouble(), h = el.path("height").asDouble();
                double rot = el.path("rotation").asDouble(0);
                if (w <= 0 || h <= 0) {
                    errors.add(new Issue(area.getCode(), id, "INVALID_SIZE", "An element has no size"));
                    continue;
                }
                double[] box = rotatedBounds(x, y, w, h, rot);
                minX = Math.min(minX, box[0]);
                minY = Math.min(minY, box[1]);
                maxX = Math.max(maxX, box[2]);
                maxY = Math.max(maxY, box[3]);
                String label = "image".equals(type) ? "An image" : "Text \"" + truncate(el.path("text").asText("")) + "\"";
                if (box[0] < -TOLERANCE_MM || box[1] < -TOLERANCE_MM || box[2] > area.getWidthMm() + TOLERANCE_MM
                        || box[3] > area.getHeightMm() + TOLERANCE_MM) {
                    errors.add(new Issue(area.getCode(), id, "OUT_OF_PRINT_AREA",
                            label + " extends outside the printable area on " + area.getName() + " and would be cut off"));
                } else {
                    int s = area.getSafeInsetMm();
                    if (box[0] < s || box[1] < s || box[2] > area.getWidthMm() - s || box[3] > area.getHeightMm() - s)
                        warnings.add(new Issue(area.getCode(), id, "OUTSIDE_SAFE_AREA",
                                label + " is very close to the edge of " + area.getName() + " - small trimming may occur"));
                }

                if ("image".equals(type)) {
                    images++;
                    String assetId = el.path("assetId").asText(null);
                    Optional<DesignAsset> asset = Optional.empty();
                    try {
                        if (assetId != null) asset = assets.findById(UUID.fromString(assetId));
                    } catch (IllegalArgumentException ignored) {
                    }
                    if (asset.isEmpty() || asset.get().getAssetType() != DesignAsset.Type.ARTWORK) {
                        errors.add(new Issue(area.getCode(), id, "MISSING_ARTWORK", "An uploaded image is missing - please re-upload it"));
                        continue;
                    }
                    DesignAsset a = asset.get();
                    if (a.isVector()) {
                        colors.add("vector:" + a.getId());
                        colors.add("vector2:" + a.getId());
                    } else {
                        photo = true;
                        double scaleX = Math.abs(el.path("scaleX").asDouble(1));
                        double printedWidthIn = (w * scaleX) / 25.4;
                        double dpi = a.getWidthPx() / printedWidthIn;
                        if (dpi < area.getMinDpi() / 2.0) {
                            errors.add(new Issue(area.getCode(), id, "RESOLUTION_TOO_LOW", String.format(Locale.ROOT,
                                    "An image is too low resolution for this size (%.0f DPI). Make it smaller or upload a larger file.", dpi)));
                        } else if (dpi < area.getMinDpi()) {
                            warnings.add(new Issue(area.getCode(), id, "LOW_RESOLUTION", String.format(Locale.ROOT,
                                    "An image may print slightly blurry at this size (%.0f DPI, %d recommended)", dpi, area.getMinDpi())));
                        }
                    }
                } else if ("text".equals(type)) {
                    texts++;
                    String text = el.path("text").asText("").trim();
                    if (text.isEmpty()) warnings.add(new Issue(area.getCode(), id, "EMPTY_TEXT", "A text box is empty"));
                    if (text.length() > 300) errors.add(new Issue(area.getCode(), id, "TEXT_TOO_LONG", "Text is too long (max 300 characters)"));
                    double fontMm = el.path("fontSize").asDouble(10);
                    if (fontMm < 3) warnings.add(new Issue(area.getCode(), id, "TINY_TEXT",
                            label + " is very small and may be hard to read once printed"));
                    colors.add(el.path("fill").asText("#000000").toLowerCase(Locale.ROOT));
                    if (el.hasNonNull("stroke") && el.path("strokeWidth").asDouble(0) > 0)
                        colors.add(el.path("stroke").asText().toLowerCase(Locale.ROOT));
                } else if ("shape".equals(type)) {
                    colors.add(el.path("fill").asText("#000000").toLowerCase(Locale.ROOT));
                } else {
                    errors.add(new Issue(area.getCode(), id, "UNKNOWN_ELEMENT", "Unsupported design element"));
                }
            }
            if (minX != Double.MAX_VALUE) {
                double cw = Math.max(0, Math.min(maxX, area.getWidthMm()) - Math.max(minX, 0));
                double ch = Math.max(0, Math.min(maxY, area.getHeightMm()) - Math.max(minY, 0));
                coverage = Math.max(coverage, 100.0 * cw * ch / (area.getWidthMm() * (double) area.getHeightMm()));
            }
        }
        if (used.isEmpty()) errors.add(new Issue(null, null, "EMPTY_DESIGN", "Add at least one image or text to your design"));

        int estimatedColors = photo ? 99 : Math.max(1, colors.size());
        String status = !errors.isEmpty() ? "INVALID" : !warnings.isEmpty() ? "WARNINGS" : "VALID";
        return new ValidationResult(status, errors.isEmpty(), errors, warnings,
                new ArtworkSummary(used, images, texts, photo, estimatedColors, Math.round(coverage * 10) / 10.0));
    }

    /** Konva rotates around the element origin (x, y). Returns [minX, minY, maxX, maxY]. */
    static double[] rotatedBounds(double x, double y, double w, double h, double deg) {
        double r = Math.toRadians(deg), c = Math.cos(r), s = Math.sin(r);
        double[][] pts = {{0, 0}, {w, 0}, {w, h}, {0, h}};
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (double[] p : pts) {
            double px = x + p[0] * c - p[1] * s, py = y + p[0] * s + p[1] * c;
            minX = Math.min(minX, px);
            minY = Math.min(minY, py);
            maxX = Math.max(maxX, px);
            maxY = Math.max(maxY, py);
        }
        return new double[]{minX, minY, maxX, maxY};
    }

    private static String truncate(String s) {
        return s.length() > 20 ? s.substring(0, 20) + "..." : s;
    }
}
