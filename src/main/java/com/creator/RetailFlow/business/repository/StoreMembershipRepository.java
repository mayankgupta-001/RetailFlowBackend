package com.creator.RetailFlow.business.repository;

import com.creator.RetailFlow.business.entity.StoreMembership;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StoreMembershipRepository
        extends JpaRepository<StoreMembership, Long> {

    @EntityGraph(attributePaths = {"store", "store.business"})
    List<StoreMembership> findByUser_IdOrderByStore_NameAsc(Long userId);

    @EntityGraph(attributePaths = {"user", "store"})
    List<StoreMembership> findByStore_IdOrderByUser_UsernameAsc(Long storeId);

    @EntityGraph(attributePaths = {"user", "store"})
    Optional<StoreMembership> findByUser_IdAndStore_Id(
            Long userId,
            Long storeId
    );

    @EntityGraph(attributePaths = {"user", "store"})
    Optional<StoreMembership> findByIdAndStore_Id(
            Long id,
            Long storeId
    );

    boolean existsByUser_IdAndStore_Id(Long userId, Long storeId);
}
