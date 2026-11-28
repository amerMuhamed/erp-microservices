package com.erp.product_service.service;

import com.erp.product_service.dto.ProductRequest;
import com.erp.product_service.entity.OutboxEvent;
import com.erp.product_service.repository.OutboxEventRepository;
import com.erp.product_service.repository.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

@SpringBootTest(properties = "app.outbox.enabled=false")
class OutboxPersistenceRollbackTests {

    private static final String SKU = "ROLLBACK-OUTBOX";

    @Autowired
    private ProductService productService;

    @Autowired
    private ProductRepository productRepository;

    @MockitoBean
    private OutboxEventRepository outboxEventRepository;

    @AfterEach
    void cleanUp() {
        productRepository.findBySku(SKU).ifPresent(productRepository::delete);
    }

    @Test
    void productCreationRollsBackWhenOutboxCannotBeSaved() {
        given(outboxEventRepository.save(any(OutboxEvent.class)))
                .willThrow(new DataIntegrityViolationException("outbox insert failed"));

        ProductRequest request = new ProductRequest("Rollback product", SKU, null, new BigDecimal("5.00"));

        assertThatThrownBy(() -> productService.create(request))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(productRepository.findBySku(SKU)).isEmpty();
    }
}
