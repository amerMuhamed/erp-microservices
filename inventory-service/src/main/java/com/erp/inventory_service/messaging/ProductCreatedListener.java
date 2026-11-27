package com.erp.inventory_service.messaging;

import com.erp.inventory_service.config.RabbitConfig;
import com.erp.inventory_service.event.ProductCreatedEvent;
import com.erp.inventory_service.service.InventoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

@Component
public class ProductCreatedListener {

    private static final Logger log = LoggerFactory.getLogger(ProductCreatedListener.class);

    private final InventoryService inventoryService;

    public ProductCreatedListener(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @RabbitListener(queues = RabbitConfig.PRODUCT_CREATED_QUEUE)
    public void onProductCreated(ProductCreatedEvent event) {
        if (event.eventId() == null || event.productId() == null
                || event.eventType() == null || event.occurredAt() == null) {
            throw new IllegalArgumentException("Malformed product-created event: " + event);
        }

        log.info(
                "Received event {} of type {} for product {}",
                event.eventId(),
                event.eventType(),
                event.productId()
        );

        try {
            inventoryService.createForProduct(event.productId());
        } catch (DataIntegrityViolationException ex) {
            log.info(
                    "Inventory already exists for product {}; ignoring duplicate event {}",
                    event.productId(),
                    event.eventId()
            );
        }
    }
}
