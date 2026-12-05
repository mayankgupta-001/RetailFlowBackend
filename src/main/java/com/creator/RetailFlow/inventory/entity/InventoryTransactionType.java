package com.creator.RetailFlow.inventory.entity;

public enum InventoryTransactionType {

    STOCK_IN,
    STOCK_OUT,
    ADJUSTMENT,
    // Returned units that were refunded but deliberately not put back
    // on the shelf (damaged goods). Stock is unchanged; the log entry
    // exists so the missing units are explainable.
    DAMAGE
}