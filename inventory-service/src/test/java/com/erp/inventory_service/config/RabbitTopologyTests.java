package com.erp.inventory_service.config;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class RabbitTopologyTests {

    @Autowired
    private Declarables topology;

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
    void declaresDeadLetterQueueBinding() {
        Binding binding = topology.getDeclarablesByType(Binding.class).stream()
                .filter(candidate -> RabbitConfig.PRODUCT_CREATED_DLQ.equals(candidate.getDestination()))
                .findFirst()
                .orElseThrow();

        assertThat(binding.getExchange()).isEqualTo(RabbitConfig.DEAD_LETTER_EXCHANGE);
        assertThat(binding.getRoutingKey()).isEqualTo(RabbitConfig.PRODUCT_CREATED_DLQ_ROUTING_KEY);
    }

    @Test
    void declaresGoodsReceiptQueueWithDeadLetterRouting() {
        Queue queue = topology.getDeclarablesByType(Queue.class).stream()
                .filter(candidate -> RabbitConfig.GOODS_RECEIPT_CREATED_QUEUE.equals(candidate.getName()))
                .findFirst()
                .orElseThrow();

        assertThat(queue.isDurable()).isTrue();
        assertThat(queue.isAutoDelete()).isFalse();
        assertThat(queue.getArguments())
                .containsEntry("x-dead-letter-exchange", RabbitConfig.DEAD_LETTER_EXCHANGE)
                .containsEntry(
                        "x-dead-letter-routing-key",
                        RabbitConfig.GOODS_RECEIPT_CREATED_DLQ_ROUTING_KEY
                );
    }

    @Test
    void bindsGoodsReceiptQueueAndDeadLetterQueue() {
        Binding queueBinding = topology.getDeclarablesByType(Binding.class).stream()
                .filter(candidate ->
                        RabbitConfig.GOODS_RECEIPT_CREATED_QUEUE.equals(candidate.getDestination()))
                .findFirst()
                .orElseThrow();
        Binding dlqBinding = topology.getDeclarablesByType(Binding.class).stream()
                .filter(candidate ->
                        RabbitConfig.GOODS_RECEIPT_CREATED_DLQ.equals(candidate.getDestination()))
                .findFirst()
                .orElseThrow();

        assertThat(queueBinding.getExchange()).isEqualTo(RabbitConfig.EVENTS_EXCHANGE);
        assertThat(queueBinding.getRoutingKey())
                .isEqualTo(RabbitConfig.GOODS_RECEIPT_CREATED_ROUTING_KEY);
        assertThat(dlqBinding.getExchange()).isEqualTo(RabbitConfig.DEAD_LETTER_EXCHANGE);
        assertThat(dlqBinding.getRoutingKey())
                .isEqualTo(RabbitConfig.GOODS_RECEIPT_CREATED_DLQ_ROUTING_KEY);
    }
}
