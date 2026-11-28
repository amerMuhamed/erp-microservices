package com.erp.product_service.service.impl;

import com.erp.product_service.dto.ProductRequest;
import com.erp.product_service.dto.ProductResponse;
import com.erp.product_service.entity.OutboxEvent;
import com.erp.product_service.entity.Product;
import com.erp.product_service.event.OutboxEventCommittedEvent;
import com.erp.product_service.event.ProductCreatedEvent;
import com.erp.product_service.exception.DuplicateProductSkuException;
import com.erp.product_service.exception.ProductNotFoundException;
import com.erp.product_service.repository.OutboxEventRepository;
import com.erp.product_service.repository.ProductRepository;
import com.erp.product_service.service.ProductService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductServiceImpl implements ProductService {

    private final ProductRepository productRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final JsonMapper jsonMapper;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    @Transactional
    public ProductResponse create(ProductRequest request) {
        String sku = normalizeRequired(request.sku());
        if (productRepository.existsBySku(sku)) {
            throw new DuplicateProductSkuException(sku);
        }

        Product product = new Product(
                normalizeRequired(request.name()),
                sku,
                normalizeOptional(request.description()),
                request.price()
        );
        Product saved = productRepository.save(product);

        ProductCreatedEvent event = ProductCreatedEvent.of(saved.getId());
        String payload = jsonMapper.writeValueAsString(event);
        OutboxEvent outboxEvent = outboxEventRepository.save(new OutboxEvent(
                event.eventId().toString(),
                event.eventType(),
                event.productId(),
                payload
        ));
        applicationEventPublisher.publishEvent(new OutboxEventCommittedEvent(outboxEvent.getEventId()));

        return ProductResponse.from(saved);
    }

    @Override
    public List<ProductResponse> findAll() {
        return productRepository.findAllByOrderByIdAsc().stream()
                .map(ProductResponse::from)
                .toList();
    }

    @Override
    public ProductResponse findById(Long id) {
        return ProductResponse.from(getProductOrThrow(id));
    }

    @Override
    @Transactional
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = getProductOrThrow(id);
        String sku = normalizeRequired(request.sku());
        if (productRepository.existsBySkuAndIdNot(sku, id)) {
            throw new DuplicateProductSkuException(sku);
        }

        product.setName(normalizeRequired(request.name()));
        product.setSku(sku);
        product.setDescription(normalizeOptional(request.description()));
        product.setPrice(request.price());

        return ProductResponse.from(productRepository.saveAndFlush(product));
    }

    @Override
    @Transactional
    public void delete(Long id) {
        productRepository.delete(getProductOrThrow(id));
    }

    private Product getProductOrThrow(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
    }

    private static String normalizeRequired(String value) {
        return value == null ? null : value.trim();
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
