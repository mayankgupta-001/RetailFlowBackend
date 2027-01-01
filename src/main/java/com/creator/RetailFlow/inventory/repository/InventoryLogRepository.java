package com.creator.RetailFlow.inventory.repository;

import com.creator.RetailFlow.inventory.entity.InventoryLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InventoryLogRepository
        extends JpaRepository<InventoryLog, Long> {

    Page<InventoryLog> findByProductId(Long productId, Pageable pageable);

    Page<InventoryLog> findByStore_IdAndProduct_Id(
            Long storeId,
            Long productId,
            Pageable pageable
    );

    /*
     * A permanently deleted product has no sales history, so its stock
     * adjustment rows exist only for that product and would otherwise
     * block the delete through the inventory_logs.product_id foreign key.
     * Clearing the context after the bulk delete drops any loaded log
     * rows still pointing at the product being removed.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from InventoryLog log where log.product.id = :productId")
    int deleteByProductId(@Param("productId") Long productId);
}
