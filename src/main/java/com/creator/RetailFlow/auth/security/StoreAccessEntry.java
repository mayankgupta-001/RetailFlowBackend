package com.creator.RetailFlow.auth.security;

import com.creator.RetailFlow.business.entity.StoreRole;

/*
 * A store the signed-in user can act in, together with the effective role
 * for that store. Effective role includes implicit BUSINESS_OWNER access
 * derived from businesses.owner_user_id, even when the owner membership row
 * has not been created yet.
 */
public record StoreAccessEntry(
        Long storeId,
        String storeName,
        String storeCode,
        Long businessId,
        StoreRole role,
        boolean active
) {
}
