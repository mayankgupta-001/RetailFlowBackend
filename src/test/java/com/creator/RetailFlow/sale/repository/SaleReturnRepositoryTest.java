package com.creator.RetailFlow.sale.repository;

import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.repository.BusinessRepository;
import com.creator.RetailFlow.business.repository.StoreRepository;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.sale.entity.PaymentMethod;
import com.creator.RetailFlow.sale.entity.RefundMethod;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SaleItem;
import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnItem;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/*
 * Executes the return search and idempotency lookup against H2. The
 * service tests mock the repository, so this is the guard that the JPQL
 * and the new columns actually work.
 */
@DataJpaTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:sale_return_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
class SaleReturnRepositoryTest {

    @Autowired
    private SaleRepository saleRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private SaleReturnRepository saleReturnRepository;

    @Autowired
    private SaleItemRepository saleItemRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private BusinessRepository businessRepository;

    @Autowired
    private StoreRepository storeRepository;

    private Business business;

    private Store store;

    @BeforeEach
    void setUpBusiness() {
        Business entity = new Business();
        entity.setName("Test Business");
        business = businessRepository.saveAndFlush(entity);

        Store storeEntity = new Store();
        storeEntity.setBusiness(business);
        storeEntity.setName("Test Store");
        storeEntity.setCode("TEST");
        store = storeRepository.saveAndFlush(storeEntity);
    }

    @Test
    void searchFiltersByStatusAndMatchesInvoiceOrRequester() {

        Sale sale = sale("INV-RET-1");
        SaleItem item = item(sale);

        saleRepository.saveAndFlush(sale);

        SaleReturn pending = saleReturn(
                sale,
                item,
                "RR-INV-RET-1-1",
                "priya",
                SaleReturnStatus.PENDING
        );
        SaleReturn approved = saleReturn(
                sale,
                item,
                "RR-INV-RET-1-2",
                "admin",
                SaleReturnStatus.APPROVED
        );

        saleReturnRepository.saveAllAndFlush(List.of(pending, approved));
        entityManager.clear();

        Page<SaleReturn> pendingOnly = saleReturnRepository.search(
                SaleReturnStatus.PENDING,
                "",
                PageRequest.of(0, 10)
        );

        assertThat(pendingOnly.getTotalElements()).isEqualTo(1);
        assertThat(pendingOnly.getContent().get(0).getReturnNumber())
                .isEqualTo("RR-INV-RET-1-1");

        Page<SaleReturn> byInvoice = saleReturnRepository.search(
                null,
                "INV-RET",
                PageRequest.of(0, 10)
        );

        assertThat(byInvoice.getTotalElements()).isEqualTo(2);

        Page<SaleReturn> byRequester = saleReturnRepository.search(
                null,
                "priya",
                PageRequest.of(0, 10)
        );

        assertThat(byRequester.getTotalElements()).isEqualTo(1);
        assertThat(byRequester.getContent().get(0).getCreatedBy())
                .isEqualTo("priya");
    }

    @Test
    void findByIdempotencyKeyLoadsTheReturnWithItsLines() {

        Sale sale = sale("INV-RET-2");
        SaleItem item = item(sale);

        saleRepository.saveAndFlush(sale);

        SaleReturn saleReturn = saleReturn(
                sale,
                item,
                "RR-INV-RET-2-1",
                "priya",
                SaleReturnStatus.PENDING
        );
        saleReturn.setIdempotencyKey("key-2");
        saleReturn.setRequestHash("hash-2");

        saleReturnRepository.saveAndFlush(saleReturn);
        entityManager.clear();

        SaleReturn reloaded = saleReturnRepository
                .findByIdempotencyKey("key-2")
                .orElseThrow();

        assertThat(reloaded.getRequestHash()).isEqualTo("hash-2");
        assertThat(reloaded.getSale().getInvoiceNumber())
                .isEqualTo("INV-RET-2");
        assertThat(reloaded.getItems()).hasSize(1);
        assertThat(reloaded.getItems().get(0).getSaleItem().getProduct().getId())
                .isNotNull();
    }

    @Test
    void findForReportFiltersByCreatedAtWindow() {

        Sale sale = sale("INV-RET-3");
        SaleItem item = item(sale);

        saleRepository.saveAndFlush(sale);

        SaleReturn november = saleReturn(
                sale,
                item,
                "RR-INV-RET-3-1",
                "priya",
                SaleReturnStatus.APPROVED
        );
        november.setCreatedAt(LocalDateTime.of(2026, 11, 30, 23, 59));

        SaleReturn december = saleReturn(
                sale,
                item,
                "RR-INV-RET-3-2",
                "admin",
                SaleReturnStatus.PENDING
        );
        december.setCreatedAt(LocalDateTime.of(2026, 12, 1, 10, 0));

        saleReturnRepository.saveAllAndFlush(
                List.of(november, december)
        );
        entityManager.clear();

        LocalDateTime from = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 12, 31, 23, 59);

