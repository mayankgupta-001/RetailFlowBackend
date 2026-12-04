package com.creator.RetailFlow.sale.repository;

import com.creator.RetailFlow.sale.entity.CheckoutIdempotency;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CheckoutIdempotencyRepository
        extends JpaRepository<CheckoutIdempotency, String> {
}
