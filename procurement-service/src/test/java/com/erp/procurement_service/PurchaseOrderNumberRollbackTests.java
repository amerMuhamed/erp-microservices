package com.erp.procurement_service;

import com.erp.procurement_service.client.ReferenceDataClient;
import com.erp.procurement_service.dto.PurchaseOrderResponse;
import com.erp.procurement_service.entity.PurchaseOrder;
import com.erp.procurement_service.entity.PurchaseOrderStatus;
import com.erp.procurement_service.repository.DocumentSequenceRepository;
import com.erp.procurement_service.repository.PurchaseOrderRepository;
import com.erp.procurement_service.service.PurchaseOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Year;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PurchaseOrderNumberRollbackTests {

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private PurchaseOrderRepository purchaseOrderRepository;

    @Autowired
    private DocumentSequenceRepository documentSequenceRepository;

    @MockitoBean
    private ReferenceDataClient referenceDataClient;

    @Test
    void failedSubmitRollsBackSequenceAndStatusAndNextSubmitReusesNumber() {
        long organizationId = ThreadLocalRandom.current().nextLong(1_000_000, 1_000_000_000);
        int year = Year.now().getValue();
        String expectedNumber = "PO-" + year + "-000001";

        PurchaseOrder conflictingOrder = new PurchaseOrder(organizationId, 2L);
        conflictingOrder.setOrderNumber(expectedNumber);
        conflictingOrder.setStatus(PurchaseOrderStatus.PENDING_APPROVAL);
        purchaseOrderRepository.saveAndFlush(conflictingOrder);

        PurchaseOrder target = purchaseOrderRepository.saveAndFlush(
                new PurchaseOrder(organizationId, 2L));

        assertThatThrownBy(() -> purchaseOrderService.submit(target.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);

        PurchaseOrder afterFailure = purchaseOrderRepository.findById(target.getId()).orElseThrow();
        assertThat(afterFailure.getStatus()).isEqualTo(PurchaseOrderStatus.DRAFT);
        assertThat(afterFailure.getOrderNumber()).isNull();
        assertThat(documentSequenceRepository.findAll())
                .noneMatch(sequence -> sequence.getOrganizationId().equals(organizationId)
                        && sequence.getFiscalYear() == year
                        && sequence.getDocumentType().equals("PURCHASE_ORDER"));

        purchaseOrderRepository.deleteById(conflictingOrder.getId());
        purchaseOrderRepository.flush();

        PurchaseOrderResponse submitted = purchaseOrderService.submit(target.getId());

        assertThat(submitted.orderNumber()).isEqualTo(expectedNumber);
        assertThat(submitted.status()).isEqualTo(PurchaseOrderStatus.PENDING_APPROVAL);
    }
}
