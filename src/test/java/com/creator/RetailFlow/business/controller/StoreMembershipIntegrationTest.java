package com.creator.RetailFlow.business.controller;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.entity.StoreMembership;
import com.creator.RetailFlow.business.entity.StoreRole;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreMembershipRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * End-to-end H2 coverage for issue #59: store-level memberships and role
 * assignments are scoped to the business owner or the store admin of the
 * target store, prevent privilege escalation, and leave legacy account
 * roles intact.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StoreMembershipIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BusinessRepository businessRepository;

    @Autowired
    private StoreRepository storeRepository;

    @Autowired
    private StoreMembershipRepository storeMembershipRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void businessOwnerCanManageMembershipsAndNewStoreGetsOwnerMembership()
            throws Exception {

        User owner = createUser("m-owner-1", Role.ADMIN);
        User storeAdmin = createUser("m-admin-1", Role.ADMIN);
        User cashier = createUser("m-cashier-1", Role.CASHIER);
        User stocker = createUser("m-stocker-1", Role.CASHIER);
        Business business = createBusiness("Membership Owner Retail", owner);

        mockMvc.perform(post("/api/stores")
                        .with(user("m-owner-1").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Membership Main Store",
                                  "code": "MEMBERSHIP-MAIN"
                                }
                                """))
                .andExpect(status().isCreated());

        Store store = storeRepository.findByBusiness_IdAndCode(
                business.getId(),
                "MEMBERSHIP-MAIN"
        ).orElseThrow();

        StoreMembership ownerMembership = storeMembershipRepository
                .findByUser_IdAndStore_Id(owner.getId(), store.getId())
                .orElseThrow();
        assertThat(ownerMembership.getRole())
                .isEqualTo(StoreRole.BUSINESS_OWNER);

        mockMvc.perform(get("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-1").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].storeId").value(store.getId()))
                .andExpect(jsonPath("$[0].userId").value(owner.getId()))
                .andExpect(jsonPath("$[0].username").value("m-owner-1"))
                .andExpect(jsonPath("$[0].role").value("BUSINESS_OWNER"));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-1").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "  m-admin-1  ",
                                  "role": "STORE_ADMIN"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.storeId").value(store.getId()))
                .andExpect(jsonPath("$.userId").value(storeAdmin.getId()))
                .andExpect(jsonPath("$.username").value("m-admin-1"))
                .andExpect(jsonPath("$.role").value("STORE_ADMIN"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-1").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-cashier-1",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CASHIER"));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-1").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-stocker-1",
                                  "role": "STOCKER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("STOCKER"));

        mockMvc.perform(get("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-1").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].username").value("m-admin-1"))
                .andExpect(jsonPath("$[1].username").value("m-cashier-1"))
                .andExpect(jsonPath("$[2].username").value("m-owner-1"))
                .andExpect(jsonPath("$[3].username").value("m-stocker-1"));

        StoreMembership cashierMembership = membershipOf(
                cashier.getId(),
                store.getId()
        );
        StoreMembership stockerMembership = membershipOf(
                stocker.getId(),
                store.getId()
        );

        mockMvc.perform(put(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        cashierMembership.getId()
                )
                        .with(user("m-owner-1").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "role": "STOCKER"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(cashierMembership.getId()))
                .andExpect(jsonPath("$.username").value("m-cashier-1"))
                .andExpect(jsonPath("$.role").value("STOCKER"));

        assertThat(membershipOf(cashier.getId(), store.getId()).getRole())
                .isEqualTo(StoreRole.STOCKER);

        mockMvc.perform(delete(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        stockerMembership.getId()
                )
                        .with(user("m-owner-1").roles("ADMIN")))
                .andExpect(status().isNoContent());

        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                stocker.getId(),
                store.getId()
        )).isFalse();

        mockMvc.perform(get("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-1").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void storeAdminCanManageOnlyCashierAndStockerInAssignedStore()
            throws Exception {

        User owner = createUser("m-owner-2", Role.ADMIN);
        User storeAdmin = createUser("m-admin-2", Role.CASHIER);
        User cashier = createUser("m-cashier-2", Role.CASHIER);
        User stocker = createUser("m-stocker-2", Role.CASHIER);
        User secondAdmin = createUser("m-admin-other-2", Role.ADMIN);
        Business business = createBusiness("Membership Admin Retail", owner);
        Store store = createStore(business, "Admin Store", "ADMIN-STORE");
        Store otherStore = createStore(business, "Other Store", "OTHER-STORE");
        StoreMembership ownerMembership = addMembership(
                owner,
                store,
                StoreRole.BUSINESS_OWNER
        );
        StoreMembership adminMembership = addMembership(
                storeAdmin,
                store,
                StoreRole.STORE_ADMIN
        );

        mockMvc.perform(get("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-admin-2").roles("CASHIER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-admin-2").roles("CASHIER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-cashier-2",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CASHIER"));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-admin-2").roles("CASHIER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-stocker-2",
                                  "role": "STOCKER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("STOCKER"));

        StoreMembership cashierMembership = membershipOf(
                cashier.getId(),
                store.getId()
        );
        StoreMembership stockerMembership = membershipOf(
                stocker.getId(),
                store.getId()
        );

        mockMvc.perform(put(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        cashierMembership.getId()
                )
                        .with(user("m-admin-2").roles("CASHIER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "role": "STOCKER"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("STOCKER"));

        mockMvc.perform(delete(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        stockerMembership.getId()
                )
                        .with(user("m-admin-2").roles("CASHIER")))
                .andExpect(status().isNoContent());

        // Store admins cannot grant STORE_ADMIN or BUSINESS_OWNER.
        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-admin-2").roles("CASHIER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-admin-other-2",
                                  "role": "STORE_ADMIN"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Store admins can only manage CASHIER and STOCKER "
                                + "memberships"
                ));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-admin-2").roles("CASHIER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-admin-other-2",
                                  "role": "BUSINESS_OWNER"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Business owner role is managed through business "
                                + "ownership"
                ));

        // Store admins cannot modify or remove STORE_ADMIN or owner rows.
        mockMvc.perform(put(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        adminMembership.getId()
                )
                        .with(user("m-admin-2").roles("CASHIER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        adminMembership.getId()
                )
                        .with(user("m-admin-2").roles("CASHIER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        ownerMembership.getId()
                )
                        .with(user("m-admin-2").roles("CASHIER")))
                .andExpect(status().isForbidden());

        assertThat(membershipOf(storeAdmin.getId(), store.getId()).getRole())
                .isEqualTo(StoreRole.STORE_ADMIN);
        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                secondAdmin.getId(),
                store.getId()
        )).isFalse();

        // A store admin cannot manage a store they were not assigned to.
        mockMvc.perform(get(
                        "/api/stores/{storeId}/memberships",
                        otherStore.getId()
                )
                        .with(user("m-admin-2").roles("CASHIER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(
                        "Store not found with id: " + otherStore.getId()
                ));

        mockMvc.perform(post(
                        "/api/stores/{storeId}/memberships",
                        otherStore.getId()
                )
                        .with(user("m-admin-2").roles("CASHIER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-cashier-2",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isNotFound());

        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                cashier.getId(),
                otherStore.getId()
        )).isFalse();
    }

    @Test
    void businessOwnerCannotGrantOrAlterBusinessOwnerMembership()
            throws Exception {

        User owner = createUser("m-owner-3", Role.ADMIN);
        User other = createUser("m-other-3", Role.CASHIER);
        Business business = createBusiness("Owner Guard Retail", owner);
        Store store = createStore(business, "Owner Guard Store", "OWNER-GUARD");
        StoreMembership ownerMembership = addMembership(
                owner,
                store,
                StoreRole.BUSINESS_OWNER
        );

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-3").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-other-3",
                                  "role": "BUSINESS_OWNER"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Business owner role is managed through business "
                                + "ownership"
                ));

        mockMvc.perform(put(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        ownerMembership.getId()
                )
                        .with(user("m-owner-3").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "role": "STORE_ADMIN"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Business owner membership cannot be changed or "
                                + "removed here"
                ));

        mockMvc.perform(delete(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        ownerMembership.getId()
                )
                        .with(user("m-owner-3").roles("ADMIN")))
                .andExpect(status().isForbidden());

        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                other.getId(),
                store.getId()
        )).isFalse();
        assertThat(membershipOf(owner.getId(), store.getId()).getRole())
                .isEqualTo(StoreRole.BUSINESS_OWNER);
    }

    @Test
    void usersCanBelongToMultipleStoresWithDifferentRolesAndLegacyRoleStays()
            throws Exception {

        User owner = createUser("m-owner-4", Role.ADMIN);
        User worker = createUser("m-worker-4", Role.CASHIER);
        Business business = createBusiness("Multi Store Member Retail", owner);
        Store main = createStore(business, "Main Store", "MAIN");
        Store branch = createStore(business, "Branch Store", "BRANCH");
        addMembership(owner, main, StoreRole.BUSINESS_OWNER);
        addMembership(owner, branch, StoreRole.BUSINESS_OWNER);

        mockMvc.perform(post("/api/stores/{storeId}/memberships", main.getId())
                        .with(user("m-owner-4").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-worker-4",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CASHIER"));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", branch.getId())
                        .with(user("m-owner-4").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-worker-4",
                                  "role": "STOCKER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("STOCKER"));

        entityManager.flush();
        entityManager.clear();

        List<StoreMembership> memberships = storeMembershipRepository
                .findByUser_IdOrderByStore_NameAsc(worker.getId());
        assertThat(memberships)
                .extracting(StoreMembership::getRole)
                .containsExactly(StoreRole.STOCKER, StoreRole.CASHIER);
        assertThat(userRepository.findById(worker.getId()).orElseThrow()
                .getRole()).isEqualTo(Role.CASHIER);

        mockMvc.perform(get("/api/stores/{storeId}/memberships", main.getId())
                        .with(user("m-owner-4").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("m-owner-4"))
                .andExpect(jsonPath("$[1].username").value("m-worker-4"))
                .andExpect(jsonPath("$[1].role").value("CASHIER"));

        mockMvc.perform(get("/api/stores/{storeId}/memberships", branch.getId())
                        .with(user("m-owner-4").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].username").value("m-worker-4"))
                .andExpect(jsonPath("$[1].role").value("STOCKER"));
    }

    @Test
    void unauthorizedAndCrossBusinessAccessIsRejected() throws Exception {

        User ownerA = createUser("m-owner-a", Role.ADMIN);
        User ownerB = createUser("m-owner-b", Role.ADMIN);
        User cashier = createUser("m-cashier-a", Role.CASHIER);
        User outsider = createUser("m-outsider", Role.ADMIN);
        Business businessA = createBusiness("Membership Isolation A", ownerA);
        Business businessB = createBusiness("Membership Isolation B", ownerB);
        Store storeA = createStore(businessA, "Alpha Store", "ALPHA");
        Store storeB = createStore(businessB, "Beta Store", "BETA");
        addMembership(ownerA, storeA, StoreRole.BUSINESS_OWNER);
        StoreMembership cashierMembership = addMembership(
                cashier,
                storeA,
                StoreRole.CASHIER
        );
        StoreMembership ownerBMembership = addMembership(
                ownerB,
                storeB,
                StoreRole.BUSINESS_OWNER
        );

        // Another business owner cannot see or modify this store's members.
        mockMvc.perform(get("/api/stores/{storeId}/memberships", storeA.getId())
                        .with(user("m-owner-b").roles("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(
                        "Store not found with id: " + storeA.getId()
                ));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", storeA.getId())
                        .with(user("m-owner-b").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-outsider",
                                  "role": "STORE_ADMIN"
                                }
                                """))
                .andExpect(status().isNotFound());

        // A membership from another store cannot be addressed through store A.
        mockMvc.perform(delete(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        storeA.getId(),
                        ownerBMembership.getId()
                )
                        .with(user("m-owner-b").roles("ADMIN")))
                .andExpect(status().isNotFound());

        // Cashiers and stockers cannot manage memberships of their own store.
        mockMvc.perform(get("/api/stores/{storeId}/memberships", storeA.getId())
                        .with(user("m-cashier-a").roles("CASHIER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Only a business owner or store admin can manage "
                                + "store memberships"
                ));

        mockMvc.perform(delete(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        storeA.getId(),
                        cashierMembership.getId()
                )
                        .with(user("m-cashier-a").roles("CASHIER")))
                .andExpect(status().isForbidden());

        // Unrelated signed-in users cannot discover the store either.
        mockMvc.perform(get("/api/stores/{storeId}/memberships", storeA.getId())
                        .with(user("m-outsider").roles("ADMIN")))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/stores/{storeId}/memberships", storeA.getId())
                        .with(user("m-missing-account").roles("ADMIN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Authenticated user was not found"
                ));

        mockMvc.perform(get("/api/stores/{storeId}/memberships", storeA.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/stores/{storeId}/memberships", storeA.getId()))
                .andExpect(status().isForbidden());

        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                outsider.getId(),
                storeA.getId()
        )).isFalse();
    }

    @Test
    void invalidAndDuplicateMembershipRequestsAreRejected() throws Exception {

        User owner = createUser("m-owner-5", Role.ADMIN);
        User assigned = createUser("m-assigned-5", Role.CASHIER);
        User candidate = createUser("m-candidate-5", Role.CASHIER);
        Business business = createBusiness("Membership Validation Retail", owner);
        Store store = createStore(business, "Validation Store", "VALIDATION");
        Store otherStore = createStore(business, "Other Validation", "OTHER-VALID");
        addMembership(owner, store, StoreRole.BUSINESS_OWNER);
        addMembership(owner, otherStore, StoreRole.BUSINESS_OWNER);
        StoreMembership assignedMembership = addMembership(
                assigned,
                store,
                StoreRole.CASHIER
        );

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-5").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-assigned-5",
                                  "role": "STOCKER"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value(
                        "User already has a membership in this store: "
                                + "m-assigned-5"
                ));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-5").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-unknown-user",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(
                        "User not found with username: m-unknown-user"
                ));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-5").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "   ",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString(
                        "username: Username is required"
                )));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-5").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-candidate-5"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString(
                        "role: Role is required"
                )));

        mockMvc.perform(post("/api/stores/{storeId}/memberships", store.getId())
                        .with(user("m-owner-5").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "m-candidate-5",
                                  "role": "MANAGER"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(
                        "Request body is missing, malformed, or contains an "
                                + "invalid value"
                ));

        mockMvc.perform(put(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        assignedMembership.getId()
                )
                        .with(user("m-owner-5").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "role": "MANAGER"
                                }
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        999_999L
                )
                        .with(user("m-owner-5").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "role": "STOCKER"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(
                        "Store membership not found with id: 999999"
                ));

        // A membership from one store cannot be updated through another store.
        mockMvc.perform(put(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        otherStore.getId(),
                        assignedMembership.getId()
                )
                        .with(user("m-owner-5").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "role": "STOCKER"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(
                        "Store membership not found with id: "
                                + assignedMembership.getId()
                ));

        mockMvc.perform(get("/api/stores/{storeId}/memberships", 999_999L)
                        .with(user("m-owner-5").roles("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(
                        "Store not found with id: 999999"
                ));

        assertThat(membershipOf(assigned.getId(), store.getId()).getRole())
                .isEqualTo(StoreRole.CASHIER);
        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                candidate.getId(),
                store.getId()
        )).isFalse();
        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                candidate.getId(),
                otherStore.getId()
        )).isFalse();
    }

    private User createUser(String username, Role role) {

        User user = new User();
        user.setUsername(username);
        user.setPasswordHash("hash-" + username);
        user.setRole(role);

        return userRepository.saveAndFlush(user);
    }

    private Business createBusiness(String name, User owner) {

        Business business = new Business();
        business.setName(name);
        business.setOwner(owner);

        return businessRepository.saveAndFlush(business);
    }

    private Store createStore(Business business, String name, String code) {

        Store store = new Store();
        store.setBusiness(business);
        store.setName(name);
        store.setCode(code);
        store.setActive(true);

        return storeRepository.saveAndFlush(store);
    }

    private StoreMembership addMembership(
            User user,
            Store store,
            StoreRole role
    ) {

        StoreMembership membership = new StoreMembership();
        membership.setUser(user);
        membership.setStore(store);
        membership.setRole(role);

        return storeMembershipRepository.saveAndFlush(membership);
    }

    private StoreMembership membershipOf(Long userId, Long storeId) {

        entityManager.flush();
        entityManager.clear();

        return storeMembershipRepository
                .findByUser_IdAndStore_Id(userId, storeId)
                .orElseThrow();
    }
}
