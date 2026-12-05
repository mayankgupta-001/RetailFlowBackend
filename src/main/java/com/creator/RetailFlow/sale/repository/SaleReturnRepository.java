package com.creator.RetailFlow.sale.repository;

import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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
            "sale"
    })
    List<SaleReturn> findBySaleIdOrderByCreatedAtDesc(Long saleId);

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale"
    })
    List<SaleReturn> findByStatusOrderByCreatedAtAsc(
            SaleReturnStatus status
    );

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale"
    })
    List<SaleReturn> findAllByOrderByCreatedAtDesc();

    @EntityGraph(attributePaths = {
            "items",
            "items.saleItem",
            "items.saleItem.product",
            "sale"
    })
    Optional<SaleReturn> findWithItemsById(Long id);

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

    // Used for CN-<invoice>-<n>; only approved returns consume a number.
    long countBySaleIdAndStatus(
            Long saleId,
            SaleReturnStatus status
    );

    // A sale with a pending or approved return must not be voided: the
    // approved return already restocked units and voiding would add them
    // a second time.
    boolean existsBySaleIdAndStatusIn(
            Long saleId,
            Collection<SaleReturnStatus> statuses
    );
}
