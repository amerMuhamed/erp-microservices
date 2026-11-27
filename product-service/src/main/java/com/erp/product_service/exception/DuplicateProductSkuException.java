package com.erp.product_service.exception;

public class DuplicateProductSkuException extends RuntimeException {

    public DuplicateProductSkuException(String sku) {
        super("Product SKU already exists: " + sku);
    }
}
