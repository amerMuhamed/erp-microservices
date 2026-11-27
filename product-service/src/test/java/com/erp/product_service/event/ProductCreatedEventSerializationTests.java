package com.erp.product_service.event;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ProductCreatedEventSerializationTests {

    private final JacksonJsonMessageConverter converter = converter();

    @Test
    void roundTripsEventAsJson() {
        ProductCreatedEvent event = ProductCreatedEvent.of(42L);

        Message message = converter.toMessage(event, new MessageProperties());

        assertThat(message.getMessageProperties().getContentType())
                .isEqualTo(MessageProperties.CONTENT_TYPE_JSON);
        String json = new String(message.getBody(), StandardCharsets.UTF_8);
        assertThat(json).contains(
                "\"eventId\"",
                "\"productId\"",
                "\"eventType\"",
                "\"occurredAt\""
        );
        assertThat(converter.fromMessage(message, ProductCreatedEvent.class)).isEqualTo(event);
    }

    private static JacksonJsonMessageConverter converter() {
        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter();
        converter.getJavaTypeMapper().addTrustedPackages(ProductCreatedEvent.class.getPackageName());
        return converter;
    }
}
