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

    Page<Product> findByArchivedFalse(Pageable pageable);

    Page<Product> findByArchivedTrue(Pageable pageable);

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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id = :id")
    Optional<Product> findByIdForUpdate(@Param("id") Long id);
}
