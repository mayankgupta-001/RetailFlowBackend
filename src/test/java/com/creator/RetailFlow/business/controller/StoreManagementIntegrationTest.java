package com.creator.RetailFlow.business.controller;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.business.dto.CreateStoreRequest;
import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import com.creator.RetailFlow.business.service.StoreService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * End-to-end H2 coverage for issue #58: business owners can create,
 * list, retrieve, update, activate, and deactivate their own stores,
 * while other businesses and non-owners are kept out.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StoreManagementIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BusinessRepository businessRepository;

    @Autowired
    private StoreRepository storeRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private StoreService storeService;

    @Test
    void ownerCanCreateListRetrieveAndUpdateOwnStores() throws Exception {

        User owner = createUser("store-owner-1", Role.ADMIN);
        Business business = createBusiness("Acme Retail", owner);

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-1").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "  Main Store  ",
                                  "code": " main ",
                                  "address": "  12 Main Street, Kolkata  ",
                                  "phone": " 9876543210 "
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name").value("Main Store"))
                .andExpect(jsonPath("$.code").value("MAIN"))
                .andExpect(jsonPath("$.address")
                        .value("12 Main Street, Kolkata"))
                .andExpect(jsonPath("$.phone").value("9876543210"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-1").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Branch Store",
                                  "code": "branch",
                                  "address": "24 Park Street",
                                  "phone": "+91 98765 43210"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("BRANCH"))
                .andExpect(jsonPath("$.phone").value("+91 98765 43210"));

        Store mainStore = storeRepository.findByBusiness_IdAndCode(
                business.getId(),
                "MAIN"
        ).orElseThrow();
        Long mainId = mainStore.getId();

        assertThat(mainStore.getBusiness().getId())
                .isEqualTo(business.getId());
        assertThat(mainStore.getBusiness().getOwner().getId())
                .isEqualTo(owner.getId());

        mockMvc.perform(get("/api/stores")
                        .with(user("store-owner-1").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("Branch Store"))
                .andExpect(jsonPath("$[0].code").value("BRANCH"))
                .andExpect(jsonPath("$[1].name").value("Main Store"))
                .andExpect(jsonPath("$[1].code").value("MAIN"));

        mockMvc.perform(get("/api/stores/{id}", mainId)
                        .with(user("store-owner-1").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(mainId))
                .andExpect(jsonPath("$.name").value("Main Store"))
                .andExpect(jsonPath("$.code").value("MAIN"))
                .andExpect(jsonPath("$.address")
                        .value("12 Main Street, Kolkata"))
                .andExpect(jsonPath("$.phone").value("9876543210"))
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(put("/api/stores/{id}", mainId)
                        .with(user("store-owner-1").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "  Main Store Renamed  ",
                                  "code": " main-2 ",
                                  "address": "   ",
                                  "phone": ""
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(mainId))
                .andExpect(jsonPath("$.name").value("Main Store Renamed"))
                .andExpect(jsonPath("$.code").value("MAIN-2"))
                .andExpect(jsonPath("$.address").value(nullValue()))
                .andExpect(jsonPath("$.phone").value(nullValue()))
                .andExpect(jsonPath("$.active").value(true));

        Store updated = reloadStore(mainId);

        assertThat(updated.getName()).isEqualTo("Main Store Renamed");
        assertThat(updated.getCode()).isEqualTo("MAIN-2");
        assertThat(updated.getAddress()).isNull();
        assertThat(updated.getPhone()).isNull();
        assertThat(updated.isActive()).isTrue();
    }

    @Test
    void duplicateStoreCodeIsRejectedWithinBusinessButAllowedAcrossBusinesses()
            throws Exception {

        User ownerA = createUser("store-owner-dupe-a", Role.ADMIN);
        Business acme = createBusiness("Acme Retail", ownerA);
        User ownerB = createUser("store-owner-dupe-b", Role.ADMIN);
        Business beta = createBusiness("Beta Traders", ownerB);

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-dupe-a").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Acme Main",
                                  "code": "MAIN"
                                }
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-dupe-a").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Acme Duplicate",
                                  "code": " main "
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error")
                        .value("Store code already exists in this business: MAIN"));

        assertThat(storeRepository.findByBusiness_IdOrderByNameAsc(
                acme.getId()
        )).hasSize(1);

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-dupe-a").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Acme Branch",
                                  "code": "BRANCH"
                                }
                                """))
                .andExpect(status().isCreated());

        Store branch = storeRepository.findByBusiness_IdAndCode(
                acme.getId(),
                "BRANCH"
        ).orElseThrow();

        mockMvc.perform(put("/api/stores/{id}", branch.getId())
                        .with(user("store-owner-dupe-a").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Acme Branch",
                                  "code": "main"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error")
                        .value("Store code already exists in this business: MAIN"));

        assertThat(reloadStore(branch.getId()).getCode())
                .isEqualTo("BRANCH");

        // Keeping a store's own code on update is not a duplicate.
        Store main = storeRepository.findByBusiness_IdAndCode(
                acme.getId(),
                "MAIN"
        ).orElseThrow();

        mockMvc.perform(put("/api/stores/{id}", main.getId())
                        .with(user("store-owner-dupe-a").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Acme Main Updated",
                                  "code": "main"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("MAIN"));

        // Another business may reuse the same store code.
        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-dupe-b").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Beta Main",
                                  "code": "MAIN"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("MAIN"));

        Store betaMain = storeRepository.findByBusiness_IdAndCode(
                beta.getId(),
                "MAIN"
        ).orElseThrow();
        assertThat(betaMain.getBusiness().getId()).isEqualTo(beta.getId());
    }

    @Test
    void deactivatedStoreIsPreservedAndCanBeReactivated() throws Exception {

        User owner = createUser("store-owner-status", Role.ADMIN);
        Business business = createBusiness("Status Retail", owner);
        Store store = createStore(
                business,
                "Status Store",
                "STATUS",
                "12 Main Street",
                "9876543210",
                true
        );
        Long storeId = store.getId();

        mockMvc.perform(patch("/api/stores/{id}/status", storeId)
                        .with(user("store-owner-status").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "active": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(storeId))
                .andExpect(jsonPath("$.name").value("Status Store"))
                .andExpect(jsonPath("$.code").value("STATUS"))
                .andExpect(jsonPath("$.address").value("12 Main Street"))
                .andExpect(jsonPath("$.phone").value("9876543210"))
                .andExpect(jsonPath("$.active").value(false));

        Store deactivated = reloadStore(storeId);
        assertThat(deactivated.isActive()).isFalse();
        assertThat(deactivated.getName()).isEqualTo("Status Store");
        assertThat(deactivated.getCode()).isEqualTo("STATUS");
        assertThat(deactivated.getAddress()).isEqualTo("12 Main Street");
        assertThat(deactivated.getPhone()).isEqualTo("9876543210");

        mockMvc.perform(get("/api/stores")
                        .with(user("store-owner-status").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(storeId))
                .andExpect(jsonPath("$[0].active").value(false));

        mockMvc.perform(get("/api/stores/{id}", storeId)
                        .with(user("store-owner-status").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(patch("/api/stores/{id}/status", storeId)
                        .with(user("store-owner-status").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "active": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        assertThat(reloadStore(storeId).isActive()).isTrue();
    }

    @Test
    void otherBusinessUsersAndNonOwnersCannotManageStores() throws Exception {

        User ownerA = createUser("store-owner-isolation-a", Role.ADMIN);
        Business acme = createBusiness("Isolation Acme", ownerA);
        Store acmeStore = createStore(
                acme,
                "Acme Main",
                "MAIN",
                "12 Main Street",
                "9876543210",
                true
        );
        Long acmeStoreId = acmeStore.getId();

        User ownerB = createUser("store-owner-isolation-b", Role.ADMIN);
        Business beta = createBusiness("Isolation Beta", ownerB);
        Store betaStore = createStore(
                beta,
                "Beta Main",
                "MAIN",
                "99 Lake Road",
                "9000000000",
                true
        );

        createUser("store-cashier-isolation", Role.CASHIER);
        createUser("store-admin-no-business", Role.ADMIN);

        // Another business owner only sees their own stores.
        mockMvc.perform(get("/api/stores")
                        .with(user("store-owner-isolation-b")
                                .roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(betaStore.getId()))
                .andExpect(jsonPath("$[0].name").value("Beta Main"));

        mockMvc.perform(get("/api/stores/{id}", acmeStoreId)
                        .with(user("store-owner-isolation-b")
                                .roles("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error")
                        .value("Store not found with id: " + acmeStoreId));

        mockMvc.perform(put("/api/stores/{id}", acmeStoreId)
                        .with(user("store-owner-isolation-b")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Hijacked Store",
                                  "code": "HIJACK"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error")
                        .value("Store not found with id: " + acmeStoreId));

        mockMvc.perform(patch("/api/stores/{id}/status", acmeStoreId)
                        .with(user("store-owner-isolation-b")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "active": false
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error")
                        .value("Store not found with id: " + acmeStoreId));

        Store acmeAfterAttempts = reloadStore(acmeStoreId);
        assertThat(acmeAfterAttempts.getName()).isEqualTo("Acme Main");
        assertThat(acmeAfterAttempts.getCode()).isEqualTo("MAIN");
        assertThat(acmeAfterAttempts.isActive()).isTrue();

        // A store created by the second owner belongs to their business.
        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-isolation-b")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Beta Branch",
                                  "code": "BRANCH"
                                }
                                """))
                .andExpect(status().isCreated());

        assertThat(storeRepository.findByBusiness_IdAndCode(
                beta.getId(),
                "BRANCH"
        )).isPresent();
        assertThat(storeRepository.findByBusiness_IdAndCode(
                acme.getId(),
                "BRANCH"
        )).isEmpty();

        // Cashiers and admins without an owned business are not owners.
        for (String username : List.of(
                "store-cashier-isolation",
                "store-admin-no-business"
        )) {
            String role = username.contains("cashier") ? "CASHIER" : "ADMIN";

            mockMvc.perform(get("/api/stores")
                            .with(user(username).roles(role)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error")
                            .value("Only a business owner can manage stores"));

            mockMvc.perform(post("/api/stores")
                            .with(user(username).roles(role))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "name": "Forbidden Store",
                                      "code": "NOPE"
                                    }
                                    """))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error")
                            .value("Only a business owner can manage stores"));

            mockMvc.perform(get("/api/stores/{id}", acmeStoreId)
                            .with(user(username).roles(role)))
                    .andExpect(status().isForbidden());

            mockMvc.perform(put("/api/stores/{id}", acmeStoreId)
                            .with(user(username).roles(role))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "name": "Forbidden Update",
                                      "code": "NOPE"
                                    }
                                    """))
                    .andExpect(status().isForbidden());

            mockMvc.perform(patch("/api/stores/{id}/status", acmeStoreId)
                            .with(user(username).roles(role))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "active": false
                                    }
                                    """))
                    .andExpect(status().isForbidden());
        }

        // A signed-in principal with no matching account is also rejected.
        mockMvc.perform(get("/api/stores")
                        .with(user("store-missing-account").roles("ADMIN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error")
                        .value("Authenticated user was not found"));
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {

        mockMvc.perform(get("/api/stores"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/stores")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Anonymous Store",
                                  "code": "ANON"
                                }
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidStorePayloadsAreRejected() throws Exception {

        User owner = createUser("store-owner-validation", Role.ADMIN);
        Business business = createBusiness("Validation Retail", owner);

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-validation")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "   ",
                                  "code": "MAIN"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString(
                        "name: Store name is required"
                )));

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-validation")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Main Store",
                                  "code": ""
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString(
                        "code: Store code is required"
                )));

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-validation")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Main Store",
                                  "code": "%s"
                                }
                                """.formatted("A".repeat(51))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString(
                        "code: Store code must be at most 50 characters"
                )));

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-validation")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "code": "MAIN"
                                }
                                """.formatted("N".repeat(256))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString(
                        "name: Store name must be at most 255 characters"
                )));

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-validation")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Main Store",
                                  "code": "MAIN",
                                  "phone": "not-a-phone"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("phone:")));

        assertThat(storeRepository.findByBusiness_IdOrderByNameAsc(
                business.getId()
        )).isEmpty();

        Store valid = createStore(
                business,
                "Valid Store",
                "VALID",
                "12 Main Street",
                "9876543210",
                true
        );

        mockMvc.perform(put("/api/stores/{id}", valid.getId())
                        .with(user("store-owner-validation")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "   ",
                                  "code": "VALID"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString(
                        "name: Store name is required"
                )));

        mockMvc.perform(patch("/api/stores/{id}/status", valid.getId())
                        .with(user("store-owner-validation")
                                .roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString(
                        "active: Active status is required"
                )));

        Store unchanged = reloadStore(valid.getId());
        assertThat(unchanged.getName()).isEqualTo("Valid Store");
        assertThat(unchanged.getCode()).isEqualTo("VALID");
        assertThat(unchanged.isActive()).isTrue();
    }

    @Test
    void shouldRejectCodeExceedingLimitAfterNormalization()
            throws Exception {

        User owner = createUser("store-owner-unicode", Role.ADMIN);
        Business business = createBusiness("Unicode Retail", owner);

        String code = "ß".repeat(50);

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-unicode").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                                "name": "Unicode Store",
                                "code": "%s"
                            }
                            """.formatted(code)))
                .andExpect(status().isBadRequest());

        assertThat(storeRepository.findByBusiness_IdOrderByNameAsc(
                business.getId()
        )).isEmpty();
    }

    @Test
    void shouldAcceptCodeWithExactly50NormalizedCharacters()
            throws Exception {

        User owner = createUser("store-owner-boundary", Role.ADMIN);
        Business business = createBusiness("Boundary Retail", owner);

        String code = "ß".repeat(25);
        String expectedCode = "SS".repeat(25);

        mockMvc.perform(post("/api/stores")
                        .with(user("store-owner-boundary").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                                "name": "Boundary Store",
                                "code": "%s"
                            }
                            """.formatted(code)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(expectedCode));

        assertThat(storeRepository.findByBusiness_IdAndCode(
                business.getId(),
                expectedCode
        )).isPresent();
    }

    @Test
    void shouldRejectCodeExceedingLimitAfterNormalizationDuringUpdate()
            throws Exception {

        User owner = createUser("store-owner-update-unicode", Role.ADMIN);
        Business business = createBusiness("Update Unicode Retail", owner);

        Store store = createStore(
                business,
                "Unicode Store",
                "ORIGINAL",
                "PQR Street",
                "9876543210",
                true
        );

        String code = "ß".repeat(50);

        mockMvc.perform(put("/api/stores/{id}", store.getId())
                        .with(user("store-owner-update-unicode").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                                "name": "Updated Store",
                                "code": "%s",
                                "address": "New Street",
                                "phone": "9876543210"
                            }
                            """.formatted(code)))
                .andExpect(status().isBadRequest());

        Store unchanged = reloadStore(store.getId());

        assertThat(unchanged.getCode()).isEqualTo("ORIGINAL");
        assertThat(unchanged.getName()).isEqualTo("Unicode Store");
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

    private Store createStore(
            Business business,
            String name,
            String code,
            String address,
            String phone,
            boolean active
    ) {

        Store store = new Store();
        store.setBusiness(business);
        store.setName(name);
        store.setCode(code);
        store.setAddress(address);
        store.setPhone(phone);
        store.setActive(active);

        return storeRepository.saveAndFlush(store);
    }

    private Store reloadStore(Long id) {

        storeRepository.flush();
        entityManager.clear();

        return storeRepository.findById(id).orElseThrow();
    }
}
