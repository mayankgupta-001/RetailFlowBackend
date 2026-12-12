package com.creator.RetailFlow.sale.repository;

import com.creator.RetailFlow.sale.entity.SaleReturnItem;
import org.springframework.data.jpa.repository.JpaRepository;

/*
 * Only used by the demo reset, which deletes return lines explicitly
 * instead of relying on the database's ON DELETE CASCADE. That keeps
 * the reset portable to the H2 test schema as well.
 */
public interface SaleReturnItemRepository
        extends JpaRepository<SaleReturnItem, Long> {
}
