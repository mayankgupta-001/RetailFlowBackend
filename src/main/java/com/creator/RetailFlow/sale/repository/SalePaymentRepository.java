package com.creator.RetailFlow.sale.repository;

import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SalePayment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface SalePaymentRepository
        extends JpaRepository<SalePayment, Long> {

    List<SalePayment> findBySaleIdOrderByIdAsc(Long saleId);

    // Loads all payment rows for a page of sales in one query so reports
    // do not fall into an N+1 pattern.
    List<SalePayment> findBySaleInOrderByIdAsc(Collection<Sale> sales);
}
