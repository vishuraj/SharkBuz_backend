package com.sharkbuz.shared.events;

import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class IdempotencyService {

    @Repository
    public interface IdempotencyRepository extends JpaRepository<IdempotencyRecord, UUID> {
        Optional<IdempotencyRecord> findByScopeAndIdempotencyKey(String scope, String key);
    }

    private final IdempotencyRepository repo;

    public Optional<IdempotencyRecord> find(String scope, String key) {
        return repo.findByScopeAndIdempotencyKey(scope, key);
    }

    public boolean seen(String scope, String key) {
        return find(scope, key).isPresent();
    }

    /** Records the key; the unique constraint makes concurrent duplicates fail fast. */
    public IdempotencyRecord remember(String scope, String key, String requestHash, String responseJson) {
        IdempotencyRecord r = new IdempotencyRecord();
        r.setScope(scope);
        r.setIdempotencyKey(key);
        r.setRequestHash(requestHash);
        r.setResponseJson(responseJson);
        r.setExpiresAt(Instant.now().plus(7, ChronoUnit.DAYS));
        return repo.saveAndFlush(r);
    }
}
