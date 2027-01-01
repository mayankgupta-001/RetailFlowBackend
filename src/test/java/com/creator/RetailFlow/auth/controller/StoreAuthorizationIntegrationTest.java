package com.creator.RetailFlow.auth.controller;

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
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * End-to-end JWT coverage for issue #60. Every request below authenticates
 * through /api/auth/login and carries a real bearer token so the live
 * membership resolution in JwtAuthenticationFilter is exercised instead of
 * the legacy @WithMockUser fallback used by older slice tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StoreAuthorizationIntegrationTest {

    private static final String PASSWORD = "secret123";
    private static final String STORE_HEADER = "X-Store-Id";
    private static final String REPORT_FROM = "2020-01-01T00:00:00";
    private static final String REPORT_TO = "2030-01-01T00:00:00";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BusinessRepository businessRepository;

    @Autowired
    private StoreRepository storeRepository;

    @Autowired
    private StoreMembershipRepository storeMembershipRepository;

    @Test
    void businessOwnerAccessesAllOwnedStoresButNotAnotherBusiness()
            throws Exception {

        User owner = createUser("auth-owner-1", Role.ADMIN);
        Business business = createBusiness("Owner Auth Retail", owner);
        Store main = createStore(
                business,
                "Owner Main",
                "OWNER-MAIN",
                true
        );
        Store branch = createStore(
                business,
                "Owner Branch",
                "OWNER-BRANCH",
                true
        );

        User otherOwner = createUser("auth-owner-2", Role.ADMIN);
        Business otherBusiness = createBusiness(
                "Other Owner Auth Retail",
                otherOwner
        );
        Store otherStore = createStore(
                otherBusiness,
                "Other Store",
                "OTHER-STORE",
                true
        );

        String ownerToken = login("auth-owner-1");

        // Business ownership grants access even without a membership row.
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("auth-owner-1"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.businessOwner").value(true))
                .andExpect(jsonPath("$.stores.length()").value(2))
                .andExpect(jsonPath("$.stores[0].storeId").value(main.getId()))
                .andExpect(jsonPath("$.stores[0].businessId")
                        .value(business.getId()))
                .andExpect(jsonPath("$.stores[0].role")
                        .value("BUSINESS_OWNER"))
                .andExpect(jsonPath("$.stores[0].active").value(true))
                .andExpect(jsonPath("$.stores[1].storeId")
                        .value(branch.getId()))
                .andExpect(jsonPath("$.stores[1].role")
                        .value("BUSINESS_OWNER"));

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk());

        // Another business's store cannot be selected as context.
        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, otherStore.getId()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Access denied to store with id: "
                                + otherStore.getId()
                ));

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .param("storeId", String.valueOf(otherStore.getId())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Access denied to store with id: "
                                + otherStore.getId()
                ));

        // Conflicting header and query parameters are rejected.
        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .param("storeId", String.valueOf(branch.getId())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Conflicting store IDs supplied in request"
                ));

        // Store management and account management remain owner-scoped.
        mockMvc.perform(get("/api/stores")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/stores/{id}", main.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(main.getId()));

        mockMvc.perform(get("/api/stores/{id}", otherStore.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/users")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/stores/{storeId}/memberships", main.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/register")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "auth-owner-created",
                                  "password": "secret123",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isCreated());

        assertThat(userRepository.findByUsername("auth-owner-created"))
                .isPresent();
    }

    @Test
    void storeAdminIsRestrictedToAssignedStoreAndCannotManageUsers()
            throws Exception {

        User owner = createUser("auth-admin-owner", Role.ADMIN);
        User storeAdmin = createUser("auth-store-admin", Role.CASHIER);
        User candidate = createUser("auth-admin-candidate", Role.CASHIER);
        Business business = createBusiness("Admin Auth Retail", owner);
        Store assigned = createStore(
                business,
                "Admin Assigned",
                "ADMIN-ASSIGNED",
                true
        );
        Store unassigned = createStore(
                business,
                "Admin Unassigned",
                "ADMIN-UNASSIGNED",
                true
        );
        Business otherBusiness = createBusiness(
                "Admin Other Retail",
                createUser("auth-admin-other-owner", Role.ADMIN)
        );
        Store otherBusinessStore = createStore(
                otherBusiness,
                "Other Admin Store",
                "ADMIN-OTHER",
                true
        );
        addMembership(storeAdmin, assigned, StoreRole.STORE_ADMIN);

        String adminToken = login("auth-store-admin");

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessOwner").value(false))
                .andExpect(jsonPath("$.stores.length()").value(1))
                .andExpect(jsonPath("$.stores[0].storeId")
                        .value(assigned.getId()))
                .andExpect(jsonPath("$.stores[0].role").value("STORE_ADMIN"))
                .andExpect(jsonPath("$.stores[0].active").value(true));

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .header(STORE_HEADER, assigned.getId()))
                .andExpect(status().isOk());

        // Matching header and query parameter are accepted.
        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .header(STORE_HEADER, assigned.getId())
                        .param("storeId", String.valueOf(assigned.getId())))
                .andExpect(status().isOk());

        // Any attempt to select an unassigned or other-business store fails.
        for (Store deniedStore : new Store[] {
                unassigned,
                otherBusinessStore
        }) {
            mockMvc.perform(get("/api/products")
                            .header(HttpHeaders.AUTHORIZATION,
                                    bearer(adminToken))
                            .header(STORE_HEADER, deniedStore.getId()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value(
                            "Access denied to store with id: "
                                    + deniedStore.getId()
                    ));

            mockMvc.perform(get("/api/products")
                            .header(HttpHeaders.AUTHORIZATION,
                                    bearer(adminToken))
                            .param("storeId",
                                    String.valueOf(deniedStore.getId())))
                    .andExpect(status().isForbidden());
        }

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .header(STORE_HEADER, "not-a-number"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Invalid store ID supplied: not-a-number"
                ));

        // Store admins can read reports for their assigned store.
        mockMvc.perform(get("/api/sales")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .header(STORE_HEADER, assigned.getId())
                        .param("from", REPORT_FROM)
                        .param("to", REPORT_TO))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/returns/report")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .header(STORE_HEADER, assigned.getId())
                        .param("from", REPORT_FROM)
                        .param("to", REPORT_TO))
                .andExpect(status().isOk());

        // But not business-level store or user management.
        mockMvc.perform(get("/api/stores")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/users")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/auth/register")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "admin-cannot-create",
                                  "password": "secret123",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isForbidden());

        // Membership management is limited to the assigned store and roles.
        mockMvc.perform(get("/api/stores/{storeId}/memberships",
                        assigned.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get("/api/stores/{storeId}/memberships",
                        unassigned.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/stores/{storeId}/memberships",
                        otherBusinessStore.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/stores/{storeId}/memberships",
                        assigned.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "auth-admin-candidate",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CASHIER"));

        mockMvc.perform(post("/api/stores/{storeId}/memberships",
                        unassigned.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "auth-admin-candidate",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isNotFound());

        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                candidate.getId(),
                assigned.getId()
        )).isTrue();
        assertThat(storeMembershipRepository.existsByUser_IdAndStore_Id(
                candidate.getId(),
                unassigned.getId()
        )).isFalse();
    }

    @Test
    void cashierCanOperateInAssignedStoreButCannotManageOrUseOtherStore()
            throws Exception {

        User owner = createUser("auth-cashier-owner", Role.ADMIN);
        User cashier = createUser("auth-cashier", Role.CASHIER);
        Business business = createBusiness("Cashier Auth Retail", owner);
        Store main = createStore(business, "Cashier Main", "CASHIER-MAIN", true);
        Store branch = createStore(
                business,
                "Cashier Branch",
                "CASHIER-BRANCH",
                true
        );
        addMembership(cashier, main, StoreRole.CASHIER);

        String ownerToken = login("auth-cashier-owner");
        String cashierToken = login("auth-cashier");
        Long productId = createProduct(ownerToken, main, "Cashier Product");

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessOwner").value(false))
                .andExpect(jsonPath("$.stores.length()").value(1))
                .andExpect(jsonPath("$.stores[0].storeId").value(main.getId()))
                .andExpect(jsonPath("$.stores[0].role").value("CASHIER"));

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/settings/store")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/discounts")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk());

        MvcResult checkoutResult = mockMvc.perform(
                        post("/api/sales/checkout")
                                .header(HttpHeaders.AUTHORIZATION,
                                        bearer(cashierToken))
                                .header(STORE_HEADER, main.getId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "items": [
                                            {
                                              "productId": %d,
                                              "quantity": 2
                                            }
                                          ],
                                          "discount": 0,
                                          "discountType": "FIXED",
                                          "paymentMethod": "CASH"
                                        }
                                        """.formatted(productId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soldBy").value("auth-cashier"))
                .andReturn();

        Long saleId = jsonLong(checkoutResult, "$.id");
        Long saleItemId = jsonLong(checkoutResult, "$.items[0].id");

        mockMvc.perform(get("/api/sales/{id}", saleId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/sales/lookup")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId())
                        .param("query", "INV"))
                .andExpect(status().isOk());

        MvcResult returnResult = mockMvc.perform(
                        post("/api/sales/{saleId}/returns", saleId)
                                .header(HttpHeaders.AUTHORIZATION,
                                        bearer(cashierToken))
                                .header(STORE_HEADER, main.getId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "items": [
                                            {
                                              "saleItemId": %d,
                                              "quantity": 1
                                            }
                                          ],
                                          "reason": "Wrong size",
                                          "refundMethod": "ORIGINAL",
                                          "restocked": true
                                        }
                                        """.formatted(saleItemId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.createdBy").value("auth-cashier"))
                .andExpect(jsonPath("$.creditNoteNumber").value(nullValue()))
                .andReturn();

        Long returnId = jsonLong(returnResult, "$.id");

        mockMvc.perform(get("/api/sales/{saleId}/returns", saleId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        // Management, inventory adjustment, reports, and approvals are denied.
        mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("Cashier Forbidden Product")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/inventory/adjust")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "productId": %d,
                                  "type": "STOCK_IN",
                                  "quantity": 1,
                                  "reason": "Delivery"
                                }
                                """.formatted(productId)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/inventory/logs/product/{productId}",
                        productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/sales")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId())
                        .param("from", REPORT_FROM)
                        .param("to", REPORT_TO))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/sales/{id}/void", saleId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/returns")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/returns/{id}", returnId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/returns/{id}/approve", returnId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/returns/report")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId())
                        .param("from", REPORT_FROM)
                        .param("to", REPORT_TO))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/settings/store")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(settingsBody()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/discounts")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(discountBody()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/users")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/auth/register")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "cashier-cannot-create",
                                  "password": "secret123",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/stores")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken)))
                .andExpect(status().isForbidden());

        // Supplying another store ID cannot widen access.
        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .param("storeId", String.valueOf(branch.getId())))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/sales/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(cashierToken))
                        .header(STORE_HEADER, branch.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "items": [
                                    {
                                      "productId": %d,
                                      "quantity": 1
                                    }
                                  ],
                                  "discount": 0,
                                  "discountType": "FIXED",
                                  "paymentMethod": "CASH"
                                }
                                """.formatted(productId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void stockerCanManageCatalogAndInventoryButCannotSell()
            throws Exception {

        User owner = createUser("auth-stocker-owner", Role.ADMIN);
        User stocker = createUser("auth-stocker", Role.CASHIER);
        Business business = createBusiness("Stocker Auth Retail", owner);
        Store main = createStore(business, "Stocker Main", "STOCKER-MAIN", true);
        Store branch = createStore(
                business,
                "Stocker Branch",
                "STOCKER-BRANCH",
                true
        );
        addMembership(stocker, main, StoreRole.STOCKER);

        String ownerToken = login("auth-stocker-owner");
        String stockerToken = login("auth-stocker");
        Long productId = createProduct(
                ownerToken,
                main,
                "Stocker Product"
        );

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessOwner").value(false))
                .andExpect(jsonPath("$.stores.length()").value(1))
                .andExpect(jsonPath("$.stores[0].storeId").value(main.getId()))
                .andExpect(jsonPath("$.stores[0].role").value("STOCKER"));

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("Stocker Created Product")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Stocker Created Product"));

        mockMvc.perform(put("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Stocker Updated Product",
                                  "sellingPrice": 120.00,
                                  "minStock": 2
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name")
                        .value("Stocker Updated Product"));

        mockMvc.perform(post("/api/inventory/adjust")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "productId": %d,
                                  "type": "STOCK_IN",
                                  "quantity": 5,
                                  "reason": "Delivery"
                                }
                                """.formatted(productId)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/inventory/logs/product/{productId}",
                        productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/settings/store")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/discounts")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk());

        // Selling, returns, user management, and privileged changes are denied.
        mockMvc.perform(post("/api/sales/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "items": [
                                    {
                                      "productId": %d,
                                      "quantity": 1
                                    }
                                  ],
                                  "discount": 0,
                                  "discountType": "FIXED",
                                  "paymentMethod": "CASH"
                                }
                                """.formatted(productId)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/sales/lookup")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId())
                        .param("query", "INV"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/sales/1/returns")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "items": [
                                    {
                                      "saleItemId": 1,
                                      "quantity": 1
                                    }
                                  ],
                                  "refundMethod": "ORIGINAL"
                                }
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/sales/1/returns")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/returns")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/users")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/auth/register")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "stocker-cannot-create",
                                  "password": "secret123",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/settings/store")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(settingsBody()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/discounts")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(discountBody()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/stores")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken)))
                .andExpect(status().isForbidden());

        // Cross-store access is denied even for an otherwise valid stocker.
        mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .header(STORE_HEADER, branch.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("Stocker Cross Store Product")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(stockerToken))
                        .param("storeId", String.valueOf(branch.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void roleChangeAndRevocationApplyImmediatelyToExistingToken()
            throws Exception {

        User owner = createUser("auth-revoke-owner", Role.ADMIN);
        User worker = createUser("auth-revoke-worker", Role.CASHIER);
        Business business = createBusiness("Revoke Auth Retail", owner);
        Store store = createStore(business, "Revoke Store", "REVOKE", true);
        StoreMembership membership = addMembership(
                worker,
                store,
                StoreRole.CASHIER
        );

        String ownerToken = login("auth-revoke-owner");
        String workerToken = login("auth-revoke-worker");

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .header(STORE_HEADER, store.getId()))
                .andExpect(status().isOk());

        // Promote the cashier to stocker through the membership API.
        mockMvc.perform(put(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        membership.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "role": "STOCKER"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("STOCKER"));

        // The already-issued token now carries stocker rights and loses
        // cashier-only rights without logging in again.
        mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .header(STORE_HEADER, store.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("Promoted Worker Product")))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/sales/lookup")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .header(STORE_HEADER, store.getId())
                        .param("query", "INV"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stores[0].role").value("STOCKER"));

        // Revoke the membership. The same token must lose all store access.
        mockMvc.perform(delete(
                        "/api/stores/{storeId}/memberships/{membershipId}",
                        store.getId(),
                        membership.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .header(STORE_HEADER, store.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessOwner").value(false))
                .andExpect(jsonPath("$.stores.length()").value(0));
    }

    @Test
    void deactivatedStoreBlocksOperationsUntilReactivated()
            throws Exception {

        User owner = createUser("auth-inactive-owner", Role.ADMIN);
        User storeAdmin = createUser("auth-inactive-admin", Role.CASHIER);
        Business business = createBusiness("Inactive Auth Retail", owner);
        Store inactiveStore = createStore(
                business,
                "Inactive Store",
                "INACTIVE",
                false
        );
        Store activeStore = createStore(
                business,
                "Active Store",
                "ACTIVE",
                true
        );
        addMembership(storeAdmin, inactiveStore, StoreRole.STORE_ADMIN);

        String ownerToken = login("auth-inactive-owner");
        String adminToken = login("auth-inactive-admin");

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stores.length()").value(2))
                .andExpect(jsonPath("$.stores[0].storeId")
                        .value(inactiveStore.getId()))
                .andExpect(jsonPath("$.stores[0].active").value(false))
                .andExpect(jsonPath("$.stores[1].storeId")
                        .value(activeStore.getId()))
                .andExpect(jsonPath("$.stores[1].active").value(true));

        // The deactivated store cannot be used as operation context.
        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, inactiveStore.getId()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Store is inactive: " + inactiveStore.getId()
                ));

        // Without an explicit store ID, the active store is selected even
        // though the inactive store has the lower ID.
        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isOk());

        // Store admins lose both operations and membership management.
        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .header(STORE_HEADER, inactiveStore.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/stores/{storeId}/memberships",
                        inactiveStore.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Store is inactive"));

        mockMvc.perform(post("/api/stores/{storeId}/memberships",
                        inactiveStore.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "auth-inactive-owner",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Store is inactive"));

        // Owners can still manage and reactivate their deactivated store.
        mockMvc.perform(get("/api/stores/{id}", inactiveStore.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(get("/api/stores/{storeId}/memberships",
                        inactiveStore.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken)))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/stores/{id}/status", inactiveStore.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "active": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        // The same admin token regains access immediately after reactivation.
        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .header(STORE_HEADER, inactiveStore.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/stores/{storeId}/memberships",
                        inactiveStore.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isOk());

        // Deactivating again cuts off access without requiring a new login.
        mockMvc.perform(patch("/api/stores/{id}/status", inactiveStore.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "active": false
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .header(STORE_HEADER, inactiveStore.getId()))
                .andExpect(status().isForbidden());

        // An owner whose only store is inactive has no operational context.
        User inactiveOnlyOwner = createUser(
                "auth-inactive-only-owner",
                Role.ADMIN
        );
        Business inactiveOnlyBusiness = createBusiness(
                "Inactive Only Retail",
                inactiveOnlyOwner
        );
        createStore(
                inactiveOnlyBusiness,
                "Only Inactive Store",
                "ONLY-INACTIVE",
                false
        );
        String inactiveOnlyToken = login("auth-inactive-only-owner");

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(inactiveOnlyToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "Store is inactive or access has been revoked"
                ));

        // Business management remains available to the owner.
        mockMvc.perform(get("/api/users")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(inactiveOnlyToken)))
                .andExpect(status().isOk());
    }

    @Test
    void multiStoreMemberRoleDependsOnSelectedStoreAndDefaultsToLowestActive()
            throws Exception {

        User owner = createUser("auth-multi-owner", Role.ADMIN);
        User worker = createUser("auth-multi-worker", Role.CASHIER);
        Business business = createBusiness("Multi Auth Retail", owner);
        Store cashierStore = createStore(
                business,
                "Multi Cashier Store",
                "MULTI-CASHIER",
                true
        );
        Store stockerStore = createStore(
                business,
                "Multi Stocker Store",
                "MULTI-STOCKER",
                true
        );
        addMembership(worker, cashierStore, StoreRole.CASHIER);
        addMembership(worker, stockerStore, StoreRole.STOCKER);

        String workerToken = login("auth-multi-worker");

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stores.length()").value(2))
                .andExpect(jsonPath("$.stores[0].storeId")
                        .value(cashierStore.getId()))
                .andExpect(jsonPath("$.stores[0].role").value("CASHIER"))
                .andExpect(jsonPath("$.stores[1].storeId")
                        .value(stockerStore.getId()))
                .andExpect(jsonPath("$.stores[1].role").value("STOCKER"));

        // No store ID selects the lowest-ID active store (cashier store).
        mockMvc.perform(get("/api/sales/lookup")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .param("query", "INV"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("Default Store Forbidden Product")))
                .andExpect(status().isForbidden());

        // Selecting the stocker store switches permissions.
        mockMvc.perform(get("/api/sales/lookup")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .header(STORE_HEADER, stockerStore.getId())
                        .param("query", "INV"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .header(STORE_HEADER, stockerStore.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("Selected Store Product")))
                .andExpect(status().isCreated());

        // Query-parameter selection works the same way.
        mockMvc.perform(get("/api/sales/lookup")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .param("query", "INV")
                        .param("storeId", String.valueOf(cashierStore.getId())))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/sales/lookup")
                        .header(HttpHeaders.AUTHORIZATION, bearer(workerToken))
                        .param("query", "INV")
                        .param("storeId", String.valueOf(stockerStore.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedInvalidTokenAndMemberlessUsersAreDenied()
            throws Exception {

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isForbidden());

        // A legacy ADMIN account role in the token does not grant access
        // when there is no live business ownership or store membership.
        createUser("auth-no-store-admin", Role.ADMIN);
        String noStoreToken = login("auth-no-store-admin");

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(noStoreToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessOwner").value(false))
                .andExpect(jsonPath("$.stores.length()").value(0));

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(noStoreToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "No authorized store membership"
                ));

        mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(noStoreToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("No Store Product")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/stores")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(noStoreToken)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/users")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(noStoreToken)))
                .andExpect(status().isForbidden());
    }

    private User createUser(String username, Role role) {

        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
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
            boolean active
    ) {

        Store store = new Store();
        store.setBusiness(business);
        store.setName(name);
        store.setCode(code);
        store.setActive(active);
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

    private String login(String username) throws Exception {

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        return JsonPath.read(
                result.getResponse().getContentAsString(),
                "$.token"
        );
    }

    private Long createProduct(
            String token,
            Store store,
            String name
    ) throws Exception {

        MvcResult result = mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header(STORE_HEADER, store.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(name)))
                .andExpect(status().isCreated())
                .andReturn();

        return jsonLong(result, "$.id");
    }

    private Long jsonLong(MvcResult result, String path) throws Exception {

        Number value = JsonPath.read(
                result.getResponse().getContentAsString(),
                path
        );
        assertThat(value).isNotNull();
        return value.longValue();
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private String productBody(String name) {
        return """
                {
                  "name": "%s",
                  "sellingPrice": 100.00,
                  "stock": 10,
                  "minStock": 1
                }
                """.formatted(name);
    }

    private String settingsBody() {
        return """
                {
                  "shopName": "Authorized Store",
                  "address": "12 Market Road",
                  "phone": "9876543210",
                  "stateCode": "09",
                  "gstin": "09ABCDE1234F1Z5"
                }
                """;
    }

    private String discountBody() {
        return """
                {
                  "name": "Forbidden Discount",
                  "type": "PERCENTAGE",
                  "value": 5.00,
                  "startAt": "2026-01-01T00:00:00",
                  "endAt": "2027-01-01T00:00:00",
                  "active": true
                }
                """;
    }
}
