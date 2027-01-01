package com.creator.RetailFlow.business.service;

import com.creator.RetailFlow.auth.security.StoreAccessEntry;
import com.creator.RetailFlow.auth.service.StoreAuthorizationService;
import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/*
 * Resolves the authoritative business/store for inventory and catalogue
 * operations. Authenticated JWT requests use the live, validated store selected
 * by StoreAuthorizationService. Legacy/direct service calls without store
 * memberships fall back to the default workspace store, which keeps existing
 * single-store workflows working.
 */
@Service
public class StoreContextService {

    private static final String DEFAULT_BUSINESS_NAME = "RetailFlow";
    private static final String DEFAULT_STORE_NAME = "Default Store";
    private static final String DEFAULT_STORE_CODE = "DEFAULT";

    private final StoreAuthorizationService storeAuthorizationService;
    private final BusinessRepository businessRepository;
    private final StoreRepository storeRepository;

    public StoreContextService(
            StoreAuthorizationService storeAuthorizationService,
            BusinessRepository businessRepository,
            StoreRepository storeRepository
    ) {
        this.storeAuthorizationService = storeAuthorizationService;
        this.businessRepository = businessRepository;
        this.storeRepository = storeRepository;
    }

    @Transactional
    public StoreContext resolve() {

        StoreAccessEntry selected =
                storeAuthorizationService.resolveCurrentStoreOrNull();

        if (selected != null) {
            Store store = storeRepository.findById(selected.storeId())
                    .orElseThrow(() -> new IllegalStateException(
                            "Selected store was not found: "
                                    + selected.storeId()
                    ));
            Business business = businessRepository
                    .findById(selected.businessId())
                    .orElseThrow(() -> new IllegalStateException(
                            "Selected business was not found: "
                                    + selected.businessId()
                    ));
            return new StoreContext(business, store);
        }

        return resolveDefaultWorkspace();
    }

    private StoreContext resolveDefaultWorkspace() {

        Business business = businessRepository.findFirstByOrderByIdAsc()
                .orElseGet(this::createDefaultBusiness);

        Store store = storeRepository
                .findFirstByBusiness_IdOrderByIdAsc(business.getId())
                .orElseGet(() -> createDefaultStore(business));

        return new StoreContext(business, store);
    }

    private Business createDefaultBusiness() {
        Business business = new Business();
        business.setName(DEFAULT_BUSINESS_NAME);
        return businessRepository.saveAndFlush(business);
    }

    private Store createDefaultStore(Business business) {
        Store store = new Store();
        store.setBusiness(business);
        store.setName(DEFAULT_STORE_NAME);
        store.setCode(DEFAULT_STORE_CODE);
        store.setActive(true);
        return storeRepository.saveAndFlush(store);
    }
}
