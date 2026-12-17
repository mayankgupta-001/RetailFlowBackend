package com.creator.RetailFlow.inventory.repository;

import com.creator.RetailFlow.inventory.entity.InventoryLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InventoryLogRepository
        extends JpaRepository<InventoryLog, Long> {

    Page<InventoryLog> findByProductId(Long productId, Pageable pageable);
}
