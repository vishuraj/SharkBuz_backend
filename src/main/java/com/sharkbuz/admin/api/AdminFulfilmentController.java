package com.sharkbuz.admin.api;

import com.sharkbuz.order.application.OrderQueryService.JobView;
import com.sharkbuz.production.application.ProductionService;
import com.sharkbuz.production.application.ProductionService.QcRequest;
import com.sharkbuz.production.domain.Partner;
import com.sharkbuz.production.domain.ProductionJob;
import com.sharkbuz.production.domain.QualityCheck;
import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.PageResponse;
import com.sharkbuz.shared.audit.AuditService;
import com.sharkbuz.shared.errors.ApiException;
import com.sharkbuz.shared.security.AuthPrincipal;
import com.sharkbuz.shared.security.CurrentUser;
import com.sharkbuz.shared.security.Role;
import com.sharkbuz.shipping.application.ShippingService;
import com.sharkbuz.shipping.domain.Shipment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Production board, QC, partners and shipments for operations users and print partners. */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminFulfilmentController {
    private final ProductionService production;
    private final ProductionJob.Repo jobs;
    private final Partner.Repo partners;
    private final ShippingService shipping;
    private final Shipment.Repo shipments;
    private final AuditService audit;

    public record AdvanceRequest(@NotNull ProductionJob.Status status, @Size(max = 400) String note) {
    }

    public record ShipmentAdvanceRequest(@NotNull Shipment.Status status, @Size(max = 120) String location,
                                         @Size(max = 300) String description) {
    }

    public record PartnerRequest(@NotBlank String name, @NotBlank String code, String partnerType, String contactEmail,
                                 String city, List<String> capabilities, Partner.Status status, boolean primaryPartner,
                                 boolean fallbackPartner, int dispatchSlaHours) {
    }

    public record ShipmentView(UUID id, String orderNumber, String provider, String awb, String service, String status,
                               int weightGrams, LocalDate expectedDelivery, Instant dispatchedAt, Instant deliveredAt,
                               Instant createdAt, List<String> next) {
        static ShipmentView of(Shipment s) {
            return new ShipmentView(s.getId(), s.getOrderNumber(), s.getProvider(), s.getAwb(), s.getService(),
                    s.getStatus().name(), s.getWeightGrams(), s.getExpectedDelivery(), s.getDispatchedAt(),
                    s.getDeliveredAt(), s.getCreatedAt(), s.getStatus().next().stream().map(Enum::name).toList());
        }
    }

    // ---------------------------------------------------------------- production jobs

    @GetMapping("/production/jobs")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','QC_OPERATOR','ARTWORK_OPERATOR','PRINT_PARTNER')")
    public PageResponse<JobView> jobs(@RequestParam(required = false) ProductionJob.Status status,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "100") int size) {
        AuthPrincipal p = CurrentUser.require();
        var pr = PageRequest.of(page, Math.min(size, 200));
        if (p.has(Role.PRINT_PARTNER) && !p.has(Role.ADMIN) && !p.has(Role.PRODUCTION_MANAGER)) {
            UUID partnerId = production.partnerIdOf(p);
            if (partnerId == null) throw ApiException.forbidden("No partner account linked");
            return PageResponse.of(jobs.findByPartnerIdAndSupersededFalseOrderByCreatedAtDesc(partnerId, pr), JobView::of);
        }
        var result = status == null ? jobs.findBySupersededFalseOrderByCreatedAtDesc(pr)
                : jobs.findBySupersededFalseAndStatusOrderByCreatedAtDesc(status, pr);
        return PageResponse.of(result, JobView::of);
    }

    @GetMapping("/production/jobs/{id}/package")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','QC_OPERATOR','ARTWORK_OPERATOR','PRINT_PARTNER')")
    public Map<String, Object> jobPackage(@PathVariable UUID id) {
        return Map.of("job", JobView.of(production.accessible(id)), "package", production.packageFor(id),
                "qc", production.qcHistory(id));
    }

    @PostMapping("/production/jobs/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','PRINT_PARTNER','QC_OPERATOR')")
    public JobView advance(@PathVariable UUID id, @Valid @RequestBody AdvanceRequest r) {
        return JobView.of(production.advance(id, r.status(), r.note()));
    }

    @PostMapping("/production/jobs/{id}/qc")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','QC_OPERATOR','PRINT_PARTNER')")
    public QualityCheck qc(@PathVariable UUID id, @RequestBody QcRequest r) {
        return production.recordQc(id, r);
    }

    // ---------------------------------------------------------------- partners

    @GetMapping("/partners")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','FINANCE_OPERATOR')")
    public List<Partner> partners() {
        return partners.findAllByOrderByNameAsc();
    }

    @PostMapping("/partners")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER')")
    @Transactional
    public Partner createPartner(@Valid @RequestBody PartnerRequest r) {
        return savePartner(new Partner(), r);
    }

    @PutMapping("/partners/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER')")
    @Transactional
    public Partner updatePartner(@PathVariable UUID id, @Valid @RequestBody PartnerRequest r) {
        return savePartner(partners.findById(id).orElseThrow(() -> ApiException.notFound("Partner")), r);
    }

    private Partner savePartner(Partner p, PartnerRequest r) {
        boolean isNew = p.getId() == null;
        p.setName(r.name());
        p.setCode(r.code().trim().toLowerCase());
        p.setPartnerType(r.partnerType() == null ? "POD" : r.partnerType());
        p.setContactEmail(r.contactEmail());
        p.setCity(r.city());
        p.setCapabilitiesJson(Json.write(r.capabilities() == null ? List.of() : r.capabilities()));
        p.setStatus(r.status() == null ? Partner.Status.ACTIVE : r.status());
        p.setPrimaryPartner(r.primaryPartner());
        p.setFallbackPartner(r.fallbackPartner());
        p.setDispatchSlaHours(r.dispatchSlaHours() <= 0 ? 72 : r.dispatchSlaHours());
        partners.save(p);
        audit.record(isNew ? "PARTNER_CREATED" : "PARTNER_UPDATED", "Partner", p.getId(), null, r);
        return p;
    }

    // ---------------------------------------------------------------- shipments

    @GetMapping("/shipments")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER','SUPPORT_AGENT')")
    public PageResponse<ShipmentView> shipments(@RequestParam(required = false) Shipment.Status status,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "50") int size) {
        var pr = PageRequest.of(page, Math.min(size, 200));
        return PageResponse.of(status == null ? shipments.findAllByOrderByCreatedAtDesc(pr)
                : shipments.findByStatusOrderByCreatedAtDesc(status, pr), ShipmentView::of);
    }

    @PostMapping("/shipments/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','PRODUCTION_MANAGER')")
    public ShipmentView advanceShipment(@PathVariable UUID id, @Valid @RequestBody ShipmentAdvanceRequest r) {
        return ShipmentView.of(shipping.advance(id, r.status(), r.location(), r.description()));
    }
}
