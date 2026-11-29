package com.sharkbuz.shared.events;

import com.sharkbuz.shared.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OutboxService {

    @Repository
    public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {
        List<OutboxEvent> findByStatusAndNextAttemptAtBeforeOrderByCreatedAtAsc(OutboxEvent.Status status, Instant now, Pageable p);

        List<OutboxEvent> findByStatusOrderByCreatedAtDesc(OutboxEvent.Status status, Pageable p);

        long countByStatus(OutboxEvent.Status status);
    }

    private final OutboxRepository repo;

    /** Must be called inside the business transaction so event and state change commit atomically. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(String aggregateType, Object aggregateId, String eventType, Object payload) {
        OutboxEvent e = new OutboxEvent();
        e.setAggregateType(aggregateType);
        e.setAggregateId(aggregateId.toString());
        e.setEventType(eventType);
        e.setPayload(Json.write(payload));
        repo.save(e);
    }

    /** Dead-letter replay for authorised operators (SRS 8.7). */
    @Transactional
    public void replay(UUID id) {
        repo.findById(id).ifPresent(e -> {
            e.setStatus(OutboxEvent.Status.PENDING);
            e.setAttempts(0);
            e.setNextAttemptAt(Instant.now());
            e.setLastError(null);
        });
    }
}
