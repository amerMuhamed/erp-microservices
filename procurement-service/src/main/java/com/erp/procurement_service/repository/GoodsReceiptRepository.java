package com.erp.procurement_service.repository;

import com.erp.procurement_service.entity.GoodsReceipt;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GoodsReceiptRepository extends JpaRepository<GoodsReceipt, Long> {

    boolean existsByReceiptNumber(String receiptNumber);

    @EntityGraph(attributePaths = {"items", "items.purchaseOrderItem"})
    List<GoodsReceipt> findAllByPurchaseOrderIdOrderByIdAsc(Long purchaseOrderId);
}
