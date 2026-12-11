package com.erp.inventory_service.messaging;

import com.erp.inventory_service.config.RabbitConfig;
import com.erp.inventory_service.event.GoodsReceiptCreatedEvent;
import com.erp.inventory_service.service.InventoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class GoodsReceiptCreatedListener {

    private static final Logger log = LoggerFactory.getLogger(GoodsReceiptCreatedListener.class);

    private final InventoryService inventoryService;

    public GoodsReceiptCreatedListener(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @RabbitListener(queues = RabbitConfig.GOODS_RECEIPT_CREATED_QUEUE)
    public void onGoodsReceiptCreated(GoodsReceiptCreatedEvent event) {
        validate(event);

        log.info(
                "Received event {} for goods receipt {} and purchase order {}",
                event.eventId(),
                event.goodsReceiptId(),
                event.purchaseOrderId()
        );

        inventoryService.applyGoodsReceipt(event);
    }

    private static void validate(GoodsReceiptCreatedEvent event) {
        if (event == null
                || event.eventId() == null
                || event.goodsReceiptId() == null
                || event.purchaseOrderId() == null
                || event.organizationId() == null
                || event.eventType() == null
                || event.receivedAt() == null
                || event.items() == null
                || event.items().isEmpty()) {
            throw new IllegalArgumentException("Malformed goods-receipt-created event: " + event);
        }

        for (GoodsReceiptCreatedEvent.Item item : event.items()) {
            if (item == null
                    || item.productId() == null
                    || item.productId() <= 0
                    || item.receivedQuantity() == null
                    || item.receivedQuantity() <= 0) {
                throw new IllegalArgumentException(
                        "Malformed goods-receipt-created event item: " + item
                );
            }
        }
    }
}
