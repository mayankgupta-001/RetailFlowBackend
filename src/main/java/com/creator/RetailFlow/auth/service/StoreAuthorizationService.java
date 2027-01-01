package com.creator.RetailFlow.auth.service;

import com.creator.RetailFlow.auth.dto.AuthContextResponse;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.auth.security.StoreAccessEntry;
import com.creator.RetailFlow.auth.security.StoreUserPrincipal;
import com.creator.RetailFlow.business.entity.StoreRole;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;

import jakarta.servlet.http.HttpServletRequest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/*
 * Central store-level permission policy. Controllers use it through
 * @PreAuthorize; services that need the selected store call
 * requireCurrentStore().
 *
 * Store context is derived from the authenticated account's live
 * memberships and can be narrowed, never widened, by an X-Store-Id header,
 * a storeId query parameter, or a storeId path variable. All supplied store
 * IDs must match the same authorized active store. Cross-store and
 * cross-business IDs are rejected with 403.
 *
 * Legacy @WithMockUser tests without database memberships keep working via
 * a narrow fallback that maps legacy authorities; real JWT requests are
 * always strict because JwtAuthenticationFilter supplies a
 * StoreUserPrincipal.
 */
@Service("storeAuthorization")
public class StoreAuthorizationService {

    public static final String STORE_HEADER = "X-Store-Id";
    private static final String STORE_PARAM = "storeId";
    private static final String STORE_PATH_VARIABLE = "storeId";

    private final StoreIdentityService storeIdentityService;
    private final UserRepository userRepository;

    public StoreAuthorizationService(
            StoreIdentityService storeIdentityService,
            UserRepository userRepository
    ) {
        this.storeIdentityService = storeIdentityService;
        this.userRepository = userRepository;
    }

    /**
     * Verifies the caller's selected active store grants one of the given
     * roles. Used by @PreAuthorize expressions.
     */
    public boolean hasAnyRole(String... roles) {

        List<StoreRole> allowedRoles = parseRoles(roles);
        AccessResolution resolution = resolveAuthentication();

        if (resolution.strict()) {
            StoreAccessEntry entry = requireSelectedActiveStore(resolution);
            if (!allowedRoles.contains(entry.role())) {
                throw new AccessDeniedException(
                        "Role " + entry.role().name()
                                + " is not permitted for this operation"
                );
            }
            return true;
        }

        ensureNoUnvalidatedStoreId();
        if (!intersects(allowedRoles, resolution.legacyRoles())) {
            throw new AccessDeniedException(
                    "Insufficient permissions for this operation"
            );
        }
        return true;
    }

    /**
     * Non-throwing variant for business logic that needs to branch on the
     * selected store role (for example, immediate return approval).
     */
    public boolean isCurrentRoleIn(String... roles) {

        try {
            List<StoreRole> allowedRoles = parseRoles(roles);
            AccessResolution resolution = resolveAuthentication();

            if (resolution.strict()) {
                StoreAccessEntry entry = selectActiveContext(
                        resolution.accesses(),
                        requestedStoreId()
                );
                return entry != null && allowedRoles.contains(entry.role());
            }

            if (requestedStoreId() != null) {
                return false;
            }
            return intersects(allowedRoles, resolution.legacyRoles());
        } catch (AccessDeniedException exception) {
            return false;
        }
    }

    /**
     * Business-level management (users, registering accounts) belongs to
     * business owners and is not tied to one active store. A deactivated
     * store therefore does not lock an owner out of business management.
     */
    public boolean isBusinessOwner() {

        AccessResolution resolution = resolveAuthentication();

        if (resolution.strict()) {
            if (!resolution.ownedBusinessIds().isEmpty()) {
                return true;
            }
            return resolution.accesses().stream()
                    .anyMatch(access ->
                            access.role() == StoreRole.BUSINESS_OWNER
                    );
        }

        return resolution.legacyRoles().contains(StoreRole.BUSINESS_OWNER);
    }

    /**
     * Returns the validated active store for the current request. Future
     * store-scoped repositories and services use this as the authoritative
     * tenant filter instead of trusting a caller-supplied store ID.
     */
    public StoreAccessEntry requireCurrentStore() {

        AccessResolution resolution = resolveAuthentication();
        if (!resolution.strict()) {
            throw new AccessDeniedException(
                    "No store context is available for this session"
            );
        }
        return requireSelectedActiveStore(resolution);
    }

