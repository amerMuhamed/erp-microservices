package com.erp.procurement_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
@Table(
        name = "goods_receipt_items",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_goods_receipt_items_receipt_order_item",
                columnNames = {"goods_receipt_id", "purchase_order_item_id"}
        )
)
public class GoodsReceiptItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull(message = "Goods receipt is required")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "goods_receipt_id", nullable = false)
    private GoodsReceipt goodsReceipt;

    @NotNull(message = "Purchase order item is required")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_order_item_id", nullable = false)
    private PurchaseOrderItem purchaseOrderItem;

    @NotNull(message = "Received quantity is required")
    @Positive(message = "Received quantity must be positive")
    @Column(name = "received_quantity", nullable = false)
    private Integer receivedQuantity;

    protected GoodsReceiptItem() {
    }

    public GoodsReceiptItem(PurchaseOrderItem purchaseOrderItem, Integer receivedQuantity) {
        this.purchaseOrderItem = purchaseOrderItem;
        this.receivedQuantity = receivedQuantity;
    }
}
