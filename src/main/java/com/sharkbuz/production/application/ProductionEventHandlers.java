package com.sharkbuz.production.application;

import com.sharkbuz.shared.Json;
import com.sharkbuz.shared.events.OutboxEvent;
import com.sharkbuz.shared.events.OutboxHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/** Outbox consumers owned by the production module. */
public final class ProductionEventHandlers {
    private ProductionEventHandlers() {
    }

    private static UUID orderId(OutboxEvent e) {
        return UUID.fromString(String.valueOf(Json.read(e.getPayload(), Map.class).get("orderId")));
    }

    @Component
    @RequiredArgsConstructor
    public static class OrderReadyForProduction implements OutboxHandler {
        private final ProductionService production;

        @Override
        public String eventType() {
            return "ORDER_READY_FOR_PRODUCTION";
        }

        @Override
        public void handle(OutboxEvent event) {
            production.createJobsForOrder(orderId(event));
        }
    }

    @Component
    @RequiredArgsConstructor
    public static class ShipmentDispatched implements OutboxHandler {
        private final ProductionService production;

        @Override
        public String eventType() {
            return "SHIPMENT_DISPATCHED";
        }

        @Override
        public void handle(OutboxEvent event) {
            production.markDispatched(orderId(event));
        }
    }
}
