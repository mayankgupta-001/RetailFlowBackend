package com.creator.RetailFlow.auth.security;

import com.creator.RetailFlow.auth.entity.Role;

import java.security.Principal;
import java.util.List;
import java.util.Set;

/*
 * Authenticated identity resolved from a JWT on every request. Store
 * memberships are loaded live from the database rather than trusted from
 * the token, so role changes, revoked memberships, and deactivated stores
 * take effect immediately for already-issued tokens.
 */
public record StoreUserPrincipal(
        Long userId,
        String username,
        Role legacyRole,
        Set<Long> ownedBusinessIds,
        List<StoreAccessEntry> accesses
) implements Principal {

    public StoreUserPrincipal {
        ownedBusinessIds = Set.copyOf(ownedBusinessIds);
        accesses = List.copyOf(accesses);
    }

    @Override
    public String getName() {
        return username;
    }
}
