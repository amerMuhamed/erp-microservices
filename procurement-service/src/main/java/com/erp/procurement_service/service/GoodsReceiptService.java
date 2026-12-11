package com.erp.procurement_service.service;

import com.erp.procurement_service.dto.GoodsReceiptRequest;
import com.erp.procurement_service.dto.GoodsReceiptResponse;

import java.util.List;

public interface GoodsReceiptService {

    GoodsReceiptResponse create(GoodsReceiptRequest request);

    List<GoodsReceiptResponse> findByPurchaseOrderId(Long purchaseOrderId);
}
