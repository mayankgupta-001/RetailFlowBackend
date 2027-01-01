package com.creator.RetailFlow.sale.repository;

import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SaleItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SaleItemRepository
        extends JpaRepository<SaleItem, Long> {

    // Loads the items of a whole page of sales in ONE query, so a
    // paginated listing costs 2 queries total instead of 1 per sale.
    List<SaleItem> findBySaleIn(Collection<Sale> sales);

    // Scopes the lookup to the sale so a return cannot reference a line
    // from a different invoice.
    Optional<SaleItem> findByIdAndSaleId(Long id, Long saleId);

    /*
     * Gross units sold per product in a window. The return report pairs
     * this with approved returned units to show a return rate. Voided
     * sales are excluded, matching every other report.
     *
     * Rows are Object[] { productId (Long), units (Long) }.
     */
    @Query("""
            select i.product.id, sum(i.quantity)
            from SaleItem i
            where i.sale.createdAt >= :from
              and i.sale.createdAt <= :to
              and i.sale.voided = false
            group by i.product.id
            """)
    List<Object[]> sumSoldUnitsByProduct(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to
    );

    /*
     * Store-scoped variant of the sold-units query so returns reports for
     * one store never include units sold by another store.
     */
    @Query("""
            select i.product.id, sum(i.quantity)
            from SaleItem i
            where i.sale.store.id = :storeId
              and i.sale.createdAt >= :from
              and i.sale.createdAt <= :to
              and i.sale.voided = false
            group by i.product.id
            """)
    List<Object[]> sumSoldUnitsByProductInStore(
            @Param("storeId") Long storeId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to
    );

    /*
     * Drives safe deletion: products referenced by any sale line
     * (including voided sales) must be archived, never hard-deleted.
     */
    boolean existsByProductId(Long productId);
}
