package com.creator.RetailFlow.sale.entity;

/*
 * How the money goes back to the customer. ORIGINAL means the refund is
 * reversed through the sale's original payment method; the shop may still
 * hand over cash for a card sale, so this is recorded rather than assumed.
 */
public enum RefundMethod {

    CASH,
    UPI,
    CARD,
    ORIGINAL
}
