package com.erp.procurement_service.messaging;

import com.erp.procurement_service.config.RabbitConfig;
import com.erp.procurement_service.entity.OutboxEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class GoodsReceiptOutboxEventPublisherTests {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Test
    void publishesStoredPayloadWithGoodsReceiptRoutingAndStableEventId() {
        String eventId = UUID.randomUUID().toString();
        String payload = """
                {"eventId":"%s","goodsReceiptId":7,"purchaseOrderId":3,"organizationId":1,
                 "eventType":"GOODS_RECEIPT_CREATED","receivedAt":"2026-12-11T10:15:30Z",
                 "items":[{"productId":101,"receivedQuantity":30}]}
                """.formatted(eventId).trim();
        OutboxEvent outboxEvent = new OutboxEvent(
                eventId,
                "GOODS_RECEIPT_CREATED",
                7L,
                payload
        );

        OutboxEventPublisher publisher = new OutboxEventPublisher(rabbitTemplate);
        CorrelationData correlationData = publisher.publish(outboxEvent);

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(rabbitTemplate).send(
                eq(RabbitConfig.EVENTS_EXCHANGE),
                eq(RabbitConfig.GOODS_RECEIPT_CREATED_ROUTING_KEY),
                messageCaptor.capture(),
                any(CorrelationData.class)
        );

        Message message = messageCaptor.getValue();
        MessageProperties properties = message.getMessageProperties();
        assertThat(properties.getContentType()).isEqualTo(MessageProperties.CONTENT_TYPE_JSON);
        assertThat(properties.getContentEncoding()).isEqualTo(StandardCharsets.UTF_8.name());
        assertThat(properties.getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(properties.getMessageId()).isEqualTo(eventId);
        assertThat(properties.getType()).isEqualTo("GOODS_RECEIPT_CREATED");
        assertThat((String) properties.getHeader("__TypeId__"))
                .isEqualTo("com.erp.procurement_service.event.GoodsReceiptCreatedEvent");
        assertThat(new String(message.getBody(), StandardCharsets.UTF_8)).isEqualTo(payload);
        assertThat(correlationData.getId()).isEqualTo(eventId);
    }
}