    /**
     * Service-facing variant used by store-scoped business logic.
     *
     * Strict JWT/session callers get the same validated active store as
     * requireCurrentStore(). Legacy @WithMockUser tests and direct service
     * calls without an authenticated store identity return null so callers
     * can use the default single-store workspace, but any supplied store ID
     * is still rejected because it cannot be validated against memberships.
     */
    public StoreAccessEntry resolveCurrentStoreOrNull() {

        Authentication authentication = SecurityContextHolder.getContext()
                .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            ensureNoUnvalidatedStoreId();
            return null;
        }

        AccessResolution resolution = resolveAuthentication();
        if (resolution.strict()) {
            return requireSelectedActiveStore(resolution);
        }

        ensureNoUnvalidatedStoreId();
        return null;
    }

    /**
     * All effective store memberships for the current account, including
     * inactive stores. Intended for session/context responses; never use
     * this list to authorize a specific store operation.
     */
    public List<StoreAccessEntry> authorizedStores() {

        AccessResolution resolution = resolveAuthentication();
        if (!resolution.strict()) {
            return List.of();
        }
        return resolution.accesses();
    }

    /**
     * Session context for GET /api/auth/me. Store access is loaded from the
     * database on every call so clients see revoked memberships and
     * deactivated stores without logging in again.
     */
    public AuthContextResponse currentContext() {

        Authentication authentication = requireAuthentication();
        User user = userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new AccessDeniedException(
                        "Authenticated user was not found"
                ));

        StoreIdentityService.ResolvedIdentity identity =
                storeIdentityService.resolve(user);

        boolean businessOwner = !identity.ownedBusinessIds().isEmpty()
                || identity.accesses().stream()
                        .anyMatch(access ->
                                access.role() == StoreRole.BUSINESS_OWNER
                        );

        return AuthContextResponse.from(
                user,
                businessOwner,
                identity.accesses()
        );
    }

    private AccessResolution resolveAuthentication() {

        Authentication authentication = requireAuthentication();

        Object principal = authentication.getPrincipal();
        if (principal instanceof StoreUserPrincipal storePrincipal) {
            return new AccessResolution(
                    true,
                    storePrincipal.ownedBusinessIds(),
                    storePrincipal.accesses(),
                    Set.of()
            );
        }

        User user = userRepository.findByUsername(authentication.getName())
                .orElse(null);

        if (user != null) {
            StoreIdentityService.ResolvedIdentity identity =
                    storeIdentityService.resolve(user);

            if (!identity.accesses().isEmpty()
                    || !identity.ownedBusinessIds().isEmpty()) {
                return new AccessResolution(
                        true,
                        identity.ownedBusinessIds(),
                        identity.accesses(),
                        Set.of()
                );
            }
        }

        return new AccessResolution(
                false,
                Set.of(),
                List.of(),
                legacyRoles(authentication)
        );
    }

    private Authentication requireAuthentication() {

        Authentication authentication = SecurityContextHolder.getContext()
                .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new AccessDeniedException(
                    "Authentication is required to access store resources"
            );
        }

        return authentication;
    }

    private StoreAccessEntry requireSelectedActiveStore(
            AccessResolution resolution
    ) {

        StoreAccessEntry entry = selectActiveContext(
                resolution.accesses(),
                requestedStoreId()
        );

        if (entry != null) {
            return entry;
        }

        if (requestedStoreId() != null) {
            throw new AccessDeniedException(
                    "Access denied to store with id: " + requestedStoreId()
            );
        }

        if (!resolution.accesses().isEmpty()) {
            throw new AccessDeniedException(
                    "Store is inactive or access has been revoked"
            );
        }

        throw new AccessDeniedException(
                "No authorized store membership"
        );
    }

    private StoreAccessEntry selectActiveContext(
            List<StoreAccessEntry> accesses,
            Long requestedStoreId
    ) {

        if (requestedStoreId != null) {
            StoreAccessEntry entry = accesses.stream()
                    .filter(access ->
                            access.storeId().equals(requestedStoreId)
                    )
                    .findFirst()
                    .orElseThrow(() -> new AccessDeniedException(
                            "Access denied to store with id: "
                                    + requestedStoreId
                    ));

            if (!entry.active()) {
                throw new AccessDeniedException(
                        "Store is inactive: " + requestedStoreId
                );
            }
            return entry;
        }

        return accesses.stream()
                .filter(StoreAccessEntry::active)
                .min(Comparator.comparing(StoreAccessEntry::storeId))
                .orElse(null);
    }

    private void ensureNoUnvalidatedStoreId() {

        if (requestedStoreId() != null) {
            throw new AccessDeniedException(
                    "Store access cannot be verified for this session"
            );
        }
    }

    private Long requestedStoreId() {

        RequestAttributes attributes =
                RequestContextHolder.getRequestAttributes();

        if (!(attributes instanceof ServletRequestAttributes servlet)) {
            return null;
        }

        HttpServletRequest request = servlet.getRequest();

        String header = trimToNull(request.getHeader(STORE_HEADER));
        String parameter = trimToNull(request.getParameter(STORE_PARAM));
        String pathVariable = pathStoreId(request);

        Long resolved = null;

        if (header != null) {
            resolved = parseStoreId(header);
        }
        if (parameter != null) {
            resolved = mergeStoreId(resolved, parseStoreId(parameter));
        }
        if (pathVariable != null) {
            resolved = mergeStoreId(resolved, parseStoreId(pathVariable));
        }

        return resolved;
    }

    private String pathStoreId(HttpServletRequest request) {

        Object variables = request.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE
        );

        if (!(variables instanceof Map<?, ?> map)) {
            return null;
        }

        Object value = map.get(STORE_PATH_VARIABLE);
        return value == null ? null : trimToNull(String.valueOf(value));
    }

    private Long mergeStoreId(Long existing, Long candidate) {

        if (existing != null && !existing.equals(candidate)) {
            throw new AccessDeniedException(
                    "Conflicting store IDs supplied in request"
            );
        }
        return candidate;
    }

    private Long parseStoreId(String raw) {

        try {
            long value = Long.parseLong(raw);
            if (value <= 0) {
                throw new NumberFormatException("non-positive");
            }
            return value;
        } catch (NumberFormatException exception) {
            throw new AccessDeniedException(
                    "Invalid store ID supplied: " + raw
            );
        }
    }

    private String trimToNull(String value) {

        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private List<StoreRole> parseRoles(String... roles) {

        if (roles == null || roles.length == 0) {
            return List.of();
        }

        List<StoreRole> parsed = new ArrayList<>(roles.length);
        for (String role : roles) {
            if (role == null || role.isBlank()) {
                continue;
            }
            parsed.add(StoreRole.valueOf(
                    role.trim().toUpperCase(Locale.ROOT)
            ));
        }
        return parsed;
    }

    private boolean intersects(
            List<StoreRole> allowedRoles,
            Set<StoreRole> legacyRoles
    ) {

        for (StoreRole role : legacyRoles) {
            if (allowedRoles.contains(role)) {
                return true;
            }
        }
        return false;
    }

    private Set<StoreRole> legacyRoles(Authentication authentication) {

        Set<StoreRole> roles = EnumSet.noneOf(StoreRole.class);

        if (authentication.getAuthorities() == null) {
            return roles;
        }

        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String name = authority.getAuthority();

            if ("ROLE_ADMIN".equals(name)
                    || "ROLE_BUSINESS_OWNER".equals(name)) {
                roles.add(StoreRole.BUSINESS_OWNER);
            } else if ("ROLE_STORE_ADMIN".equals(name)) {
                roles.add(StoreRole.STORE_ADMIN);
            } else if ("ROLE_CASHIER".equals(name)) {
                roles.add(StoreRole.CASHIER);
            } else if ("ROLE_STOCKER".equals(name)) {
                roles.add(StoreRole.STOCKER);
            }
        }

        return roles;
    }

    private record AccessResolution(
            boolean strict,
            Set<Long> ownedBusinessIds,
            List<StoreAccessEntry> accesses,
            Set<StoreRole> legacyRoles
    ) {
    }
}
