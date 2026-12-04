package com.erp.procurement_service;

import com.erp.procurement_service.client.ReferenceDataClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
class ProcurementServiceApplicationTests {

    @MockitoBean
    private ReferenceDataClient referenceDataClient;

    @Test
    void contextLoads() {
    }
}
