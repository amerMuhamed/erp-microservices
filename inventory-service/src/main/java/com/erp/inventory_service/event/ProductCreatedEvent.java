package com.erp.inventory_service.event;

import java.time.Instant;
import java.util.UUID;

public record ProductCreatedEvent(
        UUID eventId,
        Long productId,
        String eventType,
        Instant occurredAt
) {
}
