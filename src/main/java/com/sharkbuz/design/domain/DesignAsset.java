package com.sharkbuz.design.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

/** Original upload, preview mockup or production export, stored separately (SRS 7.4). */
@Entity
@Table(name = "design_assets", indexes = @Index(name = "ix_assets_owner", columnList = "ownerId"))
@Getter
@Setter
public class DesignAsset {
    public enum Type { ARTWORK, PREVIEW, PRODUCTION }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID ownerId;
    @Column(nullable = false)
    private String objectKey;
    @Column(nullable = false, length = 60)
    private String mimeType;
    private long sizeBytes;
    @Column(length = 64)
    private String checksum;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type assetType;
    private Integer widthPx;
    private Integer heightPx;
    @Column(length = 200)
    private String originalName;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public boolean isVector() {
        return "image/svg+xml".equals(mimeType);
    }

    public interface Repo extends JpaRepository<DesignAsset, UUID> {
    }
}
