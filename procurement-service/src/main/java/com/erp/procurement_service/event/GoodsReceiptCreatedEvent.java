package com.erp.procurement_service.event;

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

    public static final String EVENT_TYPE = "GOODS_RECEIPT_CREATED";

    public static GoodsReceiptCreatedEvent of(
            Long goodsReceiptId,
            Long purchaseOrderId,
            Long organizationId,
            Instant receivedAt,
            List<Item> items
    ) {
        return new GoodsReceiptCreatedEvent(
                UUID.randomUUID(),
                goodsReceiptId,
                purchaseOrderId,
                organizationId,
                EVENT_TYPE,
                receivedAt,
                List.copyOf(items)
        );
    }

    public record Item(Long productId, Integer receivedQuantity) {
    }
}
