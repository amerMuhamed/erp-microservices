package com.erp.inventory_service.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record GoodsReceiptCreatedEvent(
        UUID eventId,
        Long goodsReceiptId,
        Long purchaseOrderId,
        Long organizationId,
        String eventType,
        Instant receivedAt,
        List<Item> items
) {

    public record Item(Long productId, Integer receivedQuantity) {
    }
}
