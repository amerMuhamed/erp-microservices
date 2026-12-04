package com.erp.procurement_service;

import com.erp.procurement_service.client.ReferenceDataClient;
import com.erp.procurement_service.exception.ReferenceNotFoundException;
import com.erp.procurement_service.repository.DocumentSequenceRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Year;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PurchaseOrderApiIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DocumentSequenceRepository documentSequenceRepository;

    @MockitoBean
    private ReferenceDataClient referenceDataClient;

    @BeforeEach
    void clearDocumentSequences() {
        documentSequenceRepository.deleteAllInBatch();
    }

    @Test
    void createCalculatesTotalFromItemsAndStartsInDraftWithoutOrderNumber() throws Exception {
        CreatedOrder order = createOrder(10, "1500.00", 2, "250.50");

        MvcResult result = mockMvc.perform(get("/api/purchase-orders/{id}", order.id()))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(order.id()).isPositive();
        assertThat(text(result, "$.status")).isEqualTo("DRAFT");
        assertThat((Object) JsonPath.read(body(result), "$.orderNumber")).isNull();
        assertThat(decimal(result, "$.totalAmount")).isEqualByComparingTo("15501.00");
        assertThat(((Number) JsonPath.read(body(result), "$.items.length()")).intValue()).isEqualTo(2);
        assertThat(((Number) JsonPath.read(body(result), "$.items[0].remainingQuantity")).intValue())
                .isEqualTo(10);
    }

    @Test
    void draftItemsCanBeAddedUpdatedAndRemovedAndTotalIsRecalculated() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/purchase-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderRequest(null)))
                .andExpect(status().isCreated())
                .andReturn();
        long orderId = id(created, "$.id");

        MvcResult added = mockMvc.perform(post("/api/purchase-orders/{id}/items", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemRequest(101L, 3, "100.00")))
                .andExpect(status().isOk())
                .andReturn();

        long itemId = id(added, "$.items[0].id");
        assertThat(decimal(added, "$.totalAmount")).isEqualByComparingTo("300.00");

        MvcResult updated = mockMvc.perform(put("/api/purchase-orders/{id}/items/{itemId}", orderId, itemId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":5,"unitPrice":120.00}
                                """))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(decimal(updated, "$.totalAmount")).isEqualByComparingTo("600.00");

        MvcResult removed = mockMvc.perform(delete("/api/purchase-orders/{id}/items/{itemId}", orderId, itemId))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(decimal(removed, "$.totalAmount")).isEqualByComparingTo("0.00");
        assertThat((Integer) JsonPath.read(body(removed), "$.items.length()")).isZero();
    }

    @Test
    void itemsCannotBeModifiedAfterApproval() throws Exception {
        CreatedOrder order = createApprovedOrder(5);

        mockMvc.perform(post("/api/purchase-orders/{id}/items", order.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemRequest(102L, 1, "10.00")))
                .andExpect(status().isConflict());

        mockMvc.perform(put("/api/purchase-orders/{id}/items/{itemId}", order.id(), order.itemId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":10,"unitPrice":1.00}
                                """))
                .andExpect(status().isConflict());

        mockMvc.perform(delete("/api/purchase-orders/{id}/items/{itemId}", order.id(), order.itemId()))
                .andExpect(status().isConflict());
    }

    @Test
    void invalidStatusTransitionsAreRejected() throws Exception {
        CreatedOrder order = createOrder(5, "10.00");

        mockMvc.perform(post("/api/purchase-orders/{id}/approve", order.id()))
                .andExpect(status().isConflict());

        String expectedOrderNumber = "PO-" + Year.now().getValue() + "-000001";
        mockMvc.perform(post("/api/purchase-orders/{id}/submit", order.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.orderNumber").value(expectedOrderNumber));

        mockMvc.perform(post("/api/purchase-orders/{id}/submit", order.id()))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/purchase-orders/{id}/reject", order.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        mockMvc.perform(post("/api/purchase-orders/{id}/approve", order.id()))
                .andExpect(status().isConflict());
    }

    @Test
    void partialAndFullReceivingUpdateStatusAndRemainingQuantity() throws Exception {
        CreatedOrder order = createApprovedOrder(50);

        MvcResult firstReceipt = mockMvc.perform(post("/api/goods-receipts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiptRequest("GR-1-" + UUID.randomUUID(), order.id(), order.itemId(), 30)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].receivedQuantity").value(30))
                .andReturn();

        assertThat(id(firstReceipt, "$.id")).isPositive();

        MvcResult afterPartial = mockMvc.perform(get("/api/purchase-orders/{id}", order.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.items[0].receivedQuantity").value(30))
                .andExpect(jsonPath("$.items[0].remainingQuantity").value(20))
                .andReturn();

        assertThat(decimal(afterPartial, "$.totalAmount")).isEqualByComparingTo("500.00");

        mockMvc.perform(post("/api/goods-receipts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiptRequest("GR-2-" + UUID.randomUUID(), order.id(), order.itemId(), 20)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/purchase-orders/{id}", order.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FULLY_RECEIVED"))
                .andExpect(jsonPath("$.items[0].receivedQuantity").value(50))
                .andExpect(jsonPath("$.items[0].remainingQuantity").value(0));

        mockMvc.perform(get("/api/purchase-orders/{id}/goods-receipts", order.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void receivingMoreThanRemainingIsRejected() throws Exception {
        CreatedOrder order = createApprovedOrder(50);

        mockMvc.perform(post("/api/goods-receipts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiptRequest("GR-OK-" + UUID.randomUUID(), order.id(), order.itemId(), 30)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/goods-receipts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiptRequest("GR-OVER-" + UUID.randomUUID(), order.id(), order.itemId(), 21)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("remaining 20")));

        mockMvc.perform(get("/api/purchase-orders/{id}", order.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].receivedQuantity").value(30))
                .andExpect(jsonPath("$.items[0].remainingQuantity").value(20));
    }

    @Test
    void receivingIsRejectedForDraftAndRejectedOrders() throws Exception {
        CreatedOrder draft = createOrder(10, "5.00");
        mockMvc.perform(post("/api/goods-receipts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiptRequest("GR-DRAFT-" + UUID.randomUUID(), draft.id(), draft.itemId(), 1)))
                .andExpect(status().isConflict());

        CreatedOrder rejected = createOrder(10, "5.00");
        mockMvc.perform(post("/api/purchase-orders/{id}/submit", rejected.id()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/purchase-orders/{id}/reject", rejected.id()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/goods-receipts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiptRequest("GR-REJECT-" + UUID.randomUUID(), rejected.id(), rejected.itemId(), 1)))
                .andExpect(status().isConflict());
    }

    @Test
    void duplicateReceiptLinesForTheSameOrderItemAreRejected() throws Exception {
        CreatedOrder order = createApprovedOrder(20);

        mockMvc.perform(post("/api/goods-receipts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "receiptNumber":"GR-DUP-%s",
                                  "purchaseOrderId":%d,
                                  "items":[
                                    {"purchaseOrderItemId":%d,"receivedQuantity":1},
                                    {"purchaseOrderItemId":%d,"receivedQuantity":1}
                                  ]
                                }
                                """.formatted(UUID.randomUUID(), order.id(), order.itemId(), order.itemId())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void paginationReturnsMetadata() throws Exception {
        createOrder(1, "1.00");
        createOrder(1, "1.00");

        mockMvc.perform(get("/api/purchase-orders")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.totalPages").value(greaterThanOrEqualTo(2)));
    }

    @Test
    void missingSupplierReferenceReturnsNotFound() throws Exception {
        willThrow(new ReferenceNotFoundException("Supplier", 99L))
                .given(referenceDataClient).validateSupplier(99L, 1L);

        mockMvc.perform(post("/api/purchase-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":1,"supplierId":99}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("Supplier not found")));
    }

    private CreatedOrder createApprovedOrder(int quantity) throws Exception {
        CreatedOrder order = createOrder(quantity, "10.00");
        mockMvc.perform(post("/api/purchase-orders/{id}/submit", order.id()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/purchase-orders/{id}/approve", order.id()))
                .andExpect(status().isOk());
        return order;
    }

    private CreatedOrder createOrder(int quantity, String unitPrice) throws Exception {
        return createOrder(quantity, unitPrice, 0, "0.00");
    }

    private CreatedOrder createOrder(
            int firstQuantity,
            String firstUnitPrice,
            int secondQuantity,
            String secondUnitPrice
    ) throws Exception {
        StringBuilder items = new StringBuilder(itemRequest(101L, firstQuantity, firstUnitPrice));
        if (secondQuantity > 0) {
            items.append(",").append(itemRequest(102L, secondQuantity, secondUnitPrice));
        }

        MvcResult result = mockMvc.perform(post("/api/purchase-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderRequest(items.toString())))
                .andExpect(status().isCreated())
                .andReturn();

        return new CreatedOrder(
                id(result, "$.id"),
                id(result, "$.items[0].id")
        );
    }

    private static String orderRequest(String items) {
        String itemArray = items == null ? "" : ",\"items\":[" + items + "]";
        return """
                {
                  "organizationId":1,
                  "supplierId":2%s
                }
                """.formatted(itemArray);
    }

    private static String itemRequest(long productId, int quantity, String unitPrice) {
        return """
                {"productId":%d,"quantity":%d,"unitPrice":%s}
                """.formatted(productId, quantity, unitPrice);
    }

    private static String receiptRequest(
            String receiptNumber,
            long purchaseOrderId,
            long purchaseOrderItemId,
            int receivedQuantity
    ) {
        return """
                {
                  "receiptNumber":"%s",
                  "purchaseOrderId":%d,
                  "items":[{"purchaseOrderItemId":%d,"receivedQuantity":%d}]
                }
                """.formatted(receiptNumber, purchaseOrderId, purchaseOrderItemId, receivedQuantity);
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString();
    }

    private static long id(MvcResult result, String path) {
        return ((Number) JsonPath.read(bodyUnchecked(result), path)).longValue();
    }

    private static String text(MvcResult result, String path) {
        return JsonPath.read(bodyUnchecked(result), path);
    }

    private static BigDecimal decimal(MvcResult result, String path) {
        return new BigDecimal(JsonPath.read(bodyUnchecked(result), path).toString());
    }

    private static String bodyUnchecked(MvcResult result) {
        try {
            return result.getResponse().getContentAsString();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private record CreatedOrder(long id, long itemId) {
    }
}
