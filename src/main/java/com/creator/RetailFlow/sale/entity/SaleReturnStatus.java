package com.creator.RetailFlow.sale.entity;

/*
 * A cashier opens a return request in PENDING. Stock and money only move
 * when an ADMIN approves it. A rejected request releases the quantities
 * it had reserved.
 */
public enum SaleReturnStatus {

    PENDING,
    APPROVED,
    REJECTED
}
