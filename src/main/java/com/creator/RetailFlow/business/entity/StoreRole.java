package com.creator.RetailFlow.business.entity;

/*
 * Roles assignable through store membership. These are intentionally
 * separate from the legacy account-level Role (ADMIN/CASHIER), which
 * stays untouched while authentication migrates to store context.
 */
public enum StoreRole {
    BUSINESS_OWNER,
    STORE_ADMIN,
    CASHIER,
    STOCKER
}
