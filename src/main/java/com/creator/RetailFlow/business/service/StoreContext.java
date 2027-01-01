package com.creator.RetailFlow.business.service;

import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;

/*
 * Validated business/store pair for the current operation. Services must use
 * this context instead of trusting a client-supplied store ID directly.
 */
public record StoreContext(Business business, Store store) {

    public Long businessId() {
        return business.getId();
    }

    public Long storeId() {
        return store.getId();
    }
}
