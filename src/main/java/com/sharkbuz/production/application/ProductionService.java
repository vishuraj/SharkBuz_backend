package com.sharkbuz.production.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.sharkbuz.design.application.AssetService;
import com.sharkbuz.design.domain.DesignAsset;
import com.sharkbuz.order.application.OrderService;
import com.sharkbuz.order.domain.Order;
import com.sharkbuz.order.domain.OrderItem;
import com.sharkbuz.order.domain.OrderStatus;
import com.sharkbuz.production.domain.Partner;
import com.sharkbuz.production.domain.ProductionJob;
import com.sharkbuz.production.domain.ProductionJob.Status;
import com.sharkbuz.production.domain.QualityCheck;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.audit.AuditService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.events.OutboxService;
import com.sharkbuz.shared.security.AuthPrincipal;
import com.sharkbuz.shared.security.CurrentUser;
import com.sharkbuz.shared.security.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/** Production & fulfilment (FR-FUL-01..04). */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductionService {
    private static final Set<Status> PRINTING_STARTED = EnumSet.of(Status.QUEUED, Status.PRINTING, Status.QC_PENDING,
            Status.QC_PASSED, Status.PACKED);

    private final ProductionJob.Repo jobs;
    private final QualityCheck.Repo qcs;
    private final Partner.Repo partners;
    private final PartnerAdapter adapter;
    private final OrderService orders;
    private final OutboxService outbox;
    private final AssetService assets;
    private final DesignAsset.Repo assetRepo;
    private final AuditService audit;

    public record QcRequest(QualityCheck.Result result, String defectCode, String notes, List<String> evidenceKeys,
                            QualityCheck.Decision decision) {
    }

    /** Creates one job per order item after payment capture / approved COD terms. Idempotent. */
    @Transactional
    public void createJobsForOrder(UUID orderId) {
        Order o = orders.byId(orderId);
        if (o.getStatus() != OrderStatus.PAID && o.getStatus() != OrderStatus.ACCEPTED) {
            log.info("Order {} in {} - skipping production", o.getOrderNumber(), o.getStatus());
            return;
        }
        for (OrderItem item : o.getItems()) {
            if (jobs.existsByOrderItemIdAndSupersededFalse(item.getId())) continue;
            Partner partner = choosePartner(item.getPrintMethodCode(), null);
            createAndSubmit(o, item, partner, null);
        }
        if (o.getStatus() == OrderStatus.PAID) orders.transition(o, OrderStatus.ACCEPTED, null);
    }

    private ProductionJob createAndSubmit(Order o, OrderItem item, Partner partner, UUID reprintOf) {
        ProductionJob job = new ProductionJob();
        job.setOrderId(o.getId());
        job.setOrderNumber(o.getOrderNumber());
        job.setOrderItemId(item.getId());
        job.setMethodCode(item.getPrintMethodCode());
        job.setProductName(item.getProductName());
        job.setSku(item.getSku());
        job.setQuantity(item.getQuantity());
        job.setReprintOf(reprintOf);
        job.setAssetManifestJson(Json.write(manifest(o, item)));
        job.setDueDate(LocalDate.now().plusDays(3));
        if (partner == null) {
            job.setLastNote("No active partner supports " + item.getPrintMethodCode() + " - routed to operations");
            jobs.save(job);
            orders.event(o, "PRODUCTION", "Item " + item.getProductName() + " is awaiting partner assignment", false);
            return job;
        }
        job.setPartnerId(partner.getId());
        job.setPartnerName(partner.getName());
        jobs.save(job);
        try {
            job.setExternalJobRef(adapter.submit(partner, job.getAssetManifestJson()));
            job.setStatus(Status.SUBMITTED);
            job.setSubmittedAt(Instant.now());
        } catch (Exception e) {
            // Left in CREATED; operators can resubmit. Event delivery itself is retried by the outbox.
            job.setLastNote("Submission failed: " + e.getMessage());
            log.warn("Partner submission failed for {}: {}", o.getOrderNumber(), e.getMessage());
        }
        orders.event(o, "PRODUCTION", "Production job created for " + item.getProductName() +
                (reprintOf != null ? " (reprint)" : "") + " with " + partner.getName(), false);
        return job;
    }

    /** Primary partner with the capability, else the configured fallback (SRS 2.4). */
    private Partner choosePartner(String methodCode, UUID exclude) {
        List<Partner> active = partners.findAllByOrderByNameAsc().stream()
                .filter(p -> p.getStatus() == Partner.Status.ACTIVE && !p.getId().equals(exclude))
                .filter(p -> methodCode == null || p.capabilities().contains(methodCode)).toList();
        return active.stream().filter(Partner::isPrimaryPartner).findFirst()
                .or(() -> active.stream().filter(Partner::isFallbackPartner).findFirst())
                .or(() -> active.stream().findFirst()).orElse(null);
    }

    /** Partner-specific production package: artwork refs, dimensions, placement, method, variant, order ref. */
    private Map<String, Object> manifest(Order o, OrderItem item) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderNumber", o.getOrderNumber());
        m.put("orderItemId", item.getId().toString());
        m.put("product", item.getProductName());
        m.put("sku", item.getSku());
        m.put("variant", Json.read(item.getVariantSnapshotJson(), Map.class));
        m.put("quantity", item.getQuantity());
        m.put("printMethod", item.getPrintMethodCode());
        m.put("designVersionId", item.getDesignVersionId() == null ? null : item.getDesignVersionId().toString());
        m.put("previewAssetId", item.getPreviewAssetId() == null ? null : item.getPreviewAssetId().toString());
        m.put("previewNote", "Preview is a mockup for reference only - print from the artwork assets and geometry below.");
        if (item.getProductionSnapshotJson() != null) {
            JsonNode snap = Json.read(item.getProductionSnapshotJson(), JsonNode.class);
            m.put("printAreas", snap.path("printAreas"));
            m.put("design", snap.path("canvas"));
            List<Map<String, Object>> artwork = new ArrayList<>();
            snap.path("canvas").path("areas").fields().forEachRemaining(area -> area.getValue().path("elements").forEach(el -> {
                if ("image".equals(el.path("type").asText())) {
                    try {
                        UUID id = UUID.fromString(el.path("assetId").asText());
                        assetRepo.findById(id).ifPresent(a -> artwork.add(Map.of("area", area.getKey(), "assetId", a.getId().toString(),
                                "mimeType", a.getMimeType(), "checksum", String.valueOf(a.getChecksum()),
                                "widthPx", a.getWidthPx() == null ? 0 : a.getWidthPx(), "heightPx", a.getHeightPx() == null ? 0 : a.getHeightPx())));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }));
            m.put("artworkAssets", artwork);
        }
        m.put("shipTo", "SharkBuz Fulfilment Hub");
        return m;
    }

    /** Manifest with fresh short-lived download URLs for the assigned partner/operator. */
    @Transactional(readOnly = true)
    public Map<String, Object> packageFor(UUID jobId) {
        ProductionJob job = accessible(jobId);
        Map<String, Object> manifest = new LinkedHashMap<>(Json.read(job.getAssetManifestJson(), Map.class));
        Object arts = manifest.get("artworkAssets");
        if (arts instanceof List<?> list) {
            manifest.put("artworkAssets", list.stream().map(o -> {
                Map<String, Object> a = new LinkedHashMap<>((Map<String, Object>) o);
                a.put("downloadUrl", assets.url(UUID.fromString(String.valueOf(a.get("assetId")))));
                return a;
            }).toList());
        }
        if (manifest.get("previewAssetId") != null)
            manifest.put("previewUrl", assets.url(UUID.fromString(String.valueOf(manifest.get("previewAssetId")))));
        return manifest;
    }

    @Transactional
    public ProductionJob advance(UUID jobId, Status next, String note) {
        ProductionJob job = accessible(jobId);
        if (next == Status.QC_PASSED || next == Status.REPRINT_REQUIRED)
            throw ApiException.badRequest("USE_QC", "Record a quality check to pass or fail a job");
        return apply(job, next, note);
    }

    @Transactional
    public ProductionJob applyPartnerUpdate(String externalRef, Status next, String note) {
        ProductionJob job = jobs.findByExternalJobRef(externalRef).orElseThrow(() -> ApiException.notFound("Job"));
        if (job.getStatus() == next) return job;
        return apply(job, next, note);
    }

    private ProductionJob apply(ProductionJob job, Status next, String note) {
        if (!job.getStatus().canMoveTo(next))
            throw ApiException.conflict("INVALID_TRANSITION", "Job cannot move from " + job.getStatus() + " to " + next);
        Status old = job.getStatus();
        job.setStatus(next);
        if (note != null && !note.isBlank()) job.setLastNote(note);
        if (next == Status.ACKNOWLEDGED) job.setAcknowledgedAt(Instant.now());
        if (next == Status.PACKED || next == Status.DISPATCHED) job.setCompletedAt(Instant.now());
        audit.record("JOB_STATUS", "ProductionJob", job.getId(), old, next);

        Order o = orders.byId(job.getOrderId());
        if (PRINTING_STARTED.contains(next) && o.getStatus() == OrderStatus.ACCEPTED)
            orders.transition(o, OrderStatus.IN_PRODUCTION, null);
        if (next == Status.REJECTED) {
            job.setSuperseded(true);
            Partner fallback = choosePartner(job.getMethodCode(), job.getPartnerId());
            OrderItem item = o.getItems().stream().filter(i -> i.getId().equals(job.getOrderItemId())).findFirst().orElseThrow();
            if (fallback != null) createAndSubmit(o, item, fallback, job.getId());
            else if (o.getStatus().canMoveTo(OrderStatus.ON_HOLD)) orders.transition(o, OrderStatus.ON_HOLD,
                    "We're arranging production for your order - this may take a little longer.");
        }
        if (next == Status.FAILED) {
            if (o.getStatus().canMoveTo(OrderStatus.ON_HOLD)) orders.transition(o, OrderStatus.ON_HOLD,
                    "A production issue occurred. Our team is reviewing it and will update you shortly.");
            outbox.publish("Order", o.getId(), "PRODUCTION_FAILED", Map.of("orderId", o.getId().toString(),
                    "jobId", job.getId().toString(), "note", String.valueOf(note)));
        }
        if (next == Status.PACKED) checkOrderPacked(o);
        return job;
    }

    @Transactional
    public QualityCheck recordQc(UUID jobId, QcRequest r) {
        ProductionJob job = accessible(jobId);
        AuthPrincipal p = CurrentUser.require();
        if (job.getStatus() == Status.PRINTING) apply(job, Status.QC_PENDING, "Sent to QC");
        if (job.getStatus() != Status.QC_PENDING) throw ApiException.conflict("NOT_IN_QC", "Job is not awaiting QC");
        if (r.result() == null) throw ApiException.badRequest("RESULT_REQUIRED", "QC result is required");
        QualityCheck qc = new QualityCheck();
        qc.setProductionJobId(jobId);
        qc.setResult(r.result());
        qc.setDefectCode(r.defectCode());
        qc.setNotes(r.notes());
        qc.setEvidenceKeysJson(Json.write(r.evidenceKeys() == null ? List.of() : r.evidenceKeys()));
        qc.setDecision(r.decision() == null ? QualityCheck.Decision.NONE : r.decision());
        qc.setCheckedBy(p.id());
        qc.setCheckedByEmail(p.email());
        qcs.save(qc);

        Order o = orders.byId(job.getOrderId());
        if (r.result() == QualityCheck.Result.PASS || qc.getDecision() == QualityCheck.Decision.ACCEPT_WITH_DEVIATION) {
            apply(job, Status.QC_PASSED, "QC passed");
            orders.event(o, "QC", "Quality check passed for " + job.getProductName(), true);
        } else if (qc.getDecision() == QualityCheck.Decision.REFUND) {
            apply(job, Status.FAILED, "QC failed: " + r.defectCode());
        } else {
            if (r.defectCode() == null || r.defectCode().isBlank())
                throw ApiException.badRequest("DEFECT_REQUIRED", "Defect reason is required for a failed QC");
            job.setStatus(Status.REPRINT_REQUIRED);
            job.setSuperseded(true);
            job.setLastNote("QC failed (" + r.defectCode() + ") - reprint ordered");
            OrderItem item = o.getItems().stream().filter(i -> i.getId().equals(job.getOrderItemId())).findFirst().orElseThrow();
            Partner partner = job.getPartnerId() == null ? null : partners.findById(job.getPartnerId()).orElse(null);
            createAndSubmit(o, item, partner, job.getId());
            orders.event(o, "QC", "We're reprinting " + job.getProductName() + " to meet our quality standards.", true);
        }
        return qc;
    }

    private void checkOrderPacked(Order o) {
        List<ProductionJob> active = jobs.findByOrderIdOrderByCreatedAtAsc(o.getId()).stream()
                .filter(j -> !j.isSuperseded() && j.getStatus() != Status.CANCELLED).toList();
        boolean allPacked = !active.isEmpty() && active.stream().allMatch(j -> j.getStatus() == Status.PACKED)
                && active.size() >= o.getItems().size();
        if (allPacked && (o.getStatus() == OrderStatus.IN_PRODUCTION || o.getStatus() == OrderStatus.ON_HOLD)) {
            orders.transition(o, OrderStatus.READY_TO_SHIP, null);
            outbox.publish("Order", o.getId(), "ORDER_PACKED", Map.of("orderId", o.getId().toString()));
        }
    }

    @Transactional
    public void markDispatched(UUID orderId) {
        jobs.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .filter(j -> !j.isSuperseded() && j.getStatus() == Status.PACKED)
                .forEach(j -> {
                    j.setStatus(Status.DISPATCHED);
                    j.setCompletedAt(Instant.now());
                });
    }

    @Transactional
    public void cancelForOrder(UUID orderId) {
        jobs.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .filter(j -> !j.isSuperseded() && j.getStatus().canMoveTo(Status.CANCELLED))
                .forEach(j -> j.setStatus(Status.CANCELLED));
    }

    /** Print partners may access only jobs assigned to their partner account (SRS 4). */
    public ProductionJob accessible(UUID jobId) {
        ProductionJob job = jobs.findById(jobId).orElseThrow(() -> ApiException.notFound("Job"));
        AuthPrincipal p = CurrentUser.require();
        boolean ops = p.has(Role.ADMIN) || p.has(Role.PRODUCTION_MANAGER) || p.has(Role.QC_OPERATOR) || p.has(Role.ARTWORK_OPERATOR);
        if (!ops) {
            UUID partnerId = partnerIdOf(p);
            if (partnerId == null || !partnerId.equals(job.getPartnerId())) throw ApiException.notFound("Job");
        }
        return job;
    }

    private final com.sharkbuz.identity.domain.IdentityRepositories.UserRepository users;

    public UUID partnerIdOf(AuthPrincipal p) {
        if (!p.has(Role.PRINT_PARTNER)) return null;
        return users.findById(p.id()).map(com.sharkbuz.identity.domain.User::getPartnerId).orElse(null);
    }

    public List<QualityCheck> qcHistory(UUID jobId) {
        return qcs.findByProductionJobIdOrderByCreatedAtDesc(jobId);
    }
}
