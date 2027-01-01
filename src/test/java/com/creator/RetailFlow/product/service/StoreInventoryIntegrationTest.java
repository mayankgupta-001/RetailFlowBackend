package com.creator.RetailFlow.product.service;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import com.creator.RetailFlow.inventory.repository.StoreInventoryRepository;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * End-to-end JWT coverage for issue #61: products are a shared
 * business-level catalogue while stock, adjustments, logs, low-stock
 * checks, checkout deductions, and void restocks belong to the selected
 * store and never leak across stores or businesses.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StoreInventoryIntegrationTest {

    private static final String PASSWORD = "secret123";
    private static final String STORE_HEADER = "X-Store-Id";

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
    private StoreInventoryRepository storeInventoryRepository;

    @Test
    void sharedCatalogueHasIndependentPerStoreStockLogsAndChecks()
            throws Exception {

        User owner = createUser("inv-owner", Role.ADMIN);
        Business business = createBusiness("Inventory Retail", owner);
        Store main = createStore(business, "Main", "MAIN", true);
        Store branch = createStore(business, "Branch", "BRANCH", true);
        String ownerToken = login("inv-owner");

        MvcResult created = mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(
                                "Shared Coffee",
                                "8901234567890",
                                10,
                                5
                        )))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stock").value(10))
                .andExpect(jsonPath("$.storeId").value(main.getId()))
                .andReturn();

        Long productId = jsonLong(created, "$.id");

        // The product is visible in the branch, but its branch stock is 0.
        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .param("query", "Shared"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(productId))
                .andExpect(jsonPath("$.content[0].stock").value(0))
                .andExpect(jsonPath("$.content[0].storeId")
                        .value(branch.getId()));

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(0))
                .andExpect(jsonPath("$.storeId").value(branch.getId()));

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(10))
                .andExpect(jsonPath("$.storeId").value(main.getId()));

        // Adjust the two stores independently. The branch starts from the
        // missing inventory row interpreted as zero.
        adjust(ownerToken, branch, productId, "STOCK_IN", 3,
                "Branch delivery");
        adjust(ownerToken, main, productId, "STOCK_IN", 2,
                "Main delivery");

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(3));

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(12));

        assertThat(storeInventoryRepository
                .findByStore_IdAndProduct_Id(branch.getId(), productId)
                .orElseThrow()
                .getStock())
                .isEqualTo(3);
        assertThat(storeInventoryRepository
                .findByStore_IdAndProduct_Id(main.getId(), productId)
                .orElseThrow()
                .getStock())
                .isEqualTo(12);

        // Logs identify the store they belong to and only list that store.
        mockMvc.perform(get("/api/inventory/logs/product/{productId}",
                        productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].storeId")
                        .value(branch.getId()))
                .andExpect(jsonPath("$.content[0].previousStock").value(0))
                .andExpect(jsonPath("$.content[0].newStock").value(3))
                .andExpect(jsonPath("$.content[0].quantity").value(3));

        mockMvc.perform(get("/api/inventory/logs/product/{productId}",
                        productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].storeId")
                        .value(main.getId()))
                .andExpect(jsonPath("$.content[0].previousStock").value(10))
                .andExpect(jsonPath("$.content[0].newStock").value(12))
                .andExpect(jsonPath("$.content[0].quantity").value(2));

        // Low-stock checks compare the selected store only.
        mockMvc.perform(get("/api/products/low-stock")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .param("query", "Shared"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(productId))
                .andExpect(jsonPath("$.content[0].stock").value(3))
                .andExpect(jsonPath("$.content[0].storeId")
                        .value(branch.getId()));

        mockMvc.perform(get("/api/products/low-stock")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .param("query", "Shared"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .param("query", "Shared")
                        .param("lowStock", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .param("query", "Shared")
                        .param("lowStock", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        // Checkout deducts only the selected store.
        MvcResult checkout = mockMvc.perform(post("/api/sales/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutBody(productId, 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(200.0))
                .andReturn();

        Long saleId = jsonLong(checkout, "$.id");

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(1));

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(12));

        // The branch's one remaining unit cannot satisfy a quantity of 2.
        mockMvc.perform(post("/api/sales/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutBody(productId, 2)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value(containsString("Insufficient stock")));

        // Voiding restocks the selected branch store, not the main store.
        mockMvc.perform(post("/api/sales/{id}/void", saleId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(3));

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(12));

        MvcResult branchLogs = mockMvc.perform(
                        get("/api/inventory/logs/product/{productId}",
                                productId)
                                .header(HttpHeaders.AUTHORIZATION,
                                        bearer(ownerToken))
                                .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andReturn();

        List<Integer> branchLogStoreIds = JsonPath.read(
                branchLogs.getResponse().getContentAsString(),
                "$.content[*].storeId"
        );
        assertThat(branchLogStoreIds)
                .hasSize(3)
                .containsOnly(branch.getId().intValue());

        mockMvc.perform(get("/api/inventory/logs/product/{productId}",
                        productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        // Another business cannot read or adjust this product, and this
        // owner cannot act in another business's store at all.
        User otherOwner = createUser("inv-other-owner", Role.ADMIN);
        Business otherBusiness = createBusiness(
                "Other Inventory Retail",
                otherOwner
        );
        Store otherStore = createStore(
                otherBusiness,
                "Other Store",
                "OTHER",
                true
        );
        String otherToken = login("inv-other-owner");

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(otherToken))
                        .header(STORE_HEADER, otherStore.getId()))
                .andExpect(status().isNotFound());

        // Barcode images require authentication and stay business-scoped.
        mockMvc.perform(get("/api/products/{id}/barcode-image", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result
                        .MockMvcResultMatchers.content()
                        .contentType(MediaType.IMAGE_PNG));

        mockMvc.perform(get("/api/products/{id}/barcode-image", productId))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/products/{id}/barcode-image", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(otherToken))
                        .header(STORE_HEADER, otherStore.getId()))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/inventory/adjust")
                        .header(HttpHeaders.AUTHORIZATION, bearer(otherToken))
                        .header(STORE_HEADER, otherStore.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustBody(
                                productId,
                                "STOCK_IN",
                                1,
                                "Cross-business"
                        )))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/inventory/adjust")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .header(STORE_HEADER, otherStore.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustBody(
                                productId,
                                "STOCK_IN",
                                1,
                                "Cross-store"
                        )))
                .andExpect(status().isForbidden());
    }

    private void adjust(
            String token,
            Store store,
            Long productId,
            String type,
            int quantity,
            String reason
    ) throws Exception {

        mockMvc.perform(post("/api/inventory/adjust")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header(STORE_HEADER, store.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustBody(productId, type, quantity, reason)))
                .andExpect(status().isNoContent());
    }

    private String adjustBody(
            Long productId,
            String type,
            int quantity,
            String reason
    ) {
        return """
                {
                  "productId": %d,
                  "type": "%s",
                  "quantity": %d,
                  "reason": "%s"
                }
                """.formatted(productId, type, quantity, reason);
    }

    private String productBody(
            String name,
            String barcode,
            int stock,
            int minStock
    ) {
        return """
                {
                  "name": "%s",
                  "barcode": "%s",
                  "sellingPrice": 100.00,
                  "stock": %d,
                  "minStock": %d
                }
                """.formatted(name, barcode, stock, minStock);
    }

    private String checkoutBody(Long productId, int quantity) {
        return """
                {
                  "items": [
                    {
                      "productId": %d,
                      "quantity": %d
                    }
                  ],
                  "discount": 0,
                  "discountType": "FIXED",
                  "paymentMethod": "CASH"
                }
                """.formatted(productId, quantity);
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
}
