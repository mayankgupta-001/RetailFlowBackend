package com.creator.RetailFlow.product.repository;

import com.creator.RetailFlow.product.entity.Product;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

    // Includes archived rows so barcode uniqueness still matches the
    // database constraint when a barcode is reused or looked up by admins.
    Optional<Product> findByBarcode(String barcode);

    Optional<Product> findByBarcodeAndArchivedFalse(String barcode);

    // Archived products keep their barcode unique, so this deliberately
    // includes archived rows too.
    boolean existsByBarcode(String barcode);

    Optional<Product> findByIdAndBusiness_Id(Long id, Long businessId);

    Optional<Product> findByBarcodeAndBusiness_Id(
            String barcode,
            Long businessId
    );

    Optional<Product> findByBarcodeAndArchivedFalseAndBusiness_Id(
            String barcode,
            Long businessId
    );

    boolean existsByBarcodeAndBusiness_Id(String barcode, Long businessId);

    Page<Product> findByArchivedFalse(Pageable pageable);

    Page<Product> findByArchivedTrue(Pageable pageable);

    @Query("""
            select p from Product p
            where p.archived = false
              and p.business.id = :businessId
            """)
    Page<Product> findActiveInBusiness(
            @Param("businessId") Long businessId,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = true
              and p.business.id = :businessId
            """)
    Page<Product> findArchivedInBusiness(
            @Param("businessId") Long businessId,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = false
              and p.business.id = :businessId
              and (
                lower(p.name) like lower(concat('%', :query, '%'))
                or lower(p.barcode) like lower(concat('%', :query, '%'))
                or lower(p.category) like lower(concat('%', :query, '%'))
              )
            """)
    Page<Product> searchActiveInBusiness(
            @Param("businessId") Long businessId,
            @Param("query") String query,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = true
              and p.business.id = :businessId
              and (
                lower(p.name) like lower(concat('%', :query, '%'))
                or lower(p.barcode) like lower(concat('%', :query, '%'))
                or lower(p.category) like lower(concat('%', :query, '%'))
              )
            """)
    Page<Product> searchArchivedInBusiness(
            @Param("businessId") Long businessId,
            @Param("query") String query,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = false
              and p.business.id = :businessId
              and lower(p.category) = lower(:category)
            """)
    Page<Product> findActiveByCategoryInBusiness(
            @Param("businessId") Long businessId,
            @Param("category") String category,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = true
              and p.business.id = :businessId
              and lower(p.category) = lower(:category)
            """)
    Page<Product> findArchivedByCategoryInBusiness(
            @Param("businessId") Long businessId,
            @Param("category") String category,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = false
              and p.business.id = :businessId
              and (p.category is null or trim(p.category) = '')
            """)
    Page<Product> findUncategorizedActiveInBusiness(
            @Param("businessId") Long businessId,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = true
              and p.business.id = :businessId
              and (p.category is null or trim(p.category) = '')
            """)
    Page<Product> findUncategorizedArchivedInBusiness(
            @Param("businessId") Long businessId,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = false
              and (
                lower(p.name) like lower(concat('%', :query, '%'))
                or lower(p.barcode) like lower(concat('%', :query, '%'))
                or lower(p.category) like lower(concat('%', :query, '%'))
              )
            """)
    Page<Product> searchActive(
            @Param("query") String query,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = true
              and (
                lower(p.name) like lower(concat('%', :query, '%'))
                or lower(p.barcode) like lower(concat('%', :query, '%'))
                or lower(p.category) like lower(concat('%', :query, '%'))
              )
            """)
    Page<Product> searchArchived(
            @Param("query") String query,
            Pageable pageable
    );

    Page<Product> findByArchivedFalseAndCategoryIgnoreCase(
            String category,
            Pageable pageable
    );

    Page<Product> findByArchivedTrueAndCategoryIgnoreCase(
            String category,
            Pageable pageable
    );

    @Query("""
            select p from Product p
            where p.archived = false
              and (p.category is null or trim(p.category) = '')
            """)
    Page<Product> findUncategorizedActive(Pageable pageable);

    @Query("""
            select p from Product p
            where p.archived = true
              and (p.category is null or trim(p.category) = '')
            """)
    Page<Product> findUncategorizedArchived(Pageable pageable);

    /*
     * Store-aware low-stock listing: missing inventory rows count as zero
     * and min_stock remains a shared product-level threshold. The selected
     * store stock is compared, never another store's stock.
     */
    @Query(value = """
            select p from Product p
            left join StoreInventory si
              on si.product = p and si.store.id = :storeId
            where p.business.id = :businessId
              and p.archived = false
              and coalesce(si.stock, 0) <= p.minStock
              and (
                :query = ''
                or lower(p.name) like lower(concat('%', :query, '%'))
                or lower(p.barcode) like lower(concat('%', :query, '%'))
                or lower(p.category) like lower(concat('%', :query, '%'))
              )
              and (
                :categoryMode = 'ALL'
                or (:categoryMode = 'UNCATEGORIZED'
                    and (p.category is null or trim(p.category) = ''))
                or (:categoryMode = 'CATEGORY'
                    and lower(p.category) = lower(:category))
              )
            """,
            countQuery = """
            select count(p) from Product p
            left join StoreInventory si
              on si.product = p and si.store.id = :storeId
            where p.business.id = :businessId
              and p.archived = false
              and coalesce(si.stock, 0) <= p.minStock
              and (
                :query = ''
                or lower(p.name) like lower(concat('%', :query, '%'))
                or lower(p.barcode) like lower(concat('%', :query, '%'))
                or lower(p.category) like lower(concat('%', :query, '%'))
              )
              and (
                :categoryMode = 'ALL'
                or (:categoryMode = 'UNCATEGORIZED'
                    and (p.category is null or trim(p.category) = ''))
                or (:categoryMode = 'CATEGORY'
                    and lower(p.category) = lower(:category))
              )
            """)
    Page<Product> findLowStockInStore(
            @Param("businessId") Long businessId,
            @Param("storeId") Long storeId,
            @Param("query") String query,
            @Param("categoryMode") String categoryMode,
            @Param("category") String category,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id = :id")
    Optional<Product> findByIdForUpdate(@Param("id") Long id);
}
