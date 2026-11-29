package com.sharkbuz.shared.audit;

import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Audit trail for price, product, order, refund and permission changes (FR-ADM-03). */
@Service
@RequiredArgsConstructor
public class AuditService {

    @Repository
    public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {
        Page<AuditLog> findAllByOrderByCreatedAtDesc(Pageable pageable);

        Page<AuditLog> findByEntityTypeOrderByCreatedAtDesc(String entityType, Pageable pageable);
    }

    private final AuditLogRepository repo;

    public void record(String action, String entityType, Object entityId, Object before, Object after) {
        AuditLog log = new AuditLog();
        CurrentUser.get().ifPresent(p -> {
            log.setActorId(p.id());
            log.setActorEmail(p.email());
        });
        log.setAction(action);
        log.setEntityType(entityType);
        log.setEntityId(entityId == null ? null : entityId.toString());
        log.setBeforeJson(before instanceof String s ? s : Json.write(before));
        log.setAfterJson(after instanceof String s ? s : Json.write(after));
        repo.save(log);
    }

    public Page<AuditLog> list(String entityType, Pageable pageable) {
        return entityType == null || entityType.isBlank()
                ? repo.findAllByOrderByCreatedAtDesc(pageable)
                : repo.findByEntityTypeOrderByCreatedAtDesc(entityType, pageable);
    }
}
