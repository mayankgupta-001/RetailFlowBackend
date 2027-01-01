package com.creator.RetailFlow.business.service;

import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.business.dto.CreateStoreMembershipRequest;
import com.creator.RetailFlow.business.dto.UpdateStoreMembershipRequest;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.entity.StoreMembership;
import com.creator.RetailFlow.business.entity.StoreRole;
import com.creator.RetailFlow.business.repository.StoreMembershipRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import com.creator.RetailFlow.exception.DuplicateStoreMembershipException;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/*
 * Store membership management is derived from the authenticated account,
 * never from a caller-supplied store role or business ID. A business owner
 * may manage STORE_ADMIN, CASHIER, and STOCKER memberships on their stores;
 * a STORE_ADMIN may manage only CASHIER and STOCKER memberships on the
 * store they administer. BUSINESS_OWNER is tied to business ownership and
 * cannot be granted, changed, or removed through this API.
 */
@Service
public class StoreMembershipService {

    private final StoreRepository storeRepository;
    private final StoreMembershipRepository storeMembershipRepository;
    private final UserRepository userRepository;

    public StoreMembershipService(
            StoreRepository storeRepository,
            StoreMembershipRepository storeMembershipRepository,
            UserRepository userRepository
    ) {
        this.storeRepository = storeRepository;
        this.storeMembershipRepository = storeMembershipRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<StoreMembership> list(Long storeId) {

        Store store = getStore(storeId);
        User actor = currentUser();
        resolveAccess(store, actor);

        return storeMembershipRepository
                .findByStore_IdOrderByUser_UsernameAsc(storeId);
    }

    @Transactional
    public StoreMembership assign(
            Long storeId,
            CreateStoreMembershipRequest request
    ) {

        Store store = getStore(storeId);
        User actor = currentUser();
        ActorAccess access = resolveAccess(store, actor);

        StoreRole role = requireRole(request.getRole());
        ensureRoleAssignable(access, role);

        String username = normalizeUsername(request.getUsername());
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "User not found with username: " + username
                ));

        if (storeMembershipRepository.existsByUser_IdAndStore_Id(
                user.getId(),
                storeId
        )) {
            throw new DuplicateStoreMembershipException(
                    "User already has a membership in this store: "
                            + username
            );
        }

        StoreMembership membership = new StoreMembership();
        membership.setUser(user);
        membership.setStore(store);
        membership.setRole(role);

        return storeMembershipRepository.saveAndFlush(membership);
    }

    @Transactional
    public StoreMembership updateRole(
            Long storeId,
            Long membershipId,
            UpdateStoreMembershipRequest request
    ) {

        Store store = getStore(storeId);
        User actor = currentUser();
        ActorAccess access = resolveAccess(store, actor);

        StoreMembership membership = getMembership(storeId, membershipId);
        StoreRole role = requireRole(request.getRole());

        ensureRoleManageable(access, membership.getRole());
        ensureRoleAssignable(access, role);

        membership.setRole(role);

        return storeMembershipRepository.saveAndFlush(membership);
    }

    @Transactional
    public void remove(Long storeId, Long membershipId) {

        Store store = getStore(storeId);
        User actor = currentUser();
        ActorAccess access = resolveAccess(store, actor);

        StoreMembership membership = getMembership(storeId, membershipId);
        ensureRoleManageable(access, membership.getRole());

        storeMembershipRepository.delete(membership);
        storeMembershipRepository.flush();
    }

    private Store getStore(Long storeId) {

        return storeRepository.findById(storeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Store not found with id: " + storeId
                ));
    }

    private StoreMembership getMembership(Long storeId, Long membershipId) {

        return storeMembershipRepository
                .findByIdAndStore_Id(membershipId, storeId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Store membership not found with id: " + membershipId
                ));
    }

    private User currentUser() {

        Authentication authentication = SecurityContextHolder.getContext()
                .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new AccessDeniedException(
                    "Authentication is required to manage store memberships"
            );
        }

        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new AccessDeniedException(
                        "Authenticated user was not found"
                ));
    }

    private ActorAccess resolveAccess(Store store, User actor) {

        User owner = store.getBusiness().getOwner();

        if (owner != null && owner.getId().equals(actor.getId())) {
            return ActorAccess.BUSINESS_OWNER;
        }

        StoreMembership membership = storeMembershipRepository
                .findByUser_IdAndStore_Id(actor.getId(), store.getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Store not found with id: " + store.getId()
                ));

        if (membership.getRole() == StoreRole.BUSINESS_OWNER) {
            return ActorAccess.BUSINESS_OWNER;
        }

        if (membership.getRole() == StoreRole.STORE_ADMIN) {
            if (!store.isActive()) {
                throw new AccessDeniedException("Store is inactive");
            }
            return ActorAccess.STORE_ADMIN;
        }

        throw new AccessDeniedException(
                "Only a business owner or store admin can manage store "
                        + "memberships"
        );
    }

    private StoreRole requireRole(StoreRole role) {

        if (role == null) {
            throw new IllegalArgumentException("Role is required");
        }

        return role;
    }

    private String normalizeUsername(String username) {

        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username is required");
        }

        return username.trim();
    }

    private void ensureRoleAssignable(ActorAccess access, StoreRole role) {

        if (role == StoreRole.BUSINESS_OWNER) {
            throw new AccessDeniedException(
                    "Business owner role is managed through business ownership"
            );
        }

        if (access == ActorAccess.STORE_ADMIN
                && role != StoreRole.CASHIER
                && role != StoreRole.STOCKER) {
            throw new AccessDeniedException(
                    "Store admins can only manage CASHIER and STOCKER "
                            + "memberships"
            );
        }
    }

    private void ensureRoleManageable(ActorAccess access, StoreRole role) {

        if (role == StoreRole.BUSINESS_OWNER) {
            throw new AccessDeniedException(
                    "Business owner membership cannot be changed or removed "
                            + "here"
            );
        }

        if (access == ActorAccess.STORE_ADMIN
                && role != StoreRole.CASHIER
                && role != StoreRole.STOCKER) {
            throw new AccessDeniedException(
                    "Store admins can only manage CASHIER and STOCKER "
                            + "memberships"
            );
        }
    }

    private enum ActorAccess {
        BUSINESS_OWNER,
        STORE_ADMIN
    }
}
