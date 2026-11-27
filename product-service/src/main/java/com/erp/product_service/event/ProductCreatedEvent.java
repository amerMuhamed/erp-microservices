package com.erp.product_service.event;

import java.time.Instant;
import java.util.UUID;

public record ProductCreatedEvent(
        UUID eventId,
        Long productId,
        String eventType,
        Instant occurredAt
) {

    public static final String EVENT_TYPE = "PRODUCT_CREATED";

    public static ProductCreatedEvent of(Long productId) {
        return new ProductCreatedEvent(UUID.randomUUID(), productId, EVENT_TYPE, Instant.now());
    }
}
