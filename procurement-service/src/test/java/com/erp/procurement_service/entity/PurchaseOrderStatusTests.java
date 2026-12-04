package com.erp.procurement_service.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PurchaseOrderStatusTests {

    @Test
    void allowsOnlyDefinedForwardTransitions() {
        assertThat(PurchaseOrderStatus.DRAFT.canTransitionTo(PurchaseOrderStatus.PENDING_APPROVAL)).isTrue();
        assertThat(PurchaseOrderStatus.DRAFT.canTransitionTo(PurchaseOrderStatus.APPROVED)).isFalse();

        assertThat(PurchaseOrderStatus.PENDING_APPROVAL.canTransitionTo(PurchaseOrderStatus.APPROVED)).isTrue();
        assertThat(PurchaseOrderStatus.PENDING_APPROVAL.canTransitionTo(PurchaseOrderStatus.REJECTED)).isTrue();
        assertThat(PurchaseOrderStatus.PENDING_APPROVAL.canTransitionTo(PurchaseOrderStatus.PARTIALLY_RECEIVED)).isFalse();

        assertThat(PurchaseOrderStatus.APPROVED.canTransitionTo(PurchaseOrderStatus.PARTIALLY_RECEIVED)).isTrue();
        assertThat(PurchaseOrderStatus.APPROVED.canTransitionTo(PurchaseOrderStatus.FULLY_RECEIVED)).isTrue();

        assertThat(PurchaseOrderStatus.PARTIALLY_RECEIVED.canTransitionTo(PurchaseOrderStatus.FULLY_RECEIVED)).isTrue();
        assertThat(PurchaseOrderStatus.FULLY_RECEIVED.canTransitionTo(PurchaseOrderStatus.PARTIALLY_RECEIVED)).isFalse();
        assertThat(PurchaseOrderStatus.REJECTED.canTransitionTo(PurchaseOrderStatus.APPROVED)).isFalse();
    }
}
