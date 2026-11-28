package com.erp.product_service.config;

import com.erp.product_service.event.ProductCreatedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.outbox.enabled=false")
class RabbitTopologyTests {

    @Autowired
    private TopicExchange eventsExchange;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private MessageConverter messageConverter;

    @Test
    void declaresOnlyTheSharedDurableTopicExchange() {
        assertThat(eventsExchange.getName()).isEqualTo(RabbitConfig.EVENTS_EXCHANGE);
        assertThat(eventsExchange.getType()).isEqualTo("topic");
        assertThat(eventsExchange.isDurable()).isTrue();
        assertThat(eventsExchange.isAutoDelete()).isFalse();
        assertThat(eventsExchange.isInternal()).isFalse();
    }

    @Test
    void doesNotOwnConsumerQueuesBindingsOrDeadLetterInfrastructure() {
        assertThat(applicationContext.getBeansOfType(Queue.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(Binding.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(Declarables.class)).isEmpty();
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
