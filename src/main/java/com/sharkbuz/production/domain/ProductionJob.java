package com.sharkbuz.production.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Entity
@Table(name = "production_jobs", indexes = {
        @Index(name = "ix_jobs_partner_status", columnList = "partnerId,status"),
        @Index(name = "ix_jobs_order", columnList = "orderId")})
@Getter
@Setter
public class ProductionJob extends BaseEntity {
    /** Production job state machine (SRS 8.6). */
    public enum Status {
        CREATED, SUBMITTED, ACKNOWLEDGED, QUEUED, PRINTING, QC_PENDING, QC_PASSED, PACKED, DISPATCHED,
        REJECTED, FAILED, REPRINT_REQUIRED, CANCELLED;

        private static final Map<Status, Set<Status>> ALLOWED = Map.ofEntries(
                Map.entry(CREATED, EnumSet.of(SUBMITTED, CANCELLED)),
                Map.entry(SUBMITTED, EnumSet.of(ACKNOWLEDGED, REJECTED, CANCELLED)),
                Map.entry(ACKNOWLEDGED, EnumSet.of(QUEUED, PRINTING, REJECTED, CANCELLED)),
                Map.entry(QUEUED, EnumSet.of(PRINTING, FAILED, CANCELLED)),
                Map.entry(PRINTING, EnumSet.of(QC_PENDING, FAILED)),
                Map.entry(QC_PENDING, EnumSet.of(QC_PASSED, REPRINT_REQUIRED, FAILED)),
                Map.entry(QC_PASSED, EnumSet.of(PACKED)),
                Map.entry(PACKED, EnumSet.of(DISPATCHED)),
                Map.entry(DISPATCHED, EnumSet.noneOf(Status.class)),
                Map.entry(REJECTED, EnumSet.noneOf(Status.class)),
                Map.entry(FAILED, EnumSet.of(REPRINT_REQUIRED)),
                Map.entry(REPRINT_REQUIRED, EnumSet.noneOf(Status.class)),
                Map.entry(CANCELLED, EnumSet.noneOf(Status.class)));

        public boolean canMoveTo(Status s) {
            return ALLOWED.getOrDefault(this, Set.of()).contains(s);
        }

        public Set<Status> next() {
            return ALLOWED.getOrDefault(this, Set.of());
        }
    }

    @Column(nullable = false)
    private UUID orderId;
    @Column(nullable = false, length = 24)
    private String orderNumber;
    @Column(nullable = false)
    private UUID orderItemId;
    private UUID partnerId;
    @Column(length = 120)
    private String partnerName;
    @Column(length = 60)
    private String externalJobRef;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.CREATED;
    @Column(length = 30)
    private String methodCode;
    @Column(length = 160)
    private String productName;
    @Column(length = 80)
    private String sku;
    private int quantity;
    /** Partner-specific production package (FR-FUL-02). */
    @Column(columnDefinition = "TEXT")
    private String assetManifestJson;
    private UUID reprintOf;
    /** True once replaced by a reprint/fallback job. */
    private boolean superseded;
    private LocalDate dueDate;
    private Instant submittedAt;
    private Instant acknowledgedAt;
    private Instant completedAt;
    @Column(length = 500)
    private String lastNote;

    public interface Repo extends JpaRepository<ProductionJob, UUID> {
        List<ProductionJob> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

        boolean existsByOrderItemIdAndSupersededFalse(UUID orderItemId);

        Optional<ProductionJob> findByExternalJobRef(String ref);

        Page<ProductionJob> findBySupersededFalseOrderByCreatedAtDesc(Pageable p);

        Page<ProductionJob> findBySupersededFalseAndStatusOrderByCreatedAtDesc(Status status, Pageable p);

        Page<ProductionJob> findByPartnerIdAndSupersededFalseOrderByCreatedAtDesc(UUID partnerId, Pageable p);

        long countByStatusInAndSupersededFalse(Collection<Status> statuses);
    }
}
