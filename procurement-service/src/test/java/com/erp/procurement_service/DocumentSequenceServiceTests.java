package com.erp.procurement_service;

import com.erp.procurement_service.service.DocumentSequenceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DocumentSequenceServiceTests {

    private static final String PURCHASE_ORDER = "PURCHASE_ORDER";
    private static final String GOODS_RECEIPT = "GOODS_RECEIPT";

    @Autowired
    private DocumentSequenceService documentSequenceService;

    @Test
    void sequencesAreIndependentByOrganizationDocumentTypeAndYear() {
        long organizationOne = randomOrganizationId();
        long organizationTwo = randomOrganizationId();

        assertThat(documentSequenceService.nextNumber(organizationOne, PURCHASE_ORDER, 2025))
                .isEqualTo(1);
        assertThat(documentSequenceService.nextNumber(organizationOne, PURCHASE_ORDER, 2025))
                .isEqualTo(2);
        assertThat(documentSequenceService.nextNumber(organizationTwo, PURCHASE_ORDER, 2025))
                .isEqualTo(1);
        assertThat(documentSequenceService.nextNumber(organizationOne, PURCHASE_ORDER, 2026))
                .isEqualTo(1);
        assertThat(documentSequenceService.nextNumber(organizationOne, GOODS_RECEIPT, 2025))
                .isEqualTo(1);
    }

    private static long randomOrganizationId() {
        return ThreadLocalRandom.current().nextLong(1_000_000, 1_000_000_000);
    }
}
