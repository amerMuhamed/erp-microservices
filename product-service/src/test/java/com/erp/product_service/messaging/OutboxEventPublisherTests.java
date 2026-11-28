package com.erp.product_service.messaging;

import com.erp.product_service.config.RabbitConfig;
import com.erp.product_service.entity.OutboxEvent;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OutboxEventPublisherTests {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Test
    void publishesStoredPayloadWithStableEventIdAndConfirmCorrelation() {
        String eventId = UUID.randomUUID().toString();
        String payload = """
                {"eventId":"%s","productId":42,"eventType":"PRODUCT_CREATED","occurredAt":"2026-11-07T10:15:30Z"}
                """.formatted(eventId).trim();
        OutboxEvent outboxEvent = new OutboxEvent(eventId, "PRODUCT_CREATED", 42L, payload);

        OutboxEventPublisher publisher = new OutboxEventPublisher(rabbitTemplate);
        CorrelationData correlationData = publisher.publish(outboxEvent);

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        ArgumentCaptor<CorrelationData> correlationCaptor = ArgumentCaptor.forClass(CorrelationData.class);
        verify(rabbitTemplate).send(
                eq(RabbitConfig.EVENTS_EXCHANGE),
                eq(RabbitConfig.PRODUCT_CREATED_ROUTING_KEY),
                messageCaptor.capture(),
                correlationCaptor.capture()
        );

        Message message = messageCaptor.getValue();
        MessageProperties properties = message.getMessageProperties();
        assertThat(properties.getContentType()).isEqualTo(MessageProperties.CONTENT_TYPE_JSON);
        assertThat(properties.getContentEncoding()).isEqualTo(StandardCharsets.UTF_8.name());
        assertThat(properties.getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(properties.getMessageId()).isEqualTo(eventId);
        assertThat(properties.getType()).isEqualTo("PRODUCT_CREATED");
        assertThat((String) properties.getHeader("__TypeId__"))
                .isEqualTo("com.erp.product_service.event.ProductCreatedEvent");
        assertThat(new String(message.getBody(), StandardCharsets.UTF_8)).isEqualTo(payload);

        assertThat(correlationData.getId()).isEqualTo(eventId);
        assertThat(correlationCaptor.getValue().getId()).isEqualTo(eventId);
    }
}
