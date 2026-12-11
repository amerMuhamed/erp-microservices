package com.erp.procurement_service.config;

import com.erp.procurement_service.event.GoodsReceiptCreatedEvent;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class RabbitConfig {

    public static final String EVENTS_EXCHANGE = "erp.events";
    public static final String GOODS_RECEIPT_CREATED_ROUTING_KEY = "goods-receipt.created";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public MessageConverter jsonMessageConverter(JsonMapper jsonMapper) {
        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter(jsonMapper);
        converter.getJavaTypeMapper().addTrustedPackages(
                GoodsReceiptCreatedEvent.class.getPackageName()
        );
        return converter;
    }
}
