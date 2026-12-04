package com.erp.procurement_service;

import com.erp.procurement_service.client.ReferenceDataClient;
import com.erp.procurement_service.dto.GoodsReceiptItemRequest;
import com.erp.procurement_service.dto.GoodsReceiptRequest;
import com.erp.procurement_service.dto.PurchaseOrderCreateRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemRequest;
import com.erp.procurement_service.dto.PurchaseOrderResponse;
import com.erp.procurement_service.entity.PurchaseOrderStatus;
import com.erp.procurement_service.exception.OverReceiptException;
import com.erp.procurement_service.service.GoodsReceiptService;
import com.erp.procurement_service.service.PurchaseOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GoodsReceiptConcurrencyTests {

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private GoodsReceiptService goodsReceiptService;

    @MockitoBean
    private ReferenceDataClient referenceDataClient;

    @Test
    void concurrentReceiptsCannotOverReceiveTheSameOrderItem() throws Exception {
        PurchaseOrderResponse order = purchaseOrderService.create(new PurchaseOrderCreateRequest(
                1L,
                2L,
                List.of(new PurchaseOrderItemRequest(101L, 50, new BigDecimal("10.00")))
        ));
        purchaseOrderService.submit(order.id());
        purchaseOrderService.approve(order.id());

        long itemId = order.items().getFirst().id();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Callable<Boolean> first = receiptTask(order.id(), itemId, 30, ready, start);
        Callable<Boolean> second = receiptTask(order.id(), itemId, 30, ready, start);

        try {
            Future<Boolean> firstResult = executor.submit(first);
            Future<Boolean> secondResult = executor.submit(second);

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int successes = (firstResult.get(10, TimeUnit.SECONDS) ? 1 : 0)
                    + (secondResult.get(10, TimeUnit.SECONDS) ? 1 : 0);

            assertThat(successes).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }

        PurchaseOrderResponse updated = purchaseOrderService.findById(order.id());
        assertThat(updated.status()).isEqualTo(PurchaseOrderStatus.PARTIALLY_RECEIVED);
        assertThat(updated.items().getFirst().receivedQuantity()).isEqualTo(30);
        assertThat(updated.items().getFirst().remainingQuantity()).isEqualTo(20);
    }

    private Callable<Boolean> receiptTask(
            long orderId,
            long itemId,
            int quantity,
            CountDownLatch ready,
            CountDownLatch start
    ) {
        return () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            try {
                goodsReceiptService.create(new GoodsReceiptRequest(
                        "GR-CONCURRENT-" + UUID.randomUUID(),
                        orderId,
                        null,
                        List.of(new GoodsReceiptItemRequest(itemId, quantity))
                ));
                return true;
            } catch (OverReceiptException ex) {
                return false;
            }
        };
    }
}
