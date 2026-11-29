package com.sharkbuz.shared.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * Background worker: delivers outbox events to in-process handlers with exponential backoff + jitter,
 * moving exhausted events to DEAD (dead-letter) for operator replay.
 */
@Slf4j
@Component
public class OutboxProcessor {
    private static final int MAX_ATTEMPTS = 6;

    private final OutboxService.OutboxRepository repo;
    private final Map<String, List<OutboxHandler>> handlers;
    private final TransactionTemplate tx;

    public OutboxProcessor(OutboxService.OutboxRepository repo, List<OutboxHandler> handlerList,
                           PlatformTransactionManager tm) {
        this.repo = repo;
        this.handlers = handlerList.stream().collect(Collectors.groupingBy(OutboxHandler::eventType));
        this.tx = new TransactionTemplate(tm);
        log.info("Outbox handlers registered: {}", handlers.keySet());
    }

    @Scheduled(fixedDelayString = "${sharkbuz.outbox.poll-ms:2000}", initialDelay = 5000)
    public void poll() {
        List<OutboxEvent> due = repo.findByStatusAndNextAttemptAtBeforeOrderByCreatedAtAsc(
                OutboxEvent.Status.PENDING, Instant.now(), PageRequest.of(0, 50));
        for (OutboxEvent event : due) process(event);
    }

    private void process(OutboxEvent event) {
        try {
            tx.executeWithoutResult(s -> {
                for (OutboxHandler h : handlers.getOrDefault(event.getEventType(), List.of())) h.handle(event);
            });
            event.setStatus(OutboxEvent.Status.PUBLISHED);
            event.setPublishedAt(Instant.now());
        } catch (Exception ex) {
            int attempts = event.getAttempts() + 1;
            event.setAttempts(attempts);
            String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            event.setLastError(msg.length() > 990 ? msg.substring(0, 990) : msg);
            if (attempts >= MAX_ATTEMPTS) {
                event.setStatus(OutboxEvent.Status.DEAD);
                log.error("Outbox event {} {} moved to dead-letter: {}", event.getEventType(), event.getId(), msg);
            } else {
                long backoff = (long) Math.pow(2, attempts) * 1000 + ThreadLocalRandom.current().nextLong(500);
                event.setNextAttemptAt(Instant.now().plusMillis(backoff));
                log.warn("Outbox event {} failed (attempt {}), retrying: {}", event.getEventType(), attempts, msg);
            }
        }
        tx.executeWithoutResult(s -> repo.save(event));
    }

    public Map<String, Integer> handlerCounts() {
        return handlers.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().size()));
    }
}
