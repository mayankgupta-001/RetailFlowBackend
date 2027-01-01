package com.creator.RetailFlow.business.service;

import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.business.dto.CreateStoreRequest;
import com.creator.RetailFlow.business.dto.UpdateStoreRequest;
import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.entity.StoreMembership;
import com.creator.RetailFlow.business.entity.StoreRole;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreMembershipRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import com.creator.RetailFlow.exception.DuplicateStoreCodeException;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;

/*
 * Store management is scoped to the business owned by the signed-in user.
 * A store that belongs to another business is reported as not found so the
 * API does not reveal that it exists.
 */
@Service
public class StoreService {

    private static final String STORE_CODE_UNIQUE_CONSTRAINT =
            "uq_stores_business_code";
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";
    private static final int MAX_NAME_LENGTH = 255;
    private static final int MAX_CODE_LENGTH = 50;
    private static final int MAX_PHONE_LENGTH = 20;

    private final BusinessRepository businessRepository;
    private final StoreRepository storeRepository;
    private final StoreMembershipRepository storeMembershipRepository;
    private final UserRepository userRepository;

    public StoreService(
            BusinessRepository businessRepository,
            StoreRepository storeRepository,
            StoreMembershipRepository storeMembershipRepository,
            UserRepository userRepository
    ) {
        this.businessRepository = businessRepository;
        this.storeRepository = storeRepository;
        this.storeMembershipRepository = storeMembershipRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public Store create(CreateStoreRequest request) {

        Business business = currentOwnerBusiness();
        String name = normalizeStoreName(request.getName());
        String code = normalizeStoreCode(request.getCode());
        String address = normalizeAddress(request.getAddress());
        String phone = normalizePhone(request.getPhone());

        ensureCodeAvailable(business.getId(), code, null);

        Store store = new Store();
        store.setBusiness(business);
        store.setName(name);
        store.setCode(code);
        store.setAddress(address);
        store.setPhone(phone);
        store.setActive(true);

        Store saved = saveStore(store);
        assignOwnerMembership(saved, business);
        return saved;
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
        String name = normalizeStoreName(request.getName());
        String code = normalizeStoreCode(request.getCode());
        String address = normalizeAddress(request.getAddress());
        String phone = normalizePhone(request.getPhone());

        ensureCodeAvailable(
                store.getBusiness().getId(),
                code,
                store.getId()
        );

        store.setName(name);
        store.setCode(code);
        store.setAddress(address);
        store.setPhone(phone);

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

    private void assignOwnerMembership(Store store, Business business) {

        StoreMembership membership = new StoreMembership();
        membership.setUser(business.getOwner());
        membership.setStore(store);
        membership.setRole(StoreRole.BUSINESS_OWNER);
        storeMembershipRepository.save(membership);
    }

    private Store saveStore(Store store) {

        try {
            return storeRepository.saveAndFlush(store);
        } catch (DataIntegrityViolationException exception) {
            if (isStoreCodeUniqueViolation(exception)) {
                throw new DuplicateStoreCodeException(
                        "Store code already exists in this business: "
                                + store.getCode()
                );
            }
            throw exception;
        }
    }

    private boolean isStoreCodeUniqueViolation(
            DataIntegrityViolationException exception
    ) {

        Throwable current = exception;

        while (current != null) {
            if (current instanceof ConstraintViolationException violation
                    && STORE_CODE_UNIQUE_CONSTRAINT.equalsIgnoreCase(
                            violation.getConstraintName()
                    )) {
                return hasUniqueViolationSqlStateOrUnavailable(
                        violation.getSQLException()
                );
            }

            if (current instanceof SQLException sqlException
                    && UNIQUE_VIOLATION_SQL_STATE.equals(
                            sqlException.getSQLState()
                    )
                    && messageContainsStoreCodeConstraint(
                            sqlException.getMessage()
                    )) {
                return true;
            }

            current = current.getCause();
        }

        return false;
    }

    private boolean hasUniqueViolationSqlStateOrUnavailable(
            SQLException sqlException
    ) {

        if (sqlException == null) {
            return true;
        }

        String sqlState = sqlException.getSQLState();

        return sqlState == null
                || UNIQUE_VIOLATION_SQL_STATE.equals(sqlState);
    }

    private boolean messageContainsStoreCodeConstraint(String message) {

        return message != null
                && message.toLowerCase(Locale.ROOT).contains(
                        STORE_CODE_UNIQUE_CONSTRAINT
                );
    }

    private String normalizeStoreName(String value) {

        String name = value == null ? "" : value.trim();

        if (name.isEmpty()) {
            throw new IllegalArgumentException("Store name is required");
        }

        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "Store name must be at most "
                            + MAX_NAME_LENGTH + " characters"
            );
        }

        return name;
    }

    private String normalizeStoreCode(String value) {

        String code = value == null
                ? ""
                : value.trim().toUpperCase(Locale.ROOT);

        if (code.isEmpty()) {
            throw new IllegalArgumentException("Store code is required");
        }

        if (code.length() > MAX_CODE_LENGTH) {
            throw new IllegalArgumentException(
                    "Store code must be at most "
                            + MAX_CODE_LENGTH + " characters"
            );
        }

        return code;
    }

    private String normalizeAddress(String value) {

        if (value == null) {
            return null;
        }

        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String normalizePhone(String value) {

        if (value == null) {
            return null;
        }

        String trimmed = value.trim();

        if (trimmed.isEmpty()) {
            return null;
        }

        if (trimmed.length() > MAX_PHONE_LENGTH) {
            throw new IllegalArgumentException(
                    "Phone must be at most "
                            + MAX_PHONE_LENGTH + " characters"
            );
        }

        return trimmed;
    }
}
