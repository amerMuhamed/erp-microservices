package com.erp.inventory_service.config;

import com.erp.inventory_service.event.GoodsReceiptCreatedEvent;
import com.erp.inventory_service.event.ProductCreatedEvent;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class RabbitConfig {

    public static final String EVENTS_EXCHANGE = "erp.events";
    public static final String DEAD_LETTER_EXCHANGE = "erp.events.dlx";

    public static final String PRODUCT_CREATED_QUEUE = "inventory.product-created";
    public static final String PRODUCT_CREATED_ROUTING_KEY = "product.created";
    public static final String PRODUCT_CREATED_DLQ = "inventory.product-created.dlq";
    public static final String PRODUCT_CREATED_DLQ_ROUTING_KEY = "inventory.product-created.dlq";

    public static final String GOODS_RECEIPT_CREATED_QUEUE = "inventory.goods-receipt-created";
    public static final String GOODS_RECEIPT_CREATED_ROUTING_KEY = "goods-receipt.created";
    public static final String GOODS_RECEIPT_CREATED_DLQ = "inventory.goods-receipt-created.dlq";
    public static final String GOODS_RECEIPT_CREATED_DLQ_ROUTING_KEY =
            "inventory.goods-receipt-created.dlq";

    @Bean
    public Declarables inventoryEventsTopology() {
        TopicExchange events = new TopicExchange(EVENTS_EXCHANGE, true, false);
        TopicExchange deadLetter = new TopicExchange(DEAD_LETTER_EXCHANGE, true, false);

        Queue productCreatedQueue = QueueBuilder.durable(PRODUCT_CREATED_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(PRODUCT_CREATED_DLQ_ROUTING_KEY)
                .build();
        Queue productCreatedDlq = QueueBuilder.durable(PRODUCT_CREATED_DLQ).build();

        Queue goodsReceiptCreatedQueue = QueueBuilder.durable(GOODS_RECEIPT_CREATED_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(GOODS_RECEIPT_CREATED_DLQ_ROUTING_KEY)
                .build();
        Queue goodsReceiptCreatedDlq = QueueBuilder.durable(GOODS_RECEIPT_CREATED_DLQ).build();

        return new Declarables(
                events,
                deadLetter,
                productCreatedQueue,
                productCreatedDlq,
                goodsReceiptCreatedQueue,
                goodsReceiptCreatedDlq,
                BindingBuilder.bind(productCreatedQueue)
                        .to(events)
                        .with(PRODUCT_CREATED_ROUTING_KEY),
                BindingBuilder.bind(productCreatedDlq)
                        .to(deadLetter)
                        .with(PRODUCT_CREATED_DLQ_ROUTING_KEY),
                BindingBuilder.bind(goodsReceiptCreatedQueue)
                        .to(events)
                        .with(GOODS_RECEIPT_CREATED_ROUTING_KEY),
                BindingBuilder.bind(goodsReceiptCreatedDlq)
                        .to(deadLetter)
                        .with(GOODS_RECEIPT_CREATED_DLQ_ROUTING_KEY)
        );
    }

    @Bean
    public MessageConverter jsonMessageConverter(JsonMapper jsonMapper) {
        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter(jsonMapper);
        converter.getJavaTypeMapper().addTrustedPackages(
                ProductCreatedEvent.class.getPackageName(),
                "com.erp.product_service.event",
                GoodsReceiptCreatedEvent.class.getPackageName(),
                "com.erp.procurement_service.event"
        );
        // Producer and consumer event classes use different packages, so deserialize using the listener's parameter type.
        converter.setAlwaysConvertToInferredType(true);
        return converter;
    }
}
