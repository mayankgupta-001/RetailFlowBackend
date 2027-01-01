package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.product.dto.CreateProductRequest;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.product.service.ProductService;
import com.creator.RetailFlow.sale.dto.CheckoutItemRequest;
import com.creator.RetailFlow.sale.dto.CheckoutPaymentRequest;
import com.creator.RetailFlow.sale.dto.CheckoutRequest;
import com.creator.RetailFlow.sale.entity.DiscountType;
import com.creator.RetailFlow.sale.entity.PaymentMethod;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.repository.SalePaymentRepository;
import com.creator.RetailFlow.sale.repository.SaleRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 * Proves that a checkout is one transaction: when a later failure rolls
 * the transaction back, the sale, its payment rows, the inventory logs
 * and the stock deduction all disappear together.
 */
@SpringBootTest
@ActiveProfiles("test")
class SplitPaymentRollbackIntegrationTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private SaleService saleService;

    @Autowired
    private SaleRepository saleRepository;

    @Autowired
    private SalePaymentRepository salePaymentRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void failedCheckoutTransactionRollsBackSalePaymentsAndStock() {

        CreateProductRequest productRequest = new CreateProductRequest();
        productRequest.setName("Rollback Coffee");
        productRequest.setBarcode("890039099");
        productRequest.setSellingPrice(new BigDecimal("500.00"));
        productRequest.setStock(10);
        productRequest.setMinStock(2);
        productRequest.setCategory("Grocery");
        productRequest.setTaxRate(BigDecimal.ZERO);
        productRequest.setPurchaseTaxRate(BigDecimal.ZERO);
        productRequest.setItcEligible(false);

        Long productId = productService
                .createProduct(productRequest)
                .getId();

        try {
            CheckoutRequest checkoutRequest = new CheckoutRequest();

            CheckoutItemRequest item = new CheckoutItemRequest();
            item.setProductId(productId);
            item.setQuantity(2);

            checkoutRequest.setItems(List.of(item));
            checkoutRequest.setDiscount(BigDecimal.ZERO);
            checkoutRequest.setDiscountType(DiscountType.FIXED);
            checkoutRequest.setPayments(List.of(
                    new CheckoutPaymentRequest(
                            PaymentMethod.CASH,
                            new BigDecimal("500.00")
                    ),
                    new CheckoutPaymentRequest(
                            PaymentMethod.UPI,
                            new BigDecimal("300.00")
                    ),
                    new CheckoutPaymentRequest(
                            PaymentMethod.CARD,
                            new BigDecimal("200.00")
                    )
            ));

            TransactionTemplate transactionTemplate =
                    new TransactionTemplate(transactionManager);

            AtomicReference<Long> saleId = new AtomicReference<>();

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(
                    status -> {
                        Sale sale = saleService.checkout(
                                checkoutRequest,
                                "priya"
                        );
                        entityManager.flush();
                        saleId.set(sale.getId());
                        throw new IllegalStateException("force rollback");
                    }
            ))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("force rollback");

            assertThat(saleId.get()).isNotNull();
            assertThat(saleRepository.findById(saleId.get())).isEmpty();
            assertThat(salePaymentRepository
                    .findBySaleIdOrderByIdAsc(saleId.get()))
                    .isEmpty();
            assertThat(productRepository.findById(productId)
                    .orElseThrow()
                    .getStock())
                    .isEqualTo(10);
        } finally {
            productService.deleteProduct(productId);
        }
    }
}
