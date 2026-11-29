package com.sharkbuz.shared.events;

/** Consumer of an outbox event type. Handlers must be idempotent: events may be delivered more than once. */
public interface OutboxHandler {
    String eventType();

    void handle(OutboxEvent event);
}
