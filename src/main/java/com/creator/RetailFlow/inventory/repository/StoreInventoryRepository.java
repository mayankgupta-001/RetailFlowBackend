package com.creator.RetailFlow.inventory.repository;

import com.creator.RetailFlow.inventory.entity.StoreInventory;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StoreInventoryRepository
        extends JpaRepository<StoreInventory, Long> {

    Optional<StoreInventory> findByStore_IdAndProduct_Id(
            Long storeId,
            Long productId
    );

    List<StoreInventory> findByStore_Id(Long storeId);

    @Query("""
            select si from StoreInventory si
            where si.store.id = :storeId
              and si.product.id in :productIds
            """)
    List<StoreInventory> findByStoreIdAndProductIds(
            @Param("storeId") Long storeId,
            @Param("productIds") Collection<Long> productIds
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select si from StoreInventory si
            where si.store.id = :storeId
              and si.product.id = :productId
            """)
    Optional<StoreInventory> findByStoreAndProductForUpdate(
            @Param("storeId") Long storeId,
            @Param("productId") Long productId
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from StoreInventory si where si.product.id = :productId")
    int deleteByProductId(@Param("productId") Long productId);
}
