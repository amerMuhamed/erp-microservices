package com.erp.product_service.service;

import com.erp.product_service.dto.ProductRequest;
import com.erp.product_service.dto.ProductResponse;
import com.erp.product_service.entity.Product;
import com.erp.product_service.exception.DuplicateProductSkuException;
import com.erp.product_service.exception.ProductNotFoundException;
import com.erp.product_service.messaging.ProductEventPublisher;
import com.erp.product_service.repository.ProductRepository;
import com.erp.product_service.service.impl.ProductServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
    private ProductEventPublisher productEventPublisher;

    @InjectMocks
    private ProductServiceImpl productService;

    @Test
    void createPersistsProductAndPublishesEvent() {
        given(productRepository.existsBySku("SKU-001")).willReturn(false);
        given(productRepository.save(any(Product.class))).willAnswer(invocation -> {
            Product product = invocation.getArgument(0);
            product.setId(10L);
            return product;
        });

        ProductResponse response = productService.create(REQUEST);

        assertThat(response.id()).isEqualTo(10L);
        assertThat(response.name()).isEqualTo("Laptop");
        assertThat(response.sku()).isEqualTo("SKU-001");
        assertThat(response.price()).isEqualByComparingTo("1499.99");
        verify(productEventPublisher).publishProductCreated(10L);
    }

    @Test
    void createRejectsDuplicateSkuWithoutPublishing() {
        given(productRepository.existsBySku("SKU-001")).willReturn(true);

        assertThatThrownBy(() -> productService.create(REQUEST))
                .isInstanceOf(DuplicateProductSkuException.class);

        verify(productRepository, never()).save(any(Product.class));
        verifyNoInteractions(productEventPublisher);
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
