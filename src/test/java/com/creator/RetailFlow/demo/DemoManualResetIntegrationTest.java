package com.creator.RetailFlow.demo;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.demo.dto.DemoResetResult;
import com.creator.RetailFlow.demo.service.DemoControlService;
import com.creator.RetailFlow.demo.service.DemoDataService;
import com.creator.RetailFlow.discount.entity.Discount;
import com.creator.RetailFlow.discount.repository.DiscountRepository;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.product.dto.CreateProductRequest;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.product.service.ProductService;
import com.creator.RetailFlow.sale.dto.CheckoutItemRequest;
import com.creator.RetailFlow.sale.dto.CheckoutRequest;
import com.creator.RetailFlow.sale.dto.CreateReturnItemRequest;
import com.creator.RetailFlow.sale.dto.CreateReturnRequest;
import com.creator.RetailFlow.sale.entity.DiscountType;
import com.creator.RetailFlow.sale.entity.PaymentMethod;
import com.creator.RetailFlow.sale.entity.RefundMethod;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.repository.CheckoutIdempotencyRepository;
import com.creator.RetailFlow.sale.repository.CreditNoteCounterRepository;
import com.creator.RetailFlow.sale.repository.InvoiceCounterRepository;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;
import com.creator.RetailFlow.sale.repository.SalePaymentRepository;
import com.creator.RetailFlow.sale.repository.SaleRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnItemRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnRepository;
import com.creator.RetailFlow.sale.service.ReturnService;
import com.creator.RetailFlow.sale.service.SaleService;
import com.creator.RetailFlow.settings.entity.StoreSettings;
import com.creator.RetailFlow.settings.repository.StoreSettingsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * Covers the product rules for the opt-in demo workspace:
 *  - startup provisions only the demo login account, never sample data;
 *  - no reset happens automatically;
 *  - the owner-only reset endpoint manually clears business rows and
 *    visitor accounts, leaves the workspace empty, and keeps the demo
 *    account and write switch intact.
 */
