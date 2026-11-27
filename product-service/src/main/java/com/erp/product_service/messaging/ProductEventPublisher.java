package com.erp.product_service.messaging;

import com.erp.product_service.config.RabbitConfig;
import com.erp.product_service.event.ProductCreatedEvent;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
public class ProductEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    public ProductEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publishProductCreated(Long productId) {
        rabbitTemplate.convertAndSend(
                RabbitConfig.EVENTS_EXCHANGE,
                RabbitConfig.PRODUCT_CREATED_ROUTING_KEY,
                ProductCreatedEvent.of(productId)
        );
    }
}
