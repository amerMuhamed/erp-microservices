package com.erp.procurement_service.messaging;

import com.erp.procurement_service.config.RabbitConfig;
import com.erp.procurement_service.entity.OutboxEvent;
import com.erp.procurement_service.event.GoodsReceiptCreatedEvent;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class OutboxEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    public OutboxEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public CorrelationData publish(OutboxEvent event) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setMessageId(event.getEventId());
        properties.setType(event.getEventType());
        properties.setHeader("__TypeId__", GoodsReceiptCreatedEvent.class.getName());

        Message message = new Message(event.getPayload().getBytes(StandardCharsets.UTF_8), properties);
        CorrelationData correlationData = new CorrelationData(event.getEventId());
        rabbitTemplate.send(
                RabbitConfig.EVENTS_EXCHANGE,
                RabbitConfig.GOODS_RECEIPT_CREATED_ROUTING_KEY,
                message,
                correlationData
        );
        return correlationData;
    }
}
