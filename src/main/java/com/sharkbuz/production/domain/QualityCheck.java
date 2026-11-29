package com.sharkbuz.production.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** QC inspection record (FR-FUL-04). */
@Entity
@Table(name = "quality_checks")
@Getter
@Setter
public class QualityCheck {
    public enum Result { PASS, FAIL }

    public enum Decision { NONE, REPRINT, REFUND, ACCEPT_WITH_DEVIATION }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID productionJobId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 6)
    private Result result;
    @Column(length = 40)
    private String defectCode;
    @Column(length = 1000)
    private String notes;
    @Column(columnDefinition = "TEXT")
    private String evidenceKeysJson;
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private Decision decision = Decision.NONE;
    private UUID checkedBy;
    @Column(length = 160)
    private String checkedByEmail;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public interface Repo extends JpaRepository<QualityCheck, UUID> {
        List<QualityCheck> findByProductionJobIdOrderByCreatedAtDesc(UUID jobId);
    }
}
