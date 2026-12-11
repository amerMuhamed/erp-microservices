package com.erp.procurement_service.entity;

public enum PurchaseOrderStatus {

    DRAFT,
    PENDING_APPROVAL,
    APPROVED,
    PARTIALLY_RECEIVED,
    FULLY_RECEIVED,
    REJECTED,
    CANCELLED;

    public boolean canTransitionTo(PurchaseOrderStatus target) {
        if (target == null) {
            return false;
        }

        return switch (this) {
            case DRAFT -> target == PENDING_APPROVAL || target == CANCELLED;
            case PENDING_APPROVAL -> target == APPROVED || target == REJECTED || target == CANCELLED;
            case APPROVED -> target == PARTIALLY_RECEIVED || target == FULLY_RECEIVED;
            case PARTIALLY_RECEIVED -> target == PARTIALLY_RECEIVED || target == FULLY_RECEIVED;
            case FULLY_RECEIVED, REJECTED, CANCELLED -> false;
        };
    }
}
