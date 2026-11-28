package com.erp.product_service;

import com.erp.product_service.entity.OutboxEvent;
import com.erp.product_service.entity.OutboxStatus;
import com.erp.product_service.entity.Product;
import com.erp.product_service.event.OutboxEventCommittedEvent;
import com.erp.product_service.repository.OutboxEventRepository;
import com.erp.product_service.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.outbox.enabled=false")
@AutoConfigureMockMvc
@Transactional
@RecordApplicationEvents
class ProductApiIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ApplicationEvents applicationEvents;

    @Test
    void createProductReturnsCreatedProductAndStoresPendingOutboxEvent() throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Laptop",
                                  "sku": "SKU-100",
                                  "description": "Business laptop",
                                  "price": 1499.99
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/api/products/")))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name").value("Laptop"))
                .andExpect(jsonPath("$.sku").value("SKU-100"))
                .andExpect(jsonPath("$.description").value("Business laptop"))
                .andExpect(jsonPath("$.price").value(1499.99))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists());

        Product product = productRepository.findBySku("SKU-100").orElseThrow();
        List<OutboxEvent> events = outboxEventRepository.findAll().stream()
                .filter(event -> product.getId().equals(event.getAggregateId()))
                .toList();

        assertThat(events).hasSize(1);
        OutboxEvent outboxEvent = events.getFirst();
        assertThat(outboxEvent.getEventType()).isEqualTo("PRODUCT_CREATED");
        assertThat(outboxEvent.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(outboxEvent.getAttempts()).isZero();
        assertThat(outboxEvent.getPublishedAt()).isNull();
        assertThat(outboxEvent.getPayload())
                .contains(outboxEvent.getEventId())
                .contains("\"productId\":" + product.getId());

        assertThat(applicationEvents.stream(OutboxEventCommittedEvent.class))
                .extracting(OutboxEventCommittedEvent::eventId)
                .containsExactly(outboxEvent.getEventId());
    }

    @Test
    void getProductByIdReturnsProduct() throws Exception {
        long id = createProduct("SKU-101", "Monitor");

        mockMvc.perform(get("/api/products/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.name").value("Monitor"))
                .andExpect(jsonPath("$.sku").value("SKU-101"));
    }

    @Test
    void findAllReturnsAllProducts() throws Exception {
        createProduct("SKU-102", "Keyboard");
        createProduct("SKU-103", "Mouse");

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.sku == 'SKU-102')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.sku == 'SKU-103')]").isNotEmpty());
    }

    @Test
    void putPerformsFullUpdateAndPreservesSkuUniqueness() throws Exception {
        long id = createProduct("SKU-104", "Old Name");

        mockMvc.perform(put("/api/products/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "New Name",
                                  "sku": "SKU-104-UPDATED",
                                  "description": "Updated description",
                                  "price": 25.50
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New Name"))
                .andExpect(jsonPath("$.sku").value("SKU-104-UPDATED"))
                .andExpect(jsonPath("$.description").value("Updated description"))
                .andExpect(jsonPath("$.price").value(25.50));
    }

    @Test
    void createRejectsDuplicateSku() throws Exception {
        createProduct("SKU-105", "First");

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Second",
                                  "sku": "SKU-105",
                                  "price": 10.00
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message", containsString("already exists")));
    }

    @Test
    void putRejectsDuplicateSkuOfAnotherProduct() throws Exception {
        createProduct("SKU-106", "First");
        long secondId = createProduct("SKU-107", "Second");

        mockMvc.perform(put("/api/products/{id}", secondId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Second",
                                  "sku": "SKU-106",
                                  "price": 10.00
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void getMissingProductReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/products/{id}", 999999L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message", containsString("Product not found")));
    }

    @Test
    void deleteProductRemovesIt() throws Exception {
        long id = createProduct("SKU-108", "To Delete");

        mockMvc.perform(delete("/api/products/{id}", id))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products/{id}", id))
                .andExpect(status().isNotFound());
    }

    @Test
    void createRejectsInvalidPayload() throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "",
                                  "sku": "",
                                  "price": -1
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.sku").exists())
                .andExpect(jsonPath("$.fieldErrors.price").exists());
    }

    private long createProduct(String sku, String name) throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "sku": "%s",
                                  "price": 9.99
                                }
                                """.formatted(name, sku)))
                .andExpect(status().isCreated());

        Product product = productRepository.findBySku(sku).orElseThrow();
        assertThat(product.getId()).isNotNull();
        return product.getId();
    }
}