@SpringBootTest(properties = {
        "demo.mode=true",
        "demo.username=demo",
        "demo.password=demo1234",
        "spring.flyway.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:retailflow-demo;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DemoManualResetIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductService productService;
    @Autowired private DiscountRepository discountRepository;
    @Autowired private StoreSettingsRepository storeSettingsRepository;
    @Autowired private SaleService saleService;
    @Autowired private ReturnService returnService;
    @Autowired private SaleRepository saleRepository;
    @Autowired private SaleItemRepository saleItemRepository;
    @Autowired private SalePaymentRepository salePaymentRepository;
    @Autowired private SaleReturnRepository saleReturnRepository;
    @Autowired private SaleReturnItemRepository saleReturnItemRepository;
    @Autowired private CheckoutIdempotencyRepository checkoutIdempotencyRepository;
    @Autowired private InventoryLogRepository inventoryLogRepository;
    @Autowired private InvoiceCounterRepository invoiceCounterRepository;
    @Autowired private CreditNoteCounterRepository creditNoteCounterRepository;
    @Autowired private DemoControlService controlService;
    @Autowired private DemoDataService dataService;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
    void startupSeedsNoBusinessDataAndResetIsOwnerOnlyManualClear()
            throws Exception {

        // Startup created the owner and demo accounts only.
        assertThat(userRepository.findByUsername("admin")).isPresent();
        User demo = userRepository.findByUsername("demo").orElseThrow();
        assertThat(demo.getRole()).isEqualTo(Role.ADMIN);
        assertThat(userRepository.count()).isEqualTo(2);

        assertThat(productRepository.count()).isZero();
        assertThat(saleRepository.count()).isZero();
        assertThat(saleReturnRepository.count()).isZero();
        assertThat(discountRepository.count()).isZero();
        assertThat(storeSettingsRepository.count()).isZero();
        assertThat(inventoryLogRepository.count()).isZero();
        assertThat(invoiceCounterRepository.count()).isZero();
        assertThat(creditNoteCounterRepository.count()).isZero();

        mockMvc.perform(get("/api/demo/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.username").value("demo"))
                .andExpect(jsonPath("$.password").value("demo1234"))
                .andExpect(jsonPath("$.writesEnabled").value(true))
                .andExpect(jsonPath("$.canManage").value(false))
                .andExpect(jsonPath("$.resetIntervalHours").doesNotExist());

        mockMvc.perform(get("/api/demo/status")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canManage").value(true));

        // A visitor uses the workspace: product, sale with payment and
        // approved return, discount, store settings and extra account.
        Long productId = createProduct();

        CheckoutRequest checkout = new CheckoutRequest();
        CheckoutItemRequest item = new CheckoutItemRequest();
        item.setProductId(productId);
        item.setQuantity(2);
        checkout.setItems(List.of(item));
        checkout.setDiscount(BigDecimal.ZERO);
        checkout.setDiscountType(DiscountType.FIXED);
        checkout.setPaymentMethod(PaymentMethod.CASH);

        Sale sale = saleService.checkout(checkout, "demo");

        CreateReturnRequest returnRequest = new CreateReturnRequest();
        CreateReturnItemRequest returnItem = new CreateReturnItemRequest();
        returnItem.setSaleItemId(sale.getItems().get(0).getId());
        returnItem.setQuantity(1);
        returnRequest.setItems(List.of(returnItem));
        returnRequest.setReason("Changed mind");
        returnRequest.setRefundMethod(RefundMethod.CASH);
        returnRequest.setRestocked(true);
        returnService.createReturn(
                sale.getId(),
                returnRequest,
                "demo",
                true
        );

        Discount discount = new Discount();
        discount.setName("Visitor discount");
        discount.setType(DiscountType.PERCENTAGE);
        discount.setValue(new BigDecimal("10.00"));
        discount.setStartAt(LocalDateTime.now().minusDays(1));
        discount.setEndAt(LocalDateTime.now().plusDays(1));
        discountRepository.save(discount);

        StoreSettings storeSettings = new StoreSettings();
        storeSettings.setShopName("Visitor Store");
        storeSettingsRepository.save(storeSettings);

        User visitor = new User();
        visitor.setUsername("visitor-admin");
        visitor.setPasswordHash(passwordEncoder.encode("secret1"));
        visitor.setRole(Role.ADMIN);
        userRepository.save(visitor);

        controlService.setWritesEnabled(false, "admin");

        assertThat(productRepository.count()).isEqualTo(1);
        assertThat(saleRepository.count()).isEqualTo(1);
        assertThat(salePaymentRepository.count()).isEqualTo(1);
        assertThat(saleReturnRepository.count()).isEqualTo(1);
        assertThat(saleReturnItemRepository.count()).isEqualTo(1);
        assertThat(inventoryLogRepository.count()).isPositive();

        // Demo account cannot trigger reset.
        mockMvc.perform(post("/api/demo/reset")
                        .with(user("demo").roles("ADMIN")))
                .andExpect(status().isForbidden());

        // Owner reset clears everything and seeds nothing.
        mockMvc.perform(post("/api/demo/reset")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message")
                        .value("Demo workspace cleared"))
                .andExpect(jsonPath("$.products").value(1))
                .andExpect(jsonPath("$.sales").value(1))
                .andExpect(jsonPath("$.returns").value(1))
                .andExpect(jsonPath("$.discounts").value(1))
                .andExpect(jsonPath("$.users").value(1));

        assertThat(productRepository.count()).isZero();
        assertThat(saleRepository.count()).isZero();
        assertThat(saleItemRepository.count()).isZero();
        assertThat(salePaymentRepository.count()).isZero();
        assertThat(saleReturnRepository.count()).isZero();
        assertThat(saleReturnItemRepository.count()).isZero();
        assertThat(checkoutIdempotencyRepository.count()).isZero();
        assertThat(inventoryLogRepository.count()).isZero();
        assertThat(discountRepository.count()).isZero();
        assertThat(storeSettingsRepository.count()).isZero();
        assertThat(invoiceCounterRepository.count()).isZero();
        assertThat(creditNoteCounterRepository.count()).isZero();

        assertThat(userRepository.findByUsername("admin")).isPresent();
        assertThat(userRepository.findByUsername("demo")).isPresent();
        assertThat(userRepository.findByUsername("visitor-admin")).isEmpty();
        assertThat(userRepository.count()).isEqualTo(2);

        // The write switch lives outside the reset and survives it.
        assertThat(controlService.isWritesEnabled()).isFalse();

        // Calling the service again on an already empty workspace is
        // still a plain clear, not a seed.
        DemoResetResult again = dataService.reset();
        assertThat(again.products()).isZero();
        assertThat(again.sales()).isZero();
        assertThat(again.discounts()).isZero();
        assertThat(productRepository.count()).isZero();
        assertThat(saleRepository.count()).isZero();
    }

    private Long createProduct() {
        CreateProductRequest request = new CreateProductRequest();
        request.setName("Visitor Product");
        request.setBarcode("890099900001");
        request.setSellingPrice(new BigDecimal("100.00"));
        request.setCostPrice(new BigDecimal("80.00"));
        request.setStock(10);
        request.setMinStock(1);
        return productService.createProduct(request).getId();
    }
}
