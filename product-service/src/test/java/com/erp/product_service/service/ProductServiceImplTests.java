package com.erp.product_service.service;

import com.erp.product_service.dto.ProductRequest;
import com.erp.product_service.dto.ProductResponse;
import com.erp.product_service.entity.OutboxEvent;
import com.erp.product_service.entity.OutboxStatus;
import com.erp.product_service.entity.Product;
import com.erp.product_service.event.OutboxEventCommittedEvent;
import com.erp.product_service.event.ProductCreatedEvent;
import com.erp.product_service.exception.DuplicateProductSkuException;
import com.erp.product_service.exception.ProductNotFoundException;
import com.erp.product_service.repository.OutboxEventRepository;
import com.erp.product_service.repository.ProductRepository;
import com.erp.product_service.service.impl.ProductServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ProductServiceImplTests {

    private static final ProductRequest REQUEST =
            new ProductRequest("Laptop", "SKU-001", "Business laptop", new BigDecimal("1499.99"));

    @Mock
    private ProductRepository productRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private ProductServiceImpl productService;

    @BeforeEach
    void setUp() {
        productService = new ProductServiceImpl(
                productRepository,
                outboxEventRepository,
                jsonMapper,
                applicationEventPublisher
        );
    }

    @Test
    void createPersistsProductAndPendingOutboxEvent() {
        given(productRepository.existsBySku("SKU-001")).willReturn(false);
        given(productRepository.save(any(Product.class))).willAnswer(invocation -> {
            Product product = invocation.getArgument(0);
            product.setId(10L);
            return product;
        });
        given(outboxEventRepository.save(any(OutboxEvent.class)))
                .willAnswer(invocation -> invocation.getArgument(0));

        ProductResponse response = productService.create(REQUEST);

        assertThat(response.id()).isEqualTo(10L);
        assertThat(response.name()).isEqualTo("Laptop");
        assertThat(response.sku()).isEqualTo("SKU-001");
        assertThat(response.price()).isEqualByComparingTo("1499.99");

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());
        OutboxEvent outboxEvent = captor.getValue();
        assertThat(outboxEvent.getEventId()).isNotBlank();
        assertThat(outboxEvent.getEventType()).isEqualTo(ProductCreatedEvent.EVENT_TYPE);
        assertThat(outboxEvent.getAggregateId()).isEqualTo(10L);
        assertThat(outboxEvent.getPayload())
                .contains(outboxEvent.getEventId())
                .contains("\"productId\":10")
                .contains("\"eventType\":\"PRODUCT_CREATED\"")
                .containsPattern("\"occurredAt\":\"\\d{4}-\\d{2}-\\d{2}T");
        assertThat(outboxEvent.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(outboxEvent.getAttempts()).isZero();
        assertThat(outboxEvent.getCreatedAt()).isNotNull();
        assertThat(outboxEvent.getPublishedAt()).isNull();
        assertThat(outboxEvent.getLockedUntil()).isNull();

        ArgumentCaptor<OutboxEventCommittedEvent> eventCaptor =
                ArgumentCaptor.forClass(OutboxEventCommittedEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().eventId()).isEqualTo(outboxEvent.getEventId());
    }

    @Test
    void createRejectsDuplicateSkuWithoutPersistingOutboxEvent() {
        given(productRepository.existsBySku("SKU-001")).willReturn(true);

        assertThatThrownBy(() -> productService.create(REQUEST))
                .isInstanceOf(DuplicateProductSkuException.class);

        verify(productRepository, never()).save(any(Product.class));
        verifyNoInteractions(outboxEventRepository, applicationEventPublisher);
    }

    @Test
    void updateRejectsDuplicateSkuOfAnotherProduct() {
        Product existing = new Product("Laptop", "SKU-001", null, new BigDecimal("10.00"));
        existing.setId(1L);
        given(productRepository.findById(1L)).willReturn(Optional.of(existing));
        given(productRepository.existsBySkuAndIdNot("SKU-001", 1L)).willReturn(true);

        assertThatThrownBy(() -> productService.update(1L, REQUEST))
                .isInstanceOf(DuplicateProductSkuException.class);

        verify(productRepository, never()).saveAndFlush(any(Product.class));
    }

    @Test
    void findMissingProductThrowsNotFoundException() {
        given(productRepository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> productService.findById(99L))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("99");
    }
}
