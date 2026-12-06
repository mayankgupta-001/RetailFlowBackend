package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.service.InventoryService;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.sale.dto.CreateReturnItemRequest;
import com.creator.RetailFlow.sale.dto.CreateReturnRequest;
import com.creator.RetailFlow.sale.entity.PaymentMethod;
import com.creator.RetailFlow.sale.entity.RefundMethod;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SaleItem;
import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnItem;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;
import com.creator.RetailFlow.sale.repository.SaleRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReturnServiceTest {

    @Mock
    private SaleRepository saleRepository;

    @Mock
    private SaleItemRepository saleItemRepository;

    @Mock
    private SaleReturnRepository saleReturnRepository;

    @Mock
    private InventoryService inventoryService;

    @Mock
    private CreditNoteNumberGenerator creditNoteNumberGenerator;

    @InjectMocks
    private ReturnService returnService;

    @Test
    void createReturnReservesQuantityAndMoneyWithoutMovingStock() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));
        when(saleItemRepository.findByIdAndSaleId(10L, 1L))
                .thenReturn(Optional.of(item));
        when(saleReturnRepository.save(any(SaleReturn.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SaleReturn result = returnService.createReturn(
                1L,
                request(10L, 2),
                "priya",
                false
        );

        assertThat(result.getStatus())
                .isEqualTo(SaleReturnStatus.PENDING);
        assertThat(result.getReturnNumber())
                .isEqualTo("RR-INV-26-27-0001-1");
        assertThat(result.getRefundAmount())
                .isEqualByComparingTo("236.00");
        assertThat(result.getTaxableAmount())
                .isEqualByComparingTo("200.00");
        assertThat(result.getTaxAmount())
                .isEqualByComparingTo("36.00");
        assertThat(result.getCgstAmount())
                .isEqualByComparingTo("18.00");
        assertThat(result.getSgstAmount())
                .isEqualByComparingTo("18.00");

        // The units and money are only reserved until an admin decides.
        assertThat(item.getPendingReturnQuantity()).isEqualTo(2);
        assertThat(item.getReturnedQuantity()).isZero();
        assertThat(item.getPendingRefundAmount())
                .isEqualByComparingTo("236.00");
        assertThat(item.getRefundedAmount())
                .isEqualByComparingTo("0.00");
        assertThat(sale.getPendingReturnTotal())
                .isEqualByComparingTo("236.00");
        assertThat(sale.getReturnedTotal())
                .isEqualByComparingTo("0.00");

        verify(inventoryService, never())
                .adjustStock(any(StockAdjustmentRequest.class));
    }

    @Test
    void createReturnRejectsOverReturn() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");
        item.setReturnedQuantity(4);

        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));
        when(saleItemRepository.findByIdAndSaleId(10L, 1L))
                .thenReturn(Optional.of(item));

        assertThatThrownBy(() -> returnService.createReturn(
                1L,
                request(10L, 2),
                "priya",
                false
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("only 1 remaining");

        verify(saleReturnRepository, never()).save(any());
        verify(inventoryService, never())
                .adjustStock(any(StockAdjustmentRequest.class));
    }

    @Test
    void createReturnRejectsVoidedSale() {

        Sale sale = sale(1L, "INV-26-27-0001");
        sale.setVoided(true);

        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));

        assertThatThrownBy(() -> returnService.createReturn(
                1L,
                request(10L, 1),
                "priya",
                false
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Cannot create a return for a voided sale");

        verify(saleItemRepository, never())
                .findByIdAndSaleId(any(), any());
    }

    @Test
    void createReturnAggregatesDuplicateLines() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));
        when(saleItemRepository.findByIdAndSaleId(10L, 1L))
                .thenReturn(Optional.of(item));
        when(saleReturnRepository.save(any(SaleReturn.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CreateReturnRequest request = request(10L, 1);
        CreateReturnItemRequest second = new CreateReturnItemRequest();
        second.setSaleItemId(10L);
        second.setQuantity(2);
        request.setItems(List.of(request.getItems().get(0), second));

        SaleReturn result = returnService.createReturn(
                1L,
                request,
                "priya",
                false
        );

        assertThat(result.getItems()).hasSize(1);
        assertThat(result.getItems().get(0).getQuantity()).isEqualTo(3);
        assertThat(result.getRefundAmount())
                .isEqualByComparingTo("354.00");
        assertThat(item.getPendingReturnQuantity()).isEqualTo(3);
    }

    @Test
    void approveMovesReservedUnitsAndRestocks() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        SaleReturn pending = pendingReturn(
                sale,
                item,
                2,
                "236.00",
                "200.00",
                "36.00",
                true
        );

        reserve(item, sale, "236.00", "200.00", "36.00");

        when(saleReturnRepository.findByIdForUpdate(20L))
                .thenReturn(Optional.of(pending));
        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));
        when(creditNoteNumberGenerator.next())
                .thenReturn("CN-26-27-0001");

        SaleReturn result = returnService.approve(20L, "admin");

        assertThat(result.getStatus())
                .isEqualTo(SaleReturnStatus.APPROVED);
        assertThat(result.getCreditNoteNumber())
                .isEqualTo("CN-26-27-0001");
        assertThat(result.getReviewedBy()).isEqualTo("admin");
        assertThat(result.getReviewedAt()).isNotNull();

        assertThat(item.getReturnedQuantity()).isEqualTo(2);
        assertThat(item.getPendingReturnQuantity()).isZero();
        assertThat(item.getRefundedAmount())
                .isEqualByComparingTo("236.00");
        assertThat(item.getPendingRefundAmount())
                .isEqualByComparingTo("0.00");
        assertThat(item.getRestockedQuantity()).isEqualTo(2);

        assertThat(sale.getReturnedTotal())
                .isEqualByComparingTo("236.00");
        assertThat(sale.getPendingReturnTotal())
                .isEqualByComparingTo("0.00");
        assertThat(sale.getRefundedTaxableAmount())
                .isEqualByComparingTo("200.00");
        assertThat(sale.getRefundedTaxAmount())
                .isEqualByComparingTo("36.00");

        ArgumentCaptor<StockAdjustmentRequest> captor =
                ArgumentCaptor.forClass(StockAdjustmentRequest.class);

        verify(inventoryService).adjustStock(captor.capture());

        assertThat(captor.getValue().getProductId()).isEqualTo(100L);
        assertThat(captor.getValue().getType())
                .isEqualTo(InventoryTransactionType.STOCK_IN);
        assertThat(captor.getValue().getQuantity()).isEqualTo(2);
    }

    @Test
    void approveWithoutRestockDoesNotTouchInventory() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        SaleReturn pending = pendingReturn(
                sale,
                item,
                2,
                "236.00",
                "200.00",
                "36.00",
                false
        );

        reserve(item, sale, "236.00", "200.00", "36.00");

        when(saleReturnRepository.findByIdForUpdate(20L))
                .thenReturn(Optional.of(pending));
        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));

        SaleReturn result = returnService.approve(20L, "admin");

        assertThat(result.getStatus())
                .isEqualTo(SaleReturnStatus.APPROVED);
        assertThat(item.getReturnedQuantity()).isEqualTo(2);
        assertThat(item.getRestockedQuantity()).isZero();

        verify(inventoryService, never())
                .adjustStock(any(StockAdjustmentRequest.class));
        verify(inventoryService).logDamagedReturn(
                100L,
                2,
                "Damaged return RR-INV-26-27-0001-1"
        );
    }

    @Test
    void rejectReleasesReservationWithoutMovingStock() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        SaleReturn pending = pendingReturn(
                sale,
                item,
                2,
                "236.00",
                "200.00",
                "36.00",
                true
        );

        reserve(item, sale, "236.00", "200.00", "36.00");

        when(saleReturnRepository.findByIdForUpdate(20L))
                .thenReturn(Optional.of(pending));
        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));

        SaleReturn result = returnService.reject(
                20L,
                "admin",
                "Customer changed their mind"
        );

        assertThat(result.getStatus())
                .isEqualTo(SaleReturnStatus.REJECTED);
        assertThat(result.getRejectionReason())
                .isEqualTo("Customer changed their mind");

        assertThat(item.getPendingReturnQuantity()).isZero();
        assertThat(item.getPendingRefundAmount())
                .isEqualByComparingTo("0.00");
        assertThat(item.getReturnedQuantity()).isZero();
        assertThat(item.getRefundedAmount())
                .isEqualByComparingTo("0.00");

        assertThat(sale.getPendingReturnTotal())
                .isEqualByComparingTo("0.00");
        assertThat(sale.getReturnedTotal())
                .isEqualByComparingTo("0.00");

        verify(inventoryService, never())
                .adjustStock(any(StockAdjustmentRequest.class));
    }

    @Test
    void lastReturnOfALineRefundsTheExactRemainder() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 3, "300.00", "54.00");

        // Two of three units were already approved at 118.00 each.
        item.setReturnedQuantity(2);
        item.setRefundedAmount(new BigDecimal("236.00"));
        item.setRefundedTaxableAmount(new BigDecimal("200.00"));
        item.setRefundedTaxAmount(new BigDecimal("36.00"));
        item.setRefundedCgstAmount(new BigDecimal("18.00"));
        item.setRefundedSgstAmount(new BigDecimal("18.00"));

        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));
        when(saleItemRepository.findByIdAndSaleId(10L, 1L))
                .thenReturn(Optional.of(item));
        when(saleReturnRepository.save(any(SaleReturn.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SaleReturn result = returnService.createReturn(
                1L,
                request(10L, 1),
                "priya",
                false
        );

        // 354.00 line net minus 236.00 already refunded.
        assertThat(result.getRefundAmount())
                .isEqualByComparingTo("118.00");
        assertThat(result.getTaxableAmount())
                .isEqualByComparingTo("100.00");
        assertThat(result.getTaxAmount())
                .isEqualByComparingTo("18.00");
    }

    @Test
    void adminCreateAutoApprovesImmediately() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));
        when(saleItemRepository.findByIdAndSaleId(10L, 1L))
                .thenReturn(Optional.of(item));
        when(saleReturnRepository.save(any(SaleReturn.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(creditNoteNumberGenerator.next())
                .thenReturn("CN-26-27-0001");

        SaleReturn result = returnService.createReturn(
                1L,
                request(10L, 2),
                "admin",
                true
        );

        assertThat(result.getStatus())
                .isEqualTo(SaleReturnStatus.APPROVED);
        assertThat(result.getCreditNoteNumber())
                .isEqualTo("CN-26-27-0001");

        assertThat(item.getReturnedQuantity()).isEqualTo(2);
        assertThat(item.getPendingReturnQuantity()).isZero();
        assertThat(item.getRefundedAmount())
                .isEqualByComparingTo("236.00");
        assertThat(item.getRestockedQuantity()).isEqualTo(2);

        assertThat(sale.getReturnedTotal())
                .isEqualByComparingTo("236.00");
        assertThat(sale.getPendingReturnTotal())
                .isEqualByComparingTo("0.00");

        verify(inventoryService)
                .adjustStock(any(StockAdjustmentRequest.class));
    }

    @Test
    void preGstLineRefundsTheDiscountedValue() {

        Sale sale = sale(1L, "INV-26-27-0001");
        sale.setSubtotal(new BigDecimal("100.00"));
        sale.setTotal(new BigDecimal("90.00"));
        sale.setTaxableAmount(null);
        sale.setTaxAmount(null);
        sale.setCgstAmount(null);
        sale.setSgstAmount(null);

        SaleItem item = new SaleItem();
        ReflectionTestUtils.setField(item, "id", 10L);
        item.setSale(sale);
        item.setProduct(product(100L, "Coffee"));
        item.setProductName("Coffee");
        item.setBarcode("BC-100");
        item.setQuantity(1);
        item.setPrice(new BigDecimal("100.00"));
        item.setSubtotal(new BigDecimal("100.00"));
        sale.getItems().add(item);

        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));
        when(saleItemRepository.findByIdAndSaleId(10L, 1L))
                .thenReturn(Optional.of(item));
        when(saleReturnRepository.save(any(SaleReturn.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SaleReturn result = returnService.createReturn(
                1L,
                request(10L, 1),
                "priya",
                false
        );

        // The sale carried a 10% discount, so the refund follows it.
        assertThat(result.getRefundAmount())
                .isEqualByComparingTo("90.00");
        assertThat(result.getTaxableAmount())
                .isEqualByComparingTo("0.00");
        assertThat(result.getTaxAmount())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void approveRejectsANonPendingReturn() {

        SaleReturn approved = new SaleReturn();
        approved.setStatus(SaleReturnStatus.APPROVED);

        when(saleReturnRepository.findByIdForUpdate(20L))
                .thenReturn(Optional.of(approved));

        assertThatThrownBy(
                () -> returnService.approve(20L, "admin")
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Only pending returns can be approved");

        verify(saleRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void createReturnStoresTheIdempotencyKeyAndRequestHash() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));
        when(saleItemRepository.findByIdAndSaleId(10L, 1L))
                .thenReturn(Optional.of(item));
        when(saleReturnRepository.save(any(SaleReturn.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CreateReturnRequest request = request(10L, 2);

        SaleReturn result = returnService.createReturn(
                1L,
                request,
                "priya",
                false,
                "key-1"
        );

        assertThat(result.getIdempotencyKey()).isEqualTo("key-1");
        assertThat(result.getRequestHash()).isEqualTo(
                returnService.requestHash(request, "priya", false)
        );
    }

    @Test
    void createReturnReplaysTheSameReturnForARepeatedKey() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        CreateReturnRequest request = request(10L, 2);

        SaleReturn existing = pendingReturn(
                sale,
                item,
                2,
                "236.00",
                "200.00",
                "36.00",
                true
        );
        existing.setIdempotencyKey("key-1");
        existing.setRequestHash(
                returnService.requestHash(request, "priya", false)
        );

        when(saleReturnRepository.findByIdempotencyKey("key-1"))
                .thenReturn(Optional.of(existing));

        SaleReturn result = returnService.createReturn(
                1L,
                request,
                "priya",
                false,
                "key-1"
        );

        assertThat(result).isSameAs(existing);

        // A replay must not lock the sale or reserve the units again.
        verify(saleRepository, never()).findByIdForUpdate(any());
        verify(saleReturnRepository, never()).save(any());
    }

    @Test
    void createReturnRejectsAKeyReusedForADifferentRequest() {

        Sale sale = sale(1L, "INV-26-27-0001");
        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        SaleReturn existing = pendingReturn(
                sale,
                item,
                2,
                "236.00",
                "200.00",
                "36.00",
                true
        );
        existing.setIdempotencyKey("key-1");
        existing.setRequestHash(
                returnService.requestHash(
                        request(10L, 2),
                        "priya",
                        false
                )
        );

        when(saleReturnRepository.findByIdempotencyKey("key-1"))
                .thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> returnService.createReturn(
                1L,
                request(10L, 3),
                "priya",
                false,
                "key-1"
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("different return");

        verify(saleRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void originalRefundMethodResolvesToTheSalePaymentMethod() {

        Sale sale = sale(1L, "INV-26-27-0001");
        sale.setPaymentMethod(PaymentMethod.CARD);

        SaleItem item = saleItem(sale, 10L, 5, "500.00", "90.00");

        when(saleRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(sale));
        when(saleItemRepository.findByIdAndSaleId(10L, 1L))
                .thenReturn(Optional.of(item));
        when(saleReturnRepository.save(any(SaleReturn.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CreateReturnRequest request = request(10L, 2);
        request.setRefundMethod(RefundMethod.ORIGINAL);

        SaleReturn result = returnService.createReturn(
                1L,
                request,
                "priya",
                false
        );

        assertThat(result.getRefundMethod()).isEqualTo(RefundMethod.CARD);
    }

    @Test
    void getReturnsNormalisesTheSearchQuery() {

        Pageable pageable = PageRequest.of(0, 20);

        when(saleReturnRepository.search(
                SaleReturnStatus.PENDING,
                "INV-26",
                pageable
        )).thenReturn(Page.<SaleReturn>empty());

        Page<SaleReturn> result = returnService.getReturns(
                SaleReturnStatus.PENDING,
                "  INV-26  ",
                pageable
        );

        assertThat(result).isEmpty();
        verify(saleReturnRepository).search(
                SaleReturnStatus.PENDING,
                "INV-26",
                pageable
        );
    }

    private void reserve(
            SaleItem item,
            Sale sale,
            String refund,
            String taxable,
            String tax
    ) {

        BigDecimal taxAmount = new BigDecimal(tax);
        BigDecimal cgst = taxAmount.divide(
                BigDecimal.valueOf(2),
                2,
                RoundingMode.HALF_UP
        );

        item.setPendingReturnQuantity(2);
        item.setPendingRefundAmount(new BigDecimal(refund));
        item.setPendingTaxableAmount(new BigDecimal(taxable));
        item.setPendingTaxAmount(taxAmount);
        item.setPendingCgstAmount(cgst);
        item.setPendingSgstAmount(taxAmount.subtract(cgst));

        sale.setPendingReturnTotal(new BigDecimal(refund));
    }

    private SaleReturn pendingReturn(
            Sale sale,
            SaleItem item,
            int quantity,
            String refund,
            String taxable,
            String tax,
            boolean restocked
    ) {

        BigDecimal taxAmount = new BigDecimal(tax);
        BigDecimal cgst = taxAmount.divide(
                BigDecimal.valueOf(2),
                2,
                RoundingMode.HALF_UP
        );

        SaleReturn saleReturn = new SaleReturn();

        saleReturn.setSale(sale);
        saleReturn.setStatus(SaleReturnStatus.PENDING);
        saleReturn.setReturnNumber("RR-INV-26-27-0001-1");
        saleReturn.setRefundMethod(RefundMethod.CASH);
        saleReturn.setRestocked(restocked);
        saleReturn.setRefundAmount(new BigDecimal(refund));
        saleReturn.setTaxableAmount(new BigDecimal(taxable));
        saleReturn.setTaxAmount(taxAmount);
        saleReturn.setCgstAmount(cgst);
        saleReturn.setSgstAmount(taxAmount.subtract(cgst));

        SaleReturnItem line = new SaleReturnItem();
        line.setSaleReturn(saleReturn);
        line.setSaleItem(item);
        line.setQuantity(quantity);
        line.setRefundAmount(new BigDecimal(refund));
        line.setTaxableAmount(new BigDecimal(taxable));
        line.setTaxAmount(taxAmount);
        line.setCgstAmount(cgst);
        line.setSgstAmount(taxAmount.subtract(cgst));

        saleReturn.getItems().add(line);

        return saleReturn;
    }

    private CreateReturnRequest request(Long saleItemId, int quantity) {

        CreateReturnItemRequest line = new CreateReturnItemRequest();
        line.setSaleItemId(saleItemId);
        line.setQuantity(quantity);

        CreateReturnRequest request = new CreateReturnRequest();
        request.setItems(List.of(line));
        request.setRefundMethod(RefundMethod.CASH);
        request.setRestocked(true);

        return request;
    }

    private Sale sale(Long id, String invoiceNumber) {

        Sale sale = new Sale();
        ReflectionTestUtils.setField(sale, "id", id);
        sale.setInvoiceNumber(invoiceNumber);
        sale.setSubtotal(new BigDecimal("590.00"));
        sale.setTotal(new BigDecimal("590.00"));
        sale.setTaxableAmount(new BigDecimal("500.00"));
        sale.setTaxAmount(new BigDecimal("90.00"));
        sale.setCgstAmount(new BigDecimal("45.00"));
        sale.setSgstAmount(new BigDecimal("45.00"));

        return sale;
    }

    private SaleItem saleItem(
            Sale sale,
            Long id,
            int quantity,
            String taxable,
            String tax
    ) {

        BigDecimal taxAmount = new BigDecimal(tax);
        BigDecimal cgst = taxAmount.divide(
                BigDecimal.valueOf(2),
                2,
                RoundingMode.HALF_UP
        );

        SaleItem item = new SaleItem();
        ReflectionTestUtils.setField(item, "id", id);
        item.setSale(sale);
        item.setProduct(product(100L, "Coffee"));
        item.setProductName("Coffee");
        item.setBarcode("BC-100");
        item.setPrice(new BigDecimal("118.00"));
        item.setQuantity(quantity);
        item.setSubtotal(
                new BigDecimal("118.00")
                        .multiply(BigDecimal.valueOf(quantity))
        );
        item.setTaxableAmount(new BigDecimal(taxable));
        item.setTaxAmount(taxAmount);
        item.setCgstAmount(cgst);
        item.setSgstAmount(taxAmount.subtract(cgst));

        sale.getItems().add(item);

        return item;
    }

    private Product product(Long id, String name) {

        Product product = new Product();
        ReflectionTestUtils.setField(product, "id", id);
        product.setName(name);
        product.setBarcode("BC-" + id);
        product.setSellingPrice(new BigDecimal("118.00"));
        product.setStock(10);
        product.setMinStock(0);

        return product;
    }
}
