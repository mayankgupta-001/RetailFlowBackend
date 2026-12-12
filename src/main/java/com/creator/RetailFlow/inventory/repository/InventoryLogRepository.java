package com.creator.RetailFlow.inventory.repository;

import com.creator.RetailFlow.inventory.entity.InventoryLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface InventoryLogRepository
        extends JpaRepository<InventoryLog, Long> {

    List<InventoryLog> findByProductIdOrderByCreatedAtDesc(Long productId);

    /*
     * Demo seeding only. Checkout, void and return logs are written by
     * the normal services at the current time; this moves the freshly
     * created rows to the historical moment they represent.
     */
    @Modifying(flushAutomatically = true)
    @Query("""
            update InventoryLog l
            set l.createdAt = :createdAt
            where l.reason = :reason
            """)
    int updateCreatedAtByReason(
            @Param("reason") String reason,
            @Param("createdAt") LocalDateTime createdAt
    );
}
