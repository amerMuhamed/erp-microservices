package com.erp.product_service.config;

import com.erp.product_service.event.ProductCreatedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class RabbitTopologyTests {

    @Autowired
    private Declarables topology;

    @Autowired
    private MessageConverter messageConverter;

    @Test
    void declaresDurableQueueWithDeadLetterRouting() {
        Queue queue = topology.getDeclarablesByType(Queue.class).stream()
                .filter(candidate -> RabbitConfig.PRODUCT_CREATED_QUEUE.equals(candidate.getName()))
                .findFirst()
                .orElseThrow();

        assertThat(queue.isDurable()).isTrue();
        assertThat(queue.isAutoDelete()).isFalse();
        assertThat(queue.getArguments())
                .containsEntry("x-dead-letter-exchange", RabbitConfig.DEAD_LETTER_EXCHANGE)
                .containsEntry("x-dead-letter-routing-key", RabbitConfig.PRODUCT_CREATED_DLQ_ROUTING_KEY);
    }

    @Test
    void bindsQueueToTopicExchangeWithProductCreatedRoutingKey() {
        Binding binding = topology.getDeclarablesByType(Binding.class).stream()
                .filter(candidate -> RabbitConfig.PRODUCT_CREATED_QUEUE.equals(candidate.getDestination()))
                .findFirst()
                .orElseThrow();

        assertThat(binding.getExchange()).isEqualTo(RabbitConfig.EVENTS_EXCHANGE);
        assertThat(binding.getRoutingKey()).isEqualTo(RabbitConfig.PRODUCT_CREATED_ROUTING_KEY);
    }

    @Test
    void serializesEventTimestampsAsIsoStrings() {
        Message message = messageConverter.toMessage(
                ProductCreatedEvent.of(1L),
                new MessageProperties()
        );

        String json = new String(message.getBody(), StandardCharsets.UTF_8);
        assertThat(json).containsPattern("\"occurredAt\":\"\\d{4}-\\d{2}-\\d{2}T");
    }
}
