package com.creator.RetailFlow.sale.repository;

import com.creator.RetailFlow.sale.entity.Sale;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SaleRepository extends JpaRepository<Sale, Long> {

    /*
     * Row lock for return creation / approval. Serialising every return
     * for one sale is what makes the quantity and refund checks safe:
     * two cashiers cannot reserve the same unit back.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Sale s where s.id = :id")
    Optional<Sale> findByIdForUpdate(@Param("id") Long id);

    // Eagerly fetch items with the sale so the controller can map the
    // response without one extra query per sale (N+1).
    @EntityGraph(attributePaths = "items")
    Optional<Sale> findByInvoiceNumber(String invoiceNumber);

    @EntityGraph(attributePaths = "items")
    Optional<Sale> findWithItemsById(Long id);

    // Report listing: pages the sales WITHOUT joining items, so Spring
    // can paginate in the database. Items for the returned page are
    // loaded with one extra query by SaleService (see loadItemsForPage).
    Page<Sale> findByCreatedAtBetween(
            LocalDateTime start, LocalDateTime end, Pageable pageable
    );

    @EntityGraph(attributePaths = "items")
    List<Sale> findTop20ByInvoiceNumberContainingIgnoreCaseOrderByCreatedAtDesc(
            String invoiceNumber
    );

    /*
     * Demo seeding only. created_at is not updatable through the entity
     * (an invoice date must never change), but a bulk update can still
     * place newly seeded rows in the past so the dashboard and reports
     * have a believable history.
     */
    @Modifying(flushAutomatically = true)
    @Query("update Sale s set s.createdAt = :createdAt where s.id = :id")
    int updateCreatedAt(
            @Param("id") Long id,
            @Param("createdAt") LocalDateTime createdAt
    );
}
