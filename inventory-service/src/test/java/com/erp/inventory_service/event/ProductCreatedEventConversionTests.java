package com.erp.inventory_service.event;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ProductCreatedEventConversionTests {

    private final JacksonJsonMessageConverter converter = converter();

    @Test
    void deserializesUsingConsumerTypeEvenWhenProducerTypeHeaderDiffers() {
        UUID eventId = UUID.randomUUID();
        String json = """
                {
                  "eventId": "%s",
                  "productId": 42,
                  "eventType": "PRODUCT_CREATED",
                  "occurredAt": "2026-11-07T10:15:30Z"
                }
                """.formatted(eventId);

        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setHeader("__TypeId__", "com.erp.product_service.event.ProductCreatedEvent");
        properties.setInferredArgumentType(ProductCreatedEvent.class);
        Message message = new Message(json.getBytes(StandardCharsets.UTF_8), properties);

        Object converted = converter.fromMessage(message, ProductCreatedEvent.class);

        assertThat(converted).isEqualTo(new ProductCreatedEvent(
                eventId,
                42L,
                "PRODUCT_CREATED",
                Instant.parse("2026-11-07T10:15:30Z")
        ));
    }

    private static JacksonJsonMessageConverter converter() {
        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter();
        converter.getJavaTypeMapper().addTrustedPackages(
                ProductCreatedEvent.class.getPackageName(),
                "com.erp.product_service.event"
        );
        converter.setAlwaysConvertToInferredType(true);
        return converter;
    }
}
