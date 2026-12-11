package com.erp.procurement_service.exception;

public class SupplierOrganizationMismatchException extends RuntimeException {

    public SupplierOrganizationMismatchException(Long supplierId, Long organizationId) {
        super("Supplier " + supplierId + " does not belong to organization " + organizationId);
    }
}
