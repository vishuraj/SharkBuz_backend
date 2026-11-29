package com.sharkbuz.design.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable snapshot of the editable design document (FR-DES-05).
 * Cart items and orders reference a version; later edits always create a new version.
 */
@Entity
@Table(name = "design_versions",
        uniqueConstraints = @UniqueConstraint(name = "uk_design_version_no", columnNames = {"designId", "versionNo"}))
@Getter
@Setter
public class DesignVersion {
    public enum ValidationStatus { VALID, WARNINGS, INVALID }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID designId;
    private int versionNo;
    @Column(columnDefinition = "TEXT", nullable = false)
    private String canvasJson;
    /** Product option selections (colour, size...) at the time of saving. */
    @Column(columnDefinition = "TEXT")
    private String selectionsJson;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private ValidationStatus validationStatus;
    @Column(columnDefinition = "TEXT")
    private String validationJson;
    private UUID previewAssetId;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public interface Repo extends JpaRepository<DesignVersion, UUID> {
        List<DesignVersion> findByDesignIdOrderByVersionNoDesc(UUID designId);

        Optional<DesignVersion> findTopByDesignIdOrderByVersionNoDesc(UUID designId);
    }
}
