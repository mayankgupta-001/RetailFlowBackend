package com.creator.RetailFlow.auth.service;

import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.security.StoreAccessEntry;
import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.entity.StoreMembership;
import com.creator.RetailFlow.business.entity.StoreRole;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreMembershipRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/*
 * Resolves the effective business and store memberships for an account.
 * Business ownership is authoritative: owning a business grants
 * BUSINESS_OWNER on every store in that business, even if a membership row
 * is missing. Results include inactive stores so callers can distinguish
 * "not a member" from "store deactivated".
 */
@Service
public class StoreIdentityService {

    private final StoreMembershipRepository storeMembershipRepository;
    private final BusinessRepository businessRepository;
    private final StoreRepository storeRepository;

    public StoreIdentityService(
            StoreMembershipRepository storeMembershipRepository,
            BusinessRepository businessRepository,
            StoreRepository storeRepository
    ) {
        this.storeMembershipRepository = storeMembershipRepository;
        this.businessRepository = businessRepository;
        this.storeRepository = storeRepository;
    }

    @Transactional(readOnly = true)
    public ResolvedIdentity resolve(User user) {

        Map<Long, StoreAccessEntry> byStore = new LinkedHashMap<>();

        List<StoreMembership> memberships = storeMembershipRepository
                .findByUser_IdOrderByStore_NameAsc(user.getId());

        for (StoreMembership membership : memberships) {
            Store store = membership.getStore();
            Business business = store.getBusiness();
            byStore.put(store.getId(), new StoreAccessEntry(
                    store.getId(),
                    store.getName(),
                    store.getCode(),
                    business.getId(),
                    membership.getRole(),
                    store.isActive()
            ));
        }

        Set<Long> ownedBusinessIds = new LinkedHashSet<>();
        List<Business> ownedBusinesses = businessRepository
                .findByOwner_IdOrderByNameAsc(user.getId());

        for (Business business : ownedBusinesses) {
            ownedBusinessIds.add(business.getId());
            List<Store> stores = storeRepository
                    .findByBusiness_IdOrderByNameAsc(business.getId());

            for (Store store : stores) {
                byStore.put(store.getId(), new StoreAccessEntry(
                        store.getId(),
                        store.getName(),
                        store.getCode(),
                        business.getId(),
                        StoreRole.BUSINESS_OWNER,
                        store.isActive()
                ));
            }
        }

        List<StoreAccessEntry> accesses = new ArrayList<>(byStore.values());
        accesses.sort(Comparator.comparing(StoreAccessEntry::storeId));

        return new ResolvedIdentity(ownedBusinessIds, accesses);
    }

    public record ResolvedIdentity(
            Set<Long> ownedBusinessIds,
            List<StoreAccessEntry> accesses
    ) {
        public ResolvedIdentity {
            ownedBusinessIds = Set.copyOf(ownedBusinessIds);
            accesses = List.copyOf(accesses);
        }
    }
}
