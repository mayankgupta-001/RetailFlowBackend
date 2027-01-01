package com.creator.RetailFlow.auth.dto;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.security.StoreAccessEntry;
import com.creator.RetailFlow.business.entity.StoreRole;

import java.util.List;

/*
 * Session context for the signed-in user: legacy account details plus the
 * live effective store memberships used for store-scoped authorization.
 * Includes inactive stores with active=false so clients can explain why an
 * assigned store cannot be selected.
 */
public class AuthContextResponse {

    private Long userId;
    private String username;
    private Role role;
    private boolean businessOwner;
    private List<AuthorizedStore> stores;

    public static AuthContextResponse from(
            User user,
            boolean businessOwner,
            List<StoreAccessEntry> accesses
    ) {

        AuthContextResponse response = new AuthContextResponse();
        response.userId = user.getId();
        response.username = user.getUsername();
        response.role = user.getRole();
        response.businessOwner = businessOwner;
        response.stores = accesses.stream()
                .map(AuthorizedStore::from)
                .toList();
        return response;
    }

    public Long getUserId() {
        return userId;
    }

    public String getUsername() {
        return username;
    }

    public Role getRole() {
        return role;
    }

    public boolean isBusinessOwner() {
        return businessOwner;
    }

    public List<AuthorizedStore> getStores() {
        return stores;
    }

    public static class AuthorizedStore {

        private Long storeId;
        private String storeName;
        private String storeCode;
        private Long businessId;
        private StoreRole role;
        private boolean active;

        static AuthorizedStore from(StoreAccessEntry access) {

            AuthorizedStore store = new AuthorizedStore();
            store.storeId = access.storeId();
            store.storeName = access.storeName();
            store.storeCode = access.storeCode();
            store.businessId = access.businessId();
            store.role = access.role();
            store.active = access.active();
            return store;
        }

        public Long getStoreId() {
            return storeId;
        }

        public String getStoreName() {
            return storeName;
        }

        public String getStoreCode() {
            return storeCode;
        }

        public Long getBusinessId() {
            return businessId;
        }

        public StoreRole getRole() {
            return role;
        }

        public boolean isActive() {
            return active;
        }
    }
}
