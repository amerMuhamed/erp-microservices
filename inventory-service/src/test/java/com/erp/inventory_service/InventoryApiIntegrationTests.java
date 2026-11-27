package com.erp.inventory_service;

import com.erp.inventory_service.entity.Inventory;
import com.erp.inventory_service.repository.InventoryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
class InventoryApiIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Test
    void getInventoryByIdReturnsInventory() throws Exception {
        long id = createInventory(5001L);

        mockMvc.perform(get("/api/inventories/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.productId").value(5001))
                .andExpect(jsonPath("$.quantity").value(0))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists());
    }

    @Test
    void getInventoryByProductIdReturnsInventory() throws Exception {
        createInventory(5002L);

        mockMvc.perform(get("/api/inventories/product/{productId}", 5002L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(5002))
                .andExpect(jsonPath("$.quantity").value(0));
    }

    @Test
    void patchUpdatesQuantity() throws Exception {
        long id = createInventory(5003L);

        mockMvc.perform(patch("/api/inventories/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "quantity": 25
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantity").value(25));
    }

    @Test
    void patchRejectsNegativeQuantity() throws Exception {
        long id = createInventory(5004L);

        mockMvc.perform(patch("/api/inventories/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "quantity": -1
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.quantity").exists());
    }

    @Test
    void getMissingInventoryReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/inventories/{id}", 999999L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message", containsString("Inventory not found")));
    }

    @Test
    void getMissingInventoryByProductReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/inventories/product/{productId}", 999999L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message", containsString("Inventory not found")));
    }

    private long createInventory(Long productId) {
        return inventoryRepository.saveAndFlush(new Inventory(productId, 0)).getId();
    }
}
