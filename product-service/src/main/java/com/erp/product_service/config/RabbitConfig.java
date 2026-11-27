package com.erp.product_service.config;

import com.erp.product_service.event.ProductCreatedEvent;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class RabbitConfig {

    public static final String EVENTS_EXCHANGE = "erp.events";
    public static final String PRODUCT_CREATED_ROUTING_KEY = "product.created";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public MessageConverter jsonMessageConverter(JsonMapper jsonMapper) {
        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter(jsonMapper);
        converter.getJavaTypeMapper().addTrustedPackages(ProductCreatedEvent.class.getPackageName());
        return converter;
    }
}
