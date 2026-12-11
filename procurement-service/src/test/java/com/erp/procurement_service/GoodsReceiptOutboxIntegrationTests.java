package com.erp.procurement_service;

import com.erp.procurement_service.client.ReferenceDataClient;
import com.erp.procurement_service.dto.GoodsReceiptItemRequest;
import com.erp.procurement_service.dto.GoodsReceiptRequest;
import com.erp.procurement_service.dto.GoodsReceiptResponse;
import com.erp.procurement_service.dto.PurchaseOrderCreateRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemRequest;
import com.erp.procurement_service.dto.PurchaseOrderResponse;
import com.erp.procurement_service.entity.OutboxEvent;
import com.erp.procurement_service.exception.OverReceiptException;
import com.erp.procurement_service.repository.OutboxEventRepository;
import com.erp.procurement_service.service.GoodsReceiptService;
import com.erp.procurement_service.service.PurchaseOrderService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GoodsReceiptOutboxIntegrationTests {

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private GoodsReceiptService goodsReceiptService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @MockitoBean
    private ReferenceDataClient referenceDataClient;

    @Test
    void successfulReceiptStoresOutboxEventWithReceivedQuantities() {
        ApprovedOrder order = createApprovedOrder(50);

        GoodsReceiptResponse receipt = receive(order, 30);

        OutboxEvent event = outboxFor(receipt.id());
        String payload = event.getPayload();

        assertThat(event.getEventType()).isEqualTo("GOODS_RECEIPT_CREATED");
        assertThat(event.getAggregateId()).isEqualTo(receipt.id());
        assertThat(event.getEventId()).isEqualTo(JsonPath.read(payload, "$.eventId"));
        assertThat(((Number) JsonPath.read(payload, "$.goodsReceiptId")).longValue())
                .isEqualTo(receipt.id());
        assertThat(((Number) JsonPath.read(payload, "$.purchaseOrderId")).longValue())
                .isEqualTo(order.id());
        assertThat(((Number) JsonPath.read(payload, "$.organizationId")).longValue())
                .isEqualTo(order.organizationId());
        assertThat((String) JsonPath.read(payload, "$.eventType"))
                .isEqualTo("GOODS_RECEIPT_CREATED");
        assertThat((String) JsonPath.read(payload, "$.receivedAt")).isNotBlank();
        assertThat(((Number) JsonPath.read(payload, "$.items[0].productId")).longValue())
                .isEqualTo(order.productId());
        assertThat(((Number) JsonPath.read(payload, "$.items[0].receivedQuantity")).intValue())
                .isEqualTo(30);
    }

    @Test
    void partialReceiptsPublishOnlyActuallyReceivedQuantities() {
        ApprovedOrder order = createApprovedOrder(50);

        GoodsReceiptResponse first = receive(order, 30);
        GoodsReceiptResponse second = receive(order, 20);

        assertThat(quantityIn(outboxFor(first.id()))).isEqualTo(30);
        assertThat(quantityIn(outboxFor(second.id()))).isEqualTo(20);
    }

    @Test
    void multipleReceiptsCreateSeparateEvents() {
        ApprovedOrder order = createApprovedOrder(50);

        GoodsReceiptResponse first = receive(order, 10);
        GoodsReceiptResponse second = receive(order, 15);

        OutboxEvent firstEvent = outboxFor(first.id());
        OutboxEvent secondEvent = outboxFor(second.id());

        assertThat(firstEvent.getId()).isNotEqualTo(secondEvent.getId());
        assertThat(firstEvent.getEventId()).isNotEqualTo(secondEvent.getEventId());
        assertThat(firstEvent.getAggregateId()).isEqualTo(first.id());
        assertThat(secondEvent.getAggregateId()).isEqualTo(second.id());
    }

    @Test
    void failedReceiptDoesNotStoreOutboxEvent() {
        ApprovedOrder order = createApprovedOrder(10);
        long before = outboxEventRepository.count();

        assertThatThrownBy(() -> receive(order, 11))
                .isInstanceOf(OverReceiptException.class);

        assertThat(outboxEventRepository.count()).isEqualTo(before);
    }

    private GoodsReceiptResponse receive(ApprovedOrder order, int quantity) {
        return goodsReceiptService.create(new GoodsReceiptRequest(
                order.id(),
                null,
                List.of(new GoodsReceiptItemRequest(order.itemId(), quantity))
        ));
    }

    private ApprovedOrder createApprovedOrder(int quantity) {
        // Goods receipt numbers are globally unique and use a sequence scoped to the organization,
        // so tests share one organization to avoid two fresh organization sequences producing
        // the same receipt number.
        long organizationId = 1L;
        long productId = ThreadLocalRandom.current().nextLong(1_000_000, 1_000_000_000);
        PurchaseOrderResponse order = purchaseOrderService.create(new PurchaseOrderCreateRequest(
                organizationId,
                2L,
                List.of(new PurchaseOrderItemRequest(productId, quantity, new BigDecimal("10.00")))
        ));
        purchaseOrderService.submit(order.id());
        purchaseOrderService.approve(order.id());
        return new ApprovedOrder(
                order.id(),
                order.items().getFirst().id(),
                organizationId,
                productId
        );
    }

    private OutboxEvent outboxFor(long goodsReceiptId) {
        return outboxEventRepository.findAll().stream()
                .filter(event -> event.getAggregateId().equals(goodsReceiptId))
                .filter(event -> "GOODS_RECEIPT_CREATED".equals(event.getEventType()))
                .findFirst()
                .orElseThrow();
    }

    private static int quantityIn(OutboxEvent event) {
        return ((Number) JsonPath.read(event.getPayload(), "$.items[0].receivedQuantity")).intValue();
    }

    private record ApprovedOrder(
            long id,
            long itemId,
            long organizationId,
            long productId
    ) {
    }
}