        List<SaleReturn> report =
                saleReturnRepository.findForReport(from, to);

        assertThat(report)
                .extracting(SaleReturn::getReturnNumber)
                .containsExactly("RR-INV-RET-3-2");

        // The graph loaded the lines, so the report can read them
        // without an open session.
        assertThat(report.get(0).getItems()).hasSize(1);
        assertThat(report.get(0).getItems().get(0)
                .getSaleItem().getProduct().getId()).isNotNull();

        List<SaleReturn> pendingOnly =
                saleReturnRepository.findForExport(
                        from,
                        to,
                        SaleReturnStatus.PENDING
                );

        assertThat(pendingOnly)
                .extracting(SaleReturn::getReturnNumber)
                .containsExactly("RR-INV-RET-3-2");
    }

    @Test
    void sumSoldUnitsByProductExcludesVoidedSales() {

        Product product = product("BC-SOLD");
        productRepository.saveAndFlush(product);

        Sale kept = sale("INV-SOLD-1");
        kept.getItems().add(item(kept, product, 3));
        saleRepository.saveAndFlush(kept);

        Sale voided = sale("INV-SOLD-2");
        voided.setVoided(true);
        voided.getItems().add(item(voided, product, 5));
        saleRepository.saveAndFlush(voided);

        entityManager.clear();

        List<Object[]> rows =
                saleItemRepository.sumSoldUnitsByProduct(
                        LocalDateTime.now().minusDays(1),
                        LocalDateTime.now().plusDays(1)
                );

        assertThat(rows).hasSize(1);
        assertThat(((Number) rows.get(0)[0]).longValue())
                .isEqualTo(product.getId());
        assertThat(((Number) rows.get(0)[1]).longValue())
                .isEqualTo(3L);
    }

    private Sale sale(String invoiceNumber) {

        Sale sale = new Sale();
        sale.setInvoiceNumber(invoiceNumber);
        sale.setStore(store);
        sale.setSubtotal(new BigDecimal("118.00"));
        sale.setDiscount(BigDecimal.ZERO);
        sale.setTotal(new BigDecimal("118.00"));
        sale.setPaymentMethod(PaymentMethod.CASH);

        return sale;
    }

    private SaleItem item(Sale sale) {

        Product product = product("BC-" + sale.getInvoiceNumber());

        productRepository.saveAndFlush(product);

        SaleItem item = new SaleItem();
        item.setSale(sale);
        item.setProduct(product);
        item.setProductName("Coffee");
        item.setBarcode(product.getBarcode());
        item.setPrice(new BigDecimal("118.00"));
        item.setQuantity(1);
        item.setSubtotal(new BigDecimal("118.00"));

        sale.getItems().add(item);

        return item;
    }

    private SaleItem item(
            Sale sale,
            Product product,
            int quantity
    ) {

        SaleItem item = new SaleItem();
        item.setSale(sale);
        item.setProduct(product);
        item.setProductName(product.getName());
        item.setBarcode(product.getBarcode());
        item.setPrice(new BigDecimal("118.00"));
        item.setQuantity(quantity);
        item.setSubtotal(
                new BigDecimal("118.00").multiply(
                        BigDecimal.valueOf(quantity)
                )
        );

        sale.getItems().add(item);

        return item;
    }

    private Product product(String barcode) {

        Product product = new Product();
        product.setBusiness(business);
        product.setName("Coffee");
        product.setBarcode(barcode);
        product.setSellingPrice(new BigDecimal("118.00"));
        product.setStock(10);
        product.setMinStock(0);
        product.setTaxRate(new BigDecimal("18"));

        return product;
    }

    private SaleReturn saleReturn(
            Sale sale,
            SaleItem item,
            String returnNumber,
            String createdBy,
            SaleReturnStatus status
    ) {

        SaleReturn saleReturn = new SaleReturn();

        saleReturn.setSale(sale);
        saleReturn.setStore(sale.getStore());
        saleReturn.setReturnNumber(returnNumber);
        saleReturn.setStatus(status);
        saleReturn.setRefundMethod(RefundMethod.CASH);
        saleReturn.setCreatedBy(createdBy);

        SaleReturnItem line = new SaleReturnItem();
        line.setSaleReturn(saleReturn);
        line.setSaleItem(item);
        line.setQuantity(1);

        saleReturn.getItems().add(line);

        return saleReturn;
    }
}
