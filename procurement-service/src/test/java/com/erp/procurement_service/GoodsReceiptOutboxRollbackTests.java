package com.erp.procurement_service;

import com.erp.procurement_service.client.ReferenceDataClient;
import com.erp.procurement_service.dto.GoodsReceiptItemRequest;
import com.erp.procurement_service.dto.GoodsReceiptRequest;
import com.erp.procurement_service.dto.PurchaseOrderCreateRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemRequest;
import com.erp.procurement_service.dto.PurchaseOrderResponse;
import com.erp.procurement_service.entity.OutboxEvent;
import com.erp.procurement_service.repository.GoodsReceiptRepository;
import com.erp.procurement_service.repository.OutboxEventRepository;
import com.erp.procurement_service.service.GoodsReceiptService;
import com.erp.procurement_service.service.PurchaseOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GoodsReceiptOutboxRollbackTests {

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private GoodsReceiptService goodsReceiptService;

    @Autowired
    private GoodsReceiptRepository goodsReceiptRepository;

    @MockitoBean
    private OutboxEventRepository outboxEventRepository;

    @MockitoBean
    private ReferenceDataClient referenceDataClient;

    @Test
    void outboxInsertFailureRollsBackReceiptAndReceivedQuantity() {
        PurchaseOrderResponse order = purchaseOrderService.create(new PurchaseOrderCreateRequest(
                1L,
                2L,
                List.of(new PurchaseOrderItemRequest(101L, 10, new BigDecimal("10.00")))
        ));
        purchaseOrderService.submit(order.id());
        purchaseOrderService.approve(order.id());

        given(outboxEventRepository.save(any(OutboxEvent.class)))
                .willThrow(new DataIntegrityViolationException("outbox insert failed"));

        assertThatThrownBy(() -> goodsReceiptService.create(new GoodsReceiptRequest(
                order.id(),
                null,
                List.of(new GoodsReceiptItemRequest(
                        order.items().getFirst().id(),
                        5
                ))
        ))).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(goodsReceiptRepository.findAllByPurchaseOrderIdOrderByIdAsc(order.id())).isEmpty();
        PurchaseOrderResponse reloaded = purchaseOrderService.findById(order.id());
        assertThat(reloaded.items().getFirst().receivedQuantity()).isZero();
    }
}
