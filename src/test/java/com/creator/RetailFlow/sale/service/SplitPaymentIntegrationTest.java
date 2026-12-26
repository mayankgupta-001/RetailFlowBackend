package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.product.dto.CreateProductRequest;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.product.service.ProductService;
import com.creator.RetailFlow.sale.dto.CheckoutItemRequest;
import com.creator.RetailFlow.sale.dto.CheckoutPaymentRequest;
import com.creator.RetailFlow.sale.dto.CheckoutRequest;
import com.creator.RetailFlow.sale.entity.DiscountType;
import com.creator.RetailFlow.sale.entity.PaymentMethod;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SalePayment;
import com.creator.RetailFlow.sale.repository.SalePaymentRepository;
import com.creator.RetailFlow.sale.repository.SaleRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * End-to-end H2 coverage for issue #39: a checkout can split payment
 * across CASH, UPI and CARD; each entry is persisted and returned by
 * sale detail and report APIs; idempotent retries do not duplicate rows.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "admin", roles = "ADMIN")
@Transactional
class SplitPaymentIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductService productService;

    @Autowired
    private SaleService saleService;

    @Autowired
    private SalePaymentRepository salePaymentRepository;

    @Autowired
    private SaleRepository saleRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void checkoutPersistsSplitPaymentsAndReturnsBreakdownInDetailsAndReport()
            throws Exception {

        Long productId = createProduct(
                "Split Coffee",
                "890039001",
                "500.00",
                10
        );

        String requestBody = """
                {
                  "items": [
                    { "productId": %d, "quantity": 2 }
                  ],
                  "discount": 0,
                  "discountType": "FIXED",
                  "payments": [
                    { "method": "CASH", "amount": 500.00 },
                    { "method": "UPI", "amount": 300.00 },
                    { "method": "CARD", "amount": 200.00 }
                  ]
                }
                """.formatted(productId);

        MvcResult checkoutResult = mockMvc.perform(
                        post("/api/sales/checkout")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "split-int-key-1")
                                .content(requestBody)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1000.0))
                .andExpect(jsonPath("$.payments.length()").value(3))
                .andExpect(jsonPath("$.payments[0].method").value("CASH"))
                .andExpect(jsonPath("$.payments[0].amount").value(500.0))
                .andExpect(jsonPath("$.payments[1].method").value("UPI"))
                .andExpect(jsonPath("$.payments[1].amount").value(300.0))
                .andExpect(jsonPath("$.payments[2].method").value("CARD"))
                .andExpect(jsonPath("$.payments[2].amount").value(200.0))
                .andReturn();

        String body = checkoutResult.getResponse().getContentAsString();
        Long saleId = ((Number) JsonPath.read(body, "$.id")).longValue();
        String invoiceNumber = JsonPath.read(body, "$.invoiceNumber");

        entityManager.flush();
        entityManager.clear();

        List<SalePayment> storedPayments =
                salePaymentRepository.findBySaleIdOrderByIdAsc(saleId);

        assertThat(storedPayments).hasSize(3);
        assertThat(storedPayments)
                .extracting(SalePayment::getPaymentMethod)
                .containsExactly(
                        PaymentMethod.CASH,
                        PaymentMethod.UPI,
                        PaymentMethod.CARD
                );
        assertThat(storedPayments)
                .extracting(SalePayment::getAmount)
                .containsExactly(
                        new BigDecimal("500.00"),
                        new BigDecimal("300.00"),
                        new BigDecimal("200.00")
                );
        assertThat(storedPayments).allSatisfy(payment -> {
            assertThat(payment.getSale().getId()).isEqualTo(saleId);
            assertThat(payment.getCreatedAt()).isNotNull();
        });

        assertThat(productRepository.findById(productId)
                .orElseThrow()
                .getStock())
                .isEqualTo(8);

        // Sale detail by ID and by invoice number both expose payments.
        Sale byId = saleService.getById(saleId);
        assertThat(byId.getPaymentMethod()).isNull();
        assertThat(byId.getPayments())
                .extracting(SalePayment::getPaymentMethod)
                .containsExactly(
                        PaymentMethod.CASH,
                        PaymentMethod.UPI,
                        PaymentMethod.CARD
                );

        Sale byInvoice = saleService.getByInvoiceNumber(invoiceNumber);
        assertThat(byInvoice.getPayments()).hasSize(3);

        // Sales report page loads the same breakdown.
        Sale reported = saleService.getSalesBetween(
                        LocalDateTime.now().minusDays(1),
                        LocalDateTime.now().plusDays(1),
                        PageRequest.of(0, 20)
                )
                .getContent()
                .stream()
                .filter(sale -> sale.getId().equals(saleId))
                .findFirst()
                .orElseThrow();

        assertThat(reported.getPayments())
                .extracting(SalePayment::getPaymentMethod)
                .containsExactly(
                        PaymentMethod.CASH,
                        PaymentMethod.UPI,
                        PaymentMethod.CARD
                );

        mockMvc.perform(get("/api/sales/{id}", saleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payments.length()").value(3))
                .andExpect(jsonPath("$.payments[1].method").value("UPI"));

        mockMvc.perform(get("/api/sales/invoice/{invoice}", invoiceNumber))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payments.length()").value(3));

        LocalDateTime from = LocalDateTime.now().minusDays(1);
        LocalDateTime to = LocalDateTime.now().plusDays(1);

        mockMvc.perform(get("/api/sales")
                        .param(
                                "from",
                                from.format(
                                        DateTimeFormatter.ISO_LOCAL_DATE_TIME
                                )
                        )
                        .param(
                                "to",
                                to.format(
                                        DateTimeFormatter.ISO_LOCAL_DATE_TIME
                                )
                        )
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].payments.length()")
                        .value(3))
                .andExpect(jsonPath("$.content[0].payments[0].method")
                        .value("CASH"))
                .andExpect(jsonPath("$.content[0].payments[2].method")
                        .value("CARD"));
    }

    @Test
    void idempotentSplitPaymentRetriesDoNotDuplicatePayments() {

        Long productId = createProduct(
                "Idempotent Coffee",
                "890039002",
                "500.00",
                10
        );

        CheckoutRequest request = splitRequest(
                productId,
                2,
                payment(PaymentMethod.CASH, "500.00"),
                payment(PaymentMethod.UPI, "300.00"),
                payment(PaymentMethod.CARD, "200.00")
        );

        Sale first = saleService.checkout(
                request,
                "admin",
                "split-int-key-2"
        );
        entityManager.flush();
        Long saleId = first.getId();

        assertThat(salePaymentRepository
                .findBySaleIdOrderByIdAsc(saleId))
                .hasSize(3);

        CheckoutRequest retry = splitRequest(
                productId,
                2,
                payment(PaymentMethod.CARD, "200.00"),
                payment(PaymentMethod.CASH, "500.00"),
                payment(PaymentMethod.UPI, "300.00")
        );

        Sale replayed = saleService.checkout(
                retry,
                "admin",
                "split-int-key-2"
        );
        entityManager.flush();

        assertThat(replayed.getId()).isEqualTo(saleId);
        assertThat(salePaymentRepository
                .findBySaleIdOrderByIdAsc(saleId))
                .hasSize(3);
        assertThat(productRepository.findById(productId)
                .orElseThrow()
                .getStock())
                .isEqualTo(8);

        CheckoutRequest altered = splitRequest(
                productId,
                2,
                payment(PaymentMethod.CASH, "600.00"),
                payment(PaymentMethod.UPI, "400.00")
        );

        assertThatThrownBy(() -> saleService.checkout(
                altered,
                "admin",
                "split-int-key-2"
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("different checkout");

        assertThat(salePaymentRepository
                .findBySaleIdOrderByIdAsc(saleId))
                .hasSize(3);
        assertThat(productRepository.findById(productId)
                .orElseThrow()
                .getStock())
                .isEqualTo(8);
    }

    @Test
    void rejectedSplitPaymentLeavesNoSalePaymentOrStockChange() {

        Long productId = createProduct(
                "Rejected Coffee",
                "890039003",
                "500.00",
                10
        );

        long salesBefore = saleRepository.count();
        long paymentsBefore = salePaymentRepository.count();

        CheckoutRequest underpaid = splitRequest(
                productId,
                2,
                payment(PaymentMethod.CASH, "500.00"),
                payment(PaymentMethod.UPI, "400.00")
        );

        assertThatThrownBy(() -> saleService.checkout(
                underpaid,
                "admin",
                "split-int-key-3"
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Underpayment");

        entityManager.flush();

        assertThat(saleRepository.count()).isEqualTo(salesBefore);
        assertThat(salePaymentRepository.count()).isEqualTo(paymentsBefore);
        assertThat(productRepository.findById(productId)
                .orElseThrow()
                .getStock())
                .isEqualTo(10);
    }

    private Long createProduct(
            String name,
            String barcode,
            String sellingPrice,
            int stock
    ) {
        CreateProductRequest request = new CreateProductRequest();
        request.setName(name);
        request.setBarcode(barcode);
        request.setSellingPrice(new BigDecimal(sellingPrice));
        request.setStock(stock);
        request.setMinStock(2);
        request.setCategory("Grocery");
        request.setTaxRate(BigDecimal.ZERO);
        request.setPurchaseTaxRate(BigDecimal.ZERO);
        request.setItcEligible(false);

        return productService.createProduct(request).getId();
    }

    private CheckoutPaymentRequest payment(
            PaymentMethod method,
            String amount
    ) {
        return new CheckoutPaymentRequest(
                method,
                new BigDecimal(amount)
        );
    }

    private CheckoutRequest splitRequest(
            Long productId,
            int quantity,
            CheckoutPaymentRequest... payments
    ) {
        CheckoutItemRequest item = new CheckoutItemRequest();
        item.setProductId(productId);
        item.setQuantity(quantity);

        CheckoutRequest request = new CheckoutRequest();
        request.setItems(List.of(item));
        request.setDiscount(BigDecimal.ZERO);
        request.setDiscountType(DiscountType.FIXED);
        request.setPayments(List.of(payments));

        return request;
    }
}
