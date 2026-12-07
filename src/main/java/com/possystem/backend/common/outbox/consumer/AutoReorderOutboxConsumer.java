package com.possystem.backend.common.outbox.consumer;

import com.possystem.backend.common.outbox.event.DomainEventEnvelope;
import com.possystem.backend.common.outbox.event.PosEventType;
import com.possystem.backend.importorder.service.AutoReorderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Listens for stock deduction events (SALE / ADJUSTMENT) and triggers idempotent
 * auto-reorder draft creation when a product's effective stock drops to or below minStock.
 */
@Slf4j
@Order(5)
@Component
@RequiredArgsConstructor
public class AutoReorderOutboxConsumer implements PosEventConsumer {

    private final AutoReorderService autoReorderService;

    @Override
    public String consumerName() {
        return "AutoReorderOutboxConsumer";
    }

    @Override
    public boolean supports(String eventType) {
        return PosEventType.INVENTORY_UPDATED.equals(eventType);
    }

    @Override
    public void consume(DomainEventEnvelope envelope) {
        Map<String, Object> payload = envelope.getPayload() != null ? envelope.getPayload() : Map.of();
        String movementType = String.valueOf(payload.getOrDefault("movementType", ""));
        if ("IMPORT".equalsIgnoreCase(movementType)) {
            return;
        }
        String productId = String.valueOf(payload.getOrDefault("productId", envelope.getAggregateId()));
        if (productId == null || productId.isBlank() || "null".equalsIgnoreCase(productId)) {
            return;
        }
        autoReorderService.executeAutoReorderForProduct(productId);
    }
}
