package com.erp.procurement_service.exception;

public class DuplicateReceiptNumberException extends RuntimeException {

    public DuplicateReceiptNumberException(String receiptNumber) {
        super("A goods receipt with number '" + receiptNumber + "' already exists");
    }
}
