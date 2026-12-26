package com.creator.RetailFlow.product.service;

import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.inventory.service.InventoryService;
import com.creator.RetailFlow.product.dto.CreateProductRequest;
import com.creator.RetailFlow.product.dto.ProductResponse;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.sale.dto.CheckoutItemRequest;
import com.creator.RetailFlow.sale.dto.CheckoutRequest;
import com.creator.RetailFlow.sale.dto.CreateReturnItemRequest;
import com.creator.RetailFlow.sale.dto.CreateReturnRequest;
import com.creator.RetailFlow.sale.entity.DiscountType;
import com.creator.RetailFlow.sale.entity.PaymentMethod;
import com.creator.RetailFlow.sale.entity.RefundMethod;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import com.creator.RetailFlow.sale.service.ReturnReportService;
import com.creator.RetailFlow.sale.service.ReturnService;
import com.creator.RetailFlow.sale.service.SaleService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 * End-to-end H2 coverage for issue #41: archiving replaces deletion
 * when sales history exists, while invoices, returns, inventory history
 * and reports keep resolving the archived product.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ProductArchiveIntegrationTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private SaleService saleService;

    @Autowired
    private ReturnService returnService;

    @Autowired
    private ReturnReportService returnReportService;

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryLogRepository inventoryLogRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void deletingProductWithSalesHistoryArchivesItAndPreservesHistory() {

        Long productId = createProduct("Coffee", "8900001", 10);

        Sale sale = saleService.checkout(
                checkoutRequest(productId, 2),
                "priya"
        );
        entityManager.flush();

        Long saleId = sale.getId();
        Long saleItemId = sale.getItems().get(0).getId();
        String invoiceNumber = sale.getInvoiceNumber();

        productService.deleteProduct(productId);

        Product archived = productRepository.findById(productId).orElseThrow();
        assertThat(archived.isArchived()).isTrue();
        assertThat(archived.getArchivedAt()).isNotNull();

        // Active catalogue, barcode lookup and checkout all reject it.
        assertThat(productService
                .getProducts("", null, PageRequest.of(0, 20))
                .getContent())
                .extracting(ProductResponse::getId)
                .doesNotContain(productId);

        assertThat(productService
                .getArchivedProducts("", null, PageRequest.of(0, 20))
                .getContent())
                .extracting(ProductResponse::getId)
                .contains(productId);

        assertThatThrownBy(() ->
                productService.getProductByBarcode("8900001"))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThatThrownBy(() -> saleService.checkout(
                checkoutRequest(productId, 1),
                "priya"
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("archived");

        // The issued invoice keeps its snapshots and product reference.
        Sale reloadedSale = saleService.getById(saleId);
        assertThat(reloadedSale.getInvoiceNumber()).isEqualTo(invoiceNumber);
        assertThat(reloadedSale.getItems()).hasSize(1);
        assertThat(reloadedSale.getItems().get(0).getProductName())
                .isEqualTo("Coffee");
        assertThat(reloadedSale.getItems().get(0).getPrice())
                .isEqualByComparingTo("118.00");
        assertThat(reloadedSale.getItems().get(0).getProduct().getId())
                .isEqualTo(productId);

        // Inventory history for the archived product is still readable.
        assertThat(inventoryService
                .getProductInventoryHistory(productId, PageRequest.of(0, 20))
                .getTotalElements())
                .isGreaterThanOrEqualTo(1);

        // Returns on the historical sale still work and restock the
        // archived row instead of failing on it.
        CreateReturnItemRequest returnItem = new CreateReturnItemRequest();
        returnItem.setSaleItemId(saleItemId);
        returnItem.setQuantity(1);

        CreateReturnRequest returnRequest = new CreateReturnRequest();
        returnRequest.setItems(List.of(returnItem));
        returnRequest.setRefundMethod(RefundMethod.CASH);
        returnRequest.setRestocked(true);
        returnRequest.setReason("Customer changed mind");

        SaleReturn saleReturn = returnService.createReturn(
                saleId,
                returnRequest,
                "admin",
                true
        );

        assertThat(saleReturn.getStatus())
                .isEqualTo(SaleReturnStatus.APPROVED);
        assertThat(productRepository.findById(productId)
                .orElseThrow()
                .getStock())
                .isEqualTo(9);

        assertThat(returnReportService.getReport(
                LocalDateTime.now().minusDays(1),
                LocalDateTime.now().plusDays(1)
        )).isNotNull();

        // Restoring brings it back to the active catalogue and barcode
        // lookup without losing stock or history.
        ProductResponse restored = productService.restoreProduct(productId);
        assertThat(restored.isArchived()).isFalse();
        assertThat(restored.getArchivedAt()).isNull();
        assertThat(productService.getProductByBarcode("8900001").getId())
                .isEqualTo(productId);
    }

    @Test
    void deletingUnsoldProductPermanentlyDeletesItAndItsInventoryLogs() {

        Long productId = createProduct("Tea", "8900002", 5);

        StockAdjustmentRequest adjustment = new StockAdjustmentRequest();
        adjustment.setProductId(productId);
        adjustment.setType(InventoryTransactionType.STOCK_IN);
        adjustment.setQuantity(3);
        adjustment.setReason("Restock");
        inventoryService.adjustStock(adjustment);

        assertThat(inventoryLogRepository
                .findByProductId(productId, PageRequest.of(0, 20))
                .getTotalElements())
                .isEqualTo(1);

        productService.deleteProduct(productId);

        assertThat(productRepository.findById(productId)).isEmpty();
        assertThat(inventoryLogRepository
                .findByProductId(productId, PageRequest.of(0, 20))
                .getTotalElements())
                .isZero();
    }

    private Long createProduct(String name, String barcode, int stock) {

        CreateProductRequest request = new CreateProductRequest();
        request.setName(name);
        request.setBarcode(barcode);
        request.setSellingPrice(new BigDecimal("118.00"));
        request.setCostPrice(new BigDecimal("60.00"));
        request.setStock(stock);
        request.setMinStock(2);
        request.setCategory("Grocery");
        request.setTaxRate(new BigDecimal("18"));
        request.setPurchaseTaxRate(new BigDecimal("12"));
        request.setItcEligible(true);
        request.setHsnCode("0901");

        return productService.createProduct(request).getId();
    }

    private CheckoutRequest checkoutRequest(Long productId, int quantity) {

        CheckoutItemRequest item = new CheckoutItemRequest();
        item.setProductId(productId);
        item.setQuantity(quantity);

        CheckoutRequest request = new CheckoutRequest();
        request.setItems(List.of(item));
        request.setDiscount(BigDecimal.ZERO);
        request.setDiscountType(DiscountType.FIXED);
        request.setPaymentMethod(PaymentMethod.CASH);

        return request;
    }
}
