package com.sharkbuz.design.domain;

import com.sharkbuz.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Editable design workspace owned by a customer. Versions are immutable once referenced. */
@Entity
@Table(name = "designs", indexes = @Index(name = "ix_designs_user", columnList = "userId"))
@Getter
@Setter
public class Design extends BaseEntity {
    @Column(nullable = false)
    private UUID userId;
    @Column(nullable = false)
    private UUID productId;
    @Column(nullable = false, length = 120)
    private String name;
    private UUID currentVersionId;
    private UUID previewAssetId;
    private boolean archived;

    public interface Repo extends JpaRepository<Design, UUID> {
        List<Design> findByUserIdAndArchivedFalseOrderByUpdatedAtDesc(UUID userId);

        Optional<Design> findByIdAndUserId(UUID id, UUID userId);
    }
}
