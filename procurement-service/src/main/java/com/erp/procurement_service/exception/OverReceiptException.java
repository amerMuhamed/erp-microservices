package com.erp.procurement_service.exception;

public class OverReceiptException extends RuntimeException {

    public OverReceiptException(String message) {
        super(message);
    }
}
