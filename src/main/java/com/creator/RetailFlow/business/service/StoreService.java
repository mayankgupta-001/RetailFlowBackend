package com.creator.RetailFlow.business.service;

import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.business.dto.CreateStoreRequest;
import com.creator.RetailFlow.business.dto.UpdateStoreRequest;
import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import com.creator.RetailFlow.exception.DatabaseConstraintException;
import com.creator.RetailFlow.exception.DuplicateStoreCodeException;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;

/*
 * Store management is scoped to the business owned by the signed-in user.
 * A store that belongs to another business is reported as not found so the
 * API does not reveal that it exists.
 */
@Service
public class StoreService {

    private final BusinessRepository businessRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;

    public StoreService(
            BusinessRepository businessRepository,
            StoreRepository storeRepository,
            UserRepository userRepository
    ) {
        this.businessRepository = businessRepository;
        this.storeRepository = storeRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public Store create(CreateStoreRequest request) {

        Business business = currentOwnerBusiness();
        String code = normalizeCode(request.getCode());

        ensureCodeAvailable(business.getId(), code, null);

        Store store = new Store();
        store.setBusiness(business);
        store.setName(normalizeRequired(request.getName()));
        store.setCode(code);
        store.setAddress(normalizeOptional(request.getAddress()));
        store.setPhone(normalizeOptional(request.getPhone()));
        store.setActive(true);

        return saveStore(store);
    }

    @Transactional(readOnly = true)
    public List<Store> list() {

        Business business = currentOwnerBusiness();
        return storeRepository.findByBusiness_IdOrderByNameAsc(
                business.getId()
        );
    }

    @Transactional(readOnly = true)
    public Store get(Long id) {

        return getOwnedStore(id);
    }

    @Transactional
    public Store update(Long id, UpdateStoreRequest request) {

        Store store = getOwnedStore(id);
        String code = normalizeCode(request.getCode());

        ensureCodeAvailable(
                store.getBusiness().getId(),
                code,
                store.getId()
        );

        store.setName(normalizeRequired(request.getName()));
        store.setCode(code);
        store.setAddress(normalizeOptional(request.getAddress()));
        store.setPhone(normalizeOptional(request.getPhone()));

        return saveStore(store);
    }

    @Transactional
    public Store updateStatus(Long id, boolean active) {

        Store store = getOwnedStore(id);
        store.setActive(active);
        return storeRepository.saveAndFlush(store);
    }

    private Store getOwnedStore(Long id) {

        Business business = currentOwnerBusiness();

        return storeRepository.findByIdAndBusiness_Id(
                id,
                business.getId()
        ).orElseThrow(() -> new ResourceNotFoundException(
                "Store not found with id: " + id
        ));
    }

    private Business currentOwnerBusiness() {

        Authentication authentication = SecurityContextHolder.getContext()
                .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new AccessDeniedException(
                    "Authentication is required to manage stores"
            );
        }

        User user = userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new AccessDeniedException(
                        "Authenticated user was not found"
                ));

        return businessRepository.findFirstByOwner_IdOrderByIdAsc(
                user.getId()
        ).orElseThrow(() -> new AccessDeniedException(
                "Only a business owner can manage stores"
        ));
    }

    private void ensureCodeAvailable(
            Long businessId,
            String code,
            Long excludingStoreId
    ) {

        boolean exists = excludingStoreId == null
                ? storeRepository.existsByBusiness_IdAndCode(businessId, code)
                : storeRepository.existsByBusiness_IdAndCodeAndIdNot(
                        businessId,
                        code,
                        excludingStoreId
                );

        if (exists) {
            throw new DuplicateStoreCodeException(
                    "Store code already exists in this business: " + code
            );
        }
    }

    private Store saveStore(Store store) {

        try {
            return storeRepository.saveAndFlush(store);
        } catch (DataIntegrityViolationException exception) {
            if(DatabaseConstraintException.isStoreCodeUniqueConstraintViolation(exception)){
                throw new DuplicateStoreCodeException(
                        "Store code already exists in this business: "
                                + store.getCode()
                );
            }
            throw exception;
        }
    }

    private String normalizeRequired(String value) {

        return value.trim();
    }

    private String normalizeCode(String code) {

        String normalizedCode = code.trim().toUpperCase(Locale.ROOT);
        if(normalizedCode.length() > 50){
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The store code must not exceed 50 characters");
        }
        return normalizedCode;
    }

    private String normalizeOptional(String value) {

        if (value == null) {
            return null;
        }

        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
