package com.erp.inventory_service.event;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GoodsReceiptCreatedEventConversionTests {

    private final JacksonJsonMessageConverter converter = converter();

    @Test
    void deserializesUsingConsumerTypeEvenWhenProducerTypeHeaderDiffers() {
        UUID eventId = UUID.randomUUID();
        String json = """
                {
                  "eventId": "%s",
                  "goodsReceiptId": 10,
                  "purchaseOrderId": 20,
                  "organizationId": 30,
                  "eventType": "GOODS_RECEIPT_CREATED",
                  "receivedAt": "2026-12-11T10:15:30Z",
                  "items": [
                    {"productId": 42, "receivedQuantity": 30}
                  ]
                }
                """.formatted(eventId);

        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setHeader(
                "__TypeId__",
                "com.erp.procurement_service.event.GoodsReceiptCreatedEvent"
        );
        properties.setInferredArgumentType(GoodsReceiptCreatedEvent.class);
        Message message = new Message(json.getBytes(StandardCharsets.UTF_8), properties);

        Object converted = converter.fromMessage(message, GoodsReceiptCreatedEvent.class);

        assertThat(converted).isEqualTo(new GoodsReceiptCreatedEvent(
                eventId,
                10L,
                20L,
                30L,
                "GOODS_RECEIPT_CREATED",
                Instant.parse("2026-12-11T10:15:30Z"),
                List.of(new GoodsReceiptCreatedEvent.Item(42L, 30))
        ));
    }

    private static JacksonJsonMessageConverter converter() {
        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter();
        converter.getJavaTypeMapper().addTrustedPackages(
                GoodsReceiptCreatedEvent.class.getPackageName(),
                "com.erp.procurement_service.event"
        );
        converter.setAlwaysConvertToInferredType(true);
        return converter;
    }
}
