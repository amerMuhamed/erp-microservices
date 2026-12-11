package com.erp.procurement_service.controller;

import com.erp.procurement_service.dto.GoodsReceiptRequest;
import com.erp.procurement_service.dto.GoodsReceiptResponse;
import com.erp.procurement_service.service.GoodsReceiptService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class GoodsReceiptController {

    private final GoodsReceiptService goodsReceiptService;

    @PostMapping("/goods-receipts")
    public ResponseEntity<GoodsReceiptResponse> create(
            @Valid @RequestBody GoodsReceiptRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(goodsReceiptService.create(request));
    }

    @GetMapping("/purchase-orders/{purchaseOrderId}/goods-receipts")
    public ResponseEntity<List<GoodsReceiptResponse>> findByPurchaseOrderId(
            @PathVariable Long purchaseOrderId
    ) {
        return ResponseEntity.ok(goodsReceiptService.findByPurchaseOrderId(purchaseOrderId));
    }
}
