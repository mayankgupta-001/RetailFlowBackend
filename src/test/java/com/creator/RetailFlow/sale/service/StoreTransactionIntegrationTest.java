package com.creator.RetailFlow.sale.service;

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

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * End-to-end JWT coverage for issue #62: sales and returns belong to the
 * store that fulfilled them. Checkout only touches the selected store's
 * inventory, void/return operations from another store are refused without
 * moving stock, read/report/export queries stay store-scoped, and invoice /
 * credit-note numbers remain a single installation-wide FY series shared
 * across stores.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StoreTransactionIntegrationTest {

    private static final String PASSWORD = "secret123";
    private static final String STORE_HEADER = "X-Store-Id";
    private static final DateTimeFormatter ISO =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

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
    void salesAndReturnsStayScopedToTheirOriginatingStore()
            throws Exception {

        User owner = createUser("txn-owner", Role.ADMIN);
        Business business = createBusiness("Transaction Retail", owner);
        Store main = createStore(business, "Main", "MAIN");
        Store branch = createStore(business, "Branch", "BRANCH");
        String ownerToken = login("txn-owner");

        User cashier = createUser("txn-cashier", Role.CASHIER);
        createMembership(cashier, main, StoreRole.CASHIER);
        String cashierToken = login("txn-cashier");

        MvcResult created = mockMvc.perform(post("/api/products")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(
                                "Shared Tea",
                                "8901234567891",
                                10,
                                2
                        )))
                .andExpect(status().isCreated())
                .andReturn();

        Long productId = jsonLong(created, "$.id");

        // Branch starts empty and receives its own delivery.
        adjust(ownerToken, branch, productId, 5, "Branch delivery");
        assertStock(ownerToken, main, productId, 10);
        assertStock(ownerToken, branch, productId, 5);

        // Checkout in main owns the sale and deducts main only.
        String checkoutKey = "txn-checkout-key-1";
        MvcResult mainCheckout = mockMvc.perform(
                        post("/api/sales/checkout")
                                .header(HttpHeaders.AUTHORIZATION,
                                        bearer(ownerToken))
                                .header(STORE_HEADER, main.getId())
                                .header("Idempotency-Key", checkoutKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(checkoutBody(productId, 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(main.getId()))
                .andExpect(jsonPath("$.storeName").value("Main"))
                .andExpect(jsonPath("$.storeCode").value("MAIN"))
                .andReturn();

        Long mainSaleId = jsonLong(mainCheckout, "$.id");
        Long mainSaleItemId = jsonLong(mainCheckout, "$.items[0].id");
        String mainInvoice = jsonString(mainCheckout, "$.invoiceNumber");

        assertStock(ownerToken, main, productId, 9);
        assertStock(ownerToken, branch, productId, 5);

        // Replaying the same checkout key from another store is refused and
        // never touches inventory or returns the original store's sale.
        mockMvc.perform(post("/api/sales/checkout")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .header("Idempotency-Key", checkoutKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutBody(productId, 1)))
                .andExpect(status().isForbidden());

        assertStock(ownerToken, main, productId, 9);
        assertStock(ownerToken, branch, productId, 5);

        // A branch checkout uses the shared invoice series and branch stock.
        MvcResult branchCheckout = mockMvc.perform(
                        post("/api/sales/checkout")
                                .header(HttpHeaders.AUTHORIZATION,
                                        bearer(ownerToken))
                                .header(STORE_HEADER, branch.getId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(checkoutBody(productId, 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(branch.getId()))
                .andExpect(jsonPath("$.storeName").value("Branch"))
                .andExpect(jsonPath("$.storeCode").value("BRANCH"))
                .andReturn();

        Long branchSaleId = jsonLong(branchCheckout, "$.id");
        String branchInvoice = jsonString(branchCheckout, "$.invoiceNumber");

        assertThat(invoiceSerial(branchInvoice))
                .isEqualTo(invoiceSerial(mainInvoice) + 1);
        assertThat(financialYearPart(branchInvoice))
                .isEqualTo(financialYearPart(mainInvoice));

        assertStock(ownerToken, main, productId, 9);
        assertStock(ownerToken, branch, productId, 3);

        String from = windowFrom();
        String to = windowTo();

        // Sales report and lookup only return the selected store's rows.
        mockMvc.perform(get("/api/sales")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(mainSaleId))
                .andExpect(jsonPath("$.content[0].storeId")
                        .value(main.getId()));

        mockMvc.perform(get("/api/sales")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(branchSaleId))
                .andExpect(jsonPath("$.content[0].storeId")
                        .value(branch.getId()));

        mockMvc.perform(get("/api/sales/lookup")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .param("query", "INV-"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].invoiceNumber").value(mainInvoice));

        mockMvc.perform(get("/api/sales/lookup")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .param("query", "INV-"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].invoiceNumber").value(branchInvoice));

        // Reading another store's sale or invoice is forbidden.
        mockMvc.perform(get("/api/sales/{id}", branchSaleId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/sales/invoice/{invoice}", branchInvoice)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        // Voiding a branch sale while main is selected is refused and does
        // not restock either store. The correct store restocks branch only.
        mockMvc.perform(post("/api/sales/{id}/void", branchSaleId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isForbidden());

        assertStock(ownerToken, main, productId, 9);
        assertStock(ownerToken, branch, productId, 3);

        mockMvc.perform(post("/api/sales/{id}/void", branchSaleId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.voided").value(true));

        assertStock(ownerToken, main, productId, 9);
        assertStock(ownerToken, branch, productId, 5);

        // Creating a return from the wrong store is refused before any
        // quantity is reserved or stock moves.
        mockMvc.perform(post("/api/sales/{saleId}/returns", mainSaleId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnBody(mainSaleItemId, 1)))
                .andExpect(status().isForbidden());

        assertStock(ownerToken, main, productId, 9);
        assertStock(ownerToken, branch, productId, 5);

        // A cashier's return waits for approval and retains main as its
        // originating store even though no stock moves yet.
        String returnKey = "txn-return-key-1";
        MvcResult pendingReturn = mockMvc.perform(
                        post("/api/sales/{saleId}/returns", mainSaleId)
                                .header(HttpHeaders.AUTHORIZATION,
                                        bearer(cashierToken))
                                .header(STORE_HEADER, main.getId())
                                .header("Idempotency-Key", returnKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(returnBody(mainSaleItemId, 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.storeId").value(main.getId()))
                .andExpect(jsonPath("$.storeName").value("Main"))
                .andExpect(jsonPath("$.storeCode").value("MAIN"))
                .andExpect(jsonPath("$.invoiceNumber").value(mainInvoice))
                .andReturn();

        Long pendingReturnId = jsonLong(pendingReturn, "$.id");
        assertStock(ownerToken, main, productId, 9);
        assertStock(ownerToken, branch, productId, 5);

        // Replaying the return key from another store is refused.
        mockMvc.perform(post("/api/sales/{saleId}/returns", mainSaleId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .header("Idempotency-Key", returnKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnBody(mainSaleItemId, 1)))
                .andExpect(status().isForbidden());

        // Returns listing, detail read, report and export are store-scoped.
        mockMvc.perform(get("/api/returns")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(pendingReturnId))
                .andExpect(jsonPath("$.content[0].storeId")
                        .value(main.getId()));

        mockMvc.perform(get("/api/returns")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/returns/{id}", pendingReturnId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/returns/{id}", pendingReturnId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(main.getId()));

        // Approving or rejecting from another store is refused and leaves
        // the return pending with both stores' stock untouched.
        mockMvc.perform(post("/api/returns/{id}/approve", pendingReturnId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/returns/{id}/reject", pendingReturnId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Wrong store\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/returns/{id}", pendingReturnId)
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));

        assertStock(ownerToken, main, productId, 9);
        assertStock(ownerToken, branch, productId, 5);

        // Approval in the originating store restocks main and issues a
        // credit note from the shared credit-note series.
        MvcResult approved = mockMvc.perform(
                        post("/api/returns/{id}/approve", pendingReturnId)
                                .header(HttpHeaders.AUTHORIZATION,
                                        bearer(ownerToken))
                                .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.storeId").value(main.getId()))
                .andExpect(jsonPath("$.restocked").value(true))
                .andReturn();

        String mainCreditNote = jsonString(
                approved,
                "$.creditNoteNumber"
        );

        assertStock(ownerToken, main, productId, 10);
        assertStock(ownerToken, branch, productId, 5);

        // Before branch has any returns, its report and export are empty.
        mockMvc.perform(get("/api/returns/report")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.totalReturns").value(1))
                .andExpect(jsonPath("$.summary.approvedReturns").value(1))
                .andExpect(jsonPath("$.summary.refundedUnits").value(1));

        mockMvc.perform(get("/api/returns/report")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.totalReturns").value(0))
                .andExpect(jsonPath("$.summary.approvedReturns").value(0));

        mockMvc.perform(get("/api/returns/export")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].storeId").value(main.getId()));

        mockMvc.perform(get("/api/returns/export")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // A branch sale and immediate branch return prove the invoice and
        // credit-note series stay consecutive across stores.
        MvcResult secondBranchCheckout = mockMvc.perform(
                        post("/api/sales/checkout")
                                .header(HttpHeaders.AUTHORIZATION,
                                        bearer(ownerToken))
                                .header(STORE_HEADER, branch.getId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(checkoutBody(productId, 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(branch.getId()))
                .andReturn();

        Long secondBranchSaleId = jsonLong(
                secondBranchCheckout,
                "$.id"
        );
        Long secondBranchItemId = jsonLong(
                secondBranchCheckout,
                "$.items[0].id"
        );
        String secondBranchInvoice = jsonString(
                secondBranchCheckout,
                "$.invoiceNumber"
        );

        assertThat(invoiceSerial(secondBranchInvoice))
                .isEqualTo(invoiceSerial(mainInvoice) + 2);
        assertStock(ownerToken, main, productId, 10);
        assertStock(ownerToken, branch, productId, 4);

        MvcResult branchReturn = mockMvc.perform(
                        post("/api/sales/{saleId}/returns",
                                secondBranchSaleId)
                                .header(HttpHeaders.AUTHORIZATION,
                                        bearer(ownerToken))
                                .header(STORE_HEADER, branch.getId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(returnBody(secondBranchItemId, 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.storeId").value(branch.getId()))
                .andExpect(jsonPath("$.storeName").value("Branch"))
                .andExpect(jsonPath("$.storeCode").value("BRANCH"))
                .andReturn();

        String branchCreditNote = jsonString(
                branchReturn,
                "$.creditNoteNumber"
        );

        assertThat(creditNoteSerial(branchCreditNote))
                .isEqualTo(creditNoteSerial(mainCreditNote) + 1);
        assertThat(financialYearPart(branchCreditNote))
                .isEqualTo(financialYearPart(mainCreditNote));

        // The branch return restocks branch only, leaving main untouched.
        assertStock(ownerToken, main, productId, 10);
        assertStock(ownerToken, branch, productId, 5);

        // Each store's returns list contains only its own return.
        mockMvc.perform(get("/api/returns")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].storeId")
                        .value(main.getId()));

        mockMvc.perform(get("/api/returns")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].storeId")
                        .value(branch.getId()));

        // Both stores now see only their own approved return in reports.
        mockMvc.perform(get("/api/returns/report")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, branch.getId())
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.totalReturns").value(1))
                .andExpect(jsonPath("$.summary.approvedReturns").value(1))
                .andExpect(jsonPath("$.summary.refundedUnits").value(1));

        mockMvc.perform(get("/api/returns/report")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer(ownerToken))
                        .header(STORE_HEADER, main.getId())
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.totalReturns").value(1))
                .andExpect(jsonPath("$.summary.approvedReturns").value(1))
                .andExpect(jsonPath("$.summary.refundedUnits").value(1));
    }

    private void adjust(
            String token,
            Store store,
            Long productId,
            int quantity,
            String reason
    ) throws Exception {

        mockMvc.perform(post("/api/inventory/adjust")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header(STORE_HEADER, store.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "productId": %d,
                                  "type": "STOCK_IN",
                                  "quantity": %d,
                                  "reason": "%s"
                                }
                                """.formatted(productId, quantity, reason)))
                .andExpect(status().isNoContent());
    }

    private void assertStock(
            String token,
            Store store,
            Long productId,
            int expected
    ) throws Exception {

        mockMvc.perform(get("/api/products/{id}", productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header(STORE_HEADER, store.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(expected))
                .andExpect(jsonPath("$.storeId").value(store.getId()));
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

    private String returnBody(Long saleItemId, int quantity) {
        return """
                {
                  "items": [
                    {
                      "saleItemId": %d,
                      "quantity": %d
                    }
                  ],
                  "reason": "Unsatisfied",
                  "refundMethod": "CASH",
                  "restocked": true
                }
                """.formatted(saleItemId, quantity);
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

    private Store createStore(Business business, String name, String code) {

        Store store = new Store();
        store.setBusiness(business);
        store.setName(name);
        store.setCode(code);
        store.setActive(true);
        return storeRepository.saveAndFlush(store);
    }

    private StoreMembership createMembership(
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

    private String windowFrom() {
        return LocalDateTime.now()
                .minusDays(1)
                .truncatedTo(ChronoUnit.SECONDS)
                .format(ISO);
    }

    private String windowTo() {
        return LocalDateTime.now()
                .plusDays(1)
                .truncatedTo(ChronoUnit.SECONDS)
                .format(ISO);
    }

    private int invoiceSerial(String invoiceNumber) {
        return trailingSerial(invoiceNumber, "INV-");
    }

    private int creditNoteSerial(String creditNoteNumber) {
        return trailingSerial(creditNoteNumber, "CN-");
    }

    private int trailingSerial(String number, String prefix) {

        assertThat(number).startsWith(prefix);
        int hyphen = number.lastIndexOf('-');
        return Integer.parseInt(number.substring(hyphen + 1));
    }

    private String financialYearPart(String number) {
        int hyphen = number.lastIndexOf('-');
        return number.substring(0, hyphen);
    }

    private Long jsonLong(MvcResult result, String path) throws Exception {

        Number value = JsonPath.read(
                result.getResponse().getContentAsString(),
                path
        );
        assertThat(value).isNotNull();
        return value.longValue();
    }

    private String jsonString(MvcResult result, String path)
            throws Exception {

        return JsonPath.read(
                result.getResponse().getContentAsString(),
                path
        );
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}
