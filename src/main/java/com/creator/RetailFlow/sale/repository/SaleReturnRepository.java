package com.creator.RetailFlow.sale.repository;

import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SaleReturnRepository
        extends JpaRepository<SaleReturn, Long> {

    /*
     * Responses are mapped in the controller after the service
     * transaction ends, so the graph loads the lines, their sale lines
     * and the products in one query. open-in-view is disabled.
     */
    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale",
            "store"
    })
    List<SaleReturn> findBySaleIdOrderByCreatedAtDesc(Long saleId);

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale",
            "store"
    })
    List<SaleReturn> findByStatusOrderByCreatedAtAsc(
            SaleReturnStatus status
    );

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale",
            "store"
    })
    List<SaleReturn> findAllByOrderByCreatedAtDesc();

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale",
            "store"
    })
    Optional<SaleReturn> findWithItemsById(Long id);

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale",
            "store"
    })
    Optional<SaleReturn> findByIdempotencyKey(String idempotencyKey);

    /*
     * Admin queue / history search. The page is fetched without an entity
     * graph so the database can paginate; ReturnService initialises the
     * associations of the returned page before the transaction closes.
     */
    @Query("""
            select r from SaleReturn r
            where (:status is null or r.status = :status)
              and (:query is null or :query = ''
                   or lower(r.returnNumber)
                       like lower(concat('%', :query, '%'))
                   or lower(r.sale.invoiceNumber)
                       like lower(concat('%', :query, '%'))
                   or lower(r.createdBy)
                       like lower(concat('%', :query, '%')))
            """)
    Page<SaleReturn> search(
            @Param("status") SaleReturnStatus status,
            @Param("query") String query,
            Pageable pageable
    );

    @Query("""
            select r from SaleReturn r
            where r.store.id = :storeId
              and (:status is null or r.status = :status)
              and (:query is null or :query = ''
                   or lower(r.returnNumber)
                       like lower(concat('%', :query, '%'))
                   or lower(r.sale.invoiceNumber)
                       like lower(concat('%', :query, '%'))
                   or lower(r.createdBy)
                       like lower(concat('%', :query, '%')))
            """)
    Page<SaleReturn> searchInStore(
            @Param("storeId") Long storeId,
            @Param("status") SaleReturnStatus status,
            @Param("query") String query,
            Pageable pageable
    );

    /*
     * Returns requested in a window. Used by the returns report and the
     * CSV export. The graph loads everything the report reads so the
     * aggregation never triggers a lazy load per row.
     */
    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale",
            "store"
    })
    @Query("""
            select r from SaleReturn r
            where r.createdAt >= :from and r.createdAt <= :to
            order by r.createdAt asc
            """)
    List<SaleReturn> findForReport(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to
    );

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale",
            "store"
    })
    @Query("""
            select r from SaleReturn r
            where r.store.id = :storeId
              and r.createdAt >= :from and r.createdAt <= :to
            order by r.createdAt asc
            """)
    List<SaleReturn> findForReportInStore(
            @Param("storeId") Long storeId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to
    );

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale",
            "store"
    })
    @Query("""
            select r from SaleReturn r
            where r.createdAt >= :from and r.createdAt <= :to
              and (:status is null or r.status = :status)
            order by r.createdAt desc
            """)
    List<SaleReturn> findForExport(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("status") SaleReturnStatus status
    );

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale",
            "store"
    })
    @Query("""
            select r from SaleReturn r
            where r.store.id = :storeId
              and r.createdAt >= :from and r.createdAt <= :to
              and (:status is null or r.status = :status)
            order by r.createdAt desc
            """)
    List<SaleReturn> findForExportInStore(
            @Param("storeId") Long storeId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("status") SaleReturnStatus status
    );

    /*
     * Approve / reject lock the return first, then the sale. Create locks
     * only the sale, so the lock order is always return -> sale, never
     * the reverse.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from SaleReturn r where r.id = :id")
    Optional<SaleReturn> findByIdForUpdate(@Param("id") Long id);

    // Used for RR-<invoice>-<n>. Safe because create holds the sale lock.
    long countBySaleId(Long saleId);

    // A sale with a pending or approved return must not be voided: the
    // approved return already restocked units and voiding would add them
    // a second time.
    boolean existsBySaleIdAndStatusIn(
            Long saleId,
            Collection<SaleReturnStatus> statuses
    );
}
