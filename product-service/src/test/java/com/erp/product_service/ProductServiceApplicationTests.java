package com.erp.product_service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.outbox.enabled=false")
class ProductServiceApplicationTests {

    @Test
    void contextLoads() {
    }
}
