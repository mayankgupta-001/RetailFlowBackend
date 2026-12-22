package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.sale.dto.ReturnsReportResponse;
import com.creator.RetailFlow.sale.entity.RefundMethod;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SaleItem;
import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnItem;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReturnReportServiceTest {

    @Mock
    private SaleReturnRepository saleReturnRepository;

    @Mock
    private SaleItemRepository saleItemRepository;

    @InjectMocks
    private ReturnReportService returnReportService;

    private final LocalDateTime from =
            LocalDateTime.of(2026, 12, 1, 0, 0);

    private final LocalDateTime to =
            LocalDateTime.of(2026, 12, 31, 23, 59);

    @Test
    void aggregatesRefundsByMethodReasonProductCashierAndDay() {

        Product coffee = product(100L, "Coffee");
        Product tea = product(200L, "Tea");

        Sale sale = new Sale();

        SaleItem coffeeLine = saleItem(sale, coffee, "20.00");
        SaleItem teaLine = saleItem(sale, tea, "30.00");

        SaleReturn restocked = saleReturn(
                sale,
                "priya",
                SaleReturnStatus.APPROVED,
                RefundMethod.CASH,
                true,
                LocalDateTime.of(2026, 12, 1, 10, 0),
                "236.00",
                "Changed mind"
        );
        restocked.getItems().add(
                line(restocked, coffeeLine, 2, "236.00")
        );

        SaleReturn damaged = saleReturn(
                sale,
                "priya",
                SaleReturnStatus.APPROVED,
                RefundMethod.CASH,
                false,
                LocalDateTime.of(2026, 12, 2, 10, 0),
                "118.00",
                "Damaged"
        );
        damaged.getItems().add(
                line(damaged, teaLine, 1, "118.00")
        );

        SaleReturn upi = saleReturn(
                sale,
                "admin",
                SaleReturnStatus.APPROVED,
                RefundMethod.UPI,
                true,
                LocalDateTime.of(2026, 12, 3, 10, 0),
                "118.00",
                "changed mind"
        );
        upi.getItems().add(
                line(upi, coffeeLine, 1, "118.00")
        );

        SaleReturn pending = saleReturn(
                sale,
                "priya",
                SaleReturnStatus.PENDING,
                RefundMethod.CASH,
                true,
                LocalDateTime.of(2026, 12, 4, 10, 0),
                "118.00",
                "Changed mind"
        );

        SaleReturn rejected = saleReturn(
                sale,
                "admin",
                SaleReturnStatus.REJECTED,
                RefundMethod.CARD,
                true,
                LocalDateTime.of(2026, 12, 5, 10, 0),
                "118.00",
                "Damaged"
        );

        when(saleReturnRepository.findForReport(from, to))
                .thenReturn(List.of(
                        restocked,
                        damaged,
                        upi,
                        pending,
                        rejected
                ));

        when(saleItemRepository.sumSoldUnitsByProduct(from, to))
                .thenReturn(List.of(
                        new Object[]{100L, 10L},
                        new Object[]{200L, 5L}
                ));

        ReturnsReportResponse report =
                returnReportService.getReport(from, to);

        ReturnsReportResponse.Summary summary = report.summary();

        assertThat(summary.totalReturns()).isEqualTo(5);
        assertThat(summary.approvedReturns()).isEqualTo(3);
        assertThat(summary.pendingReturns()).isEqualTo(1);
        assertThat(summary.rejectedReturns()).isEqualTo(1);
        assertThat(summary.refundedUnits()).isEqualTo(4);
        assertThat(summary.refundTotal())
                .isEqualByComparingTo("472.00");
        assertThat(summary.refundedTaxable())
                .isEqualByComparingTo("400.00");
        assertThat(summary.refundedTax())
                .isEqualByComparingTo("72.00");
        assertThat(summary.damagedUnits()).isEqualTo(1);
        assertThat(summary.damagedCostedUnits()).isEqualTo(1);
        assertThat(summary.damagedRefundTotal())
                .isEqualByComparingTo("118.00");
        assertThat(summary.damagedCost())
                .isEqualByComparingTo("30.00");
        assertThat(summary.soldUnits()).isEqualTo(15);
        assertThat(summary.returnRatePct())
                .isEqualByComparingTo("26.67");

        ReturnsReportResponse.MethodBreakdown cash = byMethod(
                report,
                RefundMethod.CASH
        );

        assertThat(cash.returns()).isEqualTo(2);
        assertThat(cash.units()).isEqualTo(3);
        assertThat(cash.refundAmount())
                .isEqualByComparingTo("354.00");

        ReturnsReportResponse.MethodBreakdown upiBreakdown = byMethod(
                report,
                RefundMethod.UPI
        );

        assertThat(upiBreakdown.returns()).isEqualTo(1);
        assertThat(upiBreakdown.units()).isEqualTo(1);

        // Reasons are grouped case-insensitively but keep the first label.
        assertThat(report.byReason()).hasSize(2);

        ReturnsReportResponse.ReasonBreakdown changedMind =
                report.byReason().get(0);

        assertThat(changedMind.reason()).isEqualTo("Changed mind");
        assertThat(changedMind.returns()).isEqualTo(2);
        assertThat(changedMind.units()).isEqualTo(3);
        assertThat(changedMind.refundAmount())
                .isEqualByComparingTo("354.00");

        ReturnsReportResponse.ProductBreakdown coffeeBreakdown =
                byProduct(report, 100L);

        assertThat(coffeeBreakdown.returnedUnits()).isEqualTo(3);
        assertThat(coffeeBreakdown.soldUnits()).isEqualTo(10);
        assertThat(coffeeBreakdown.refundAmount())
                .isEqualByComparingTo("354.00");
        assertThat(coffeeBreakdown.damagedUnits()).isZero();
        assertThat(coffeeBreakdown.returnRatePct())
                .isEqualByComparingTo("30.00");

        ReturnsReportResponse.ProductBreakdown teaBreakdown =
                byProduct(report, 200L);

        assertThat(teaBreakdown.returnedUnits()).isEqualTo(1);
        assertThat(teaBreakdown.soldUnits()).isEqualTo(5);
        assertThat(teaBreakdown.damagedUnits()).isEqualTo(1);
        assertThat(teaBreakdown.damagedCost())
                .isEqualByComparingTo("30.00");
        assertThat(teaBreakdown.returnRatePct())
                .isEqualByComparingTo("20.00");

        assertThat(report.byCashier()).hasSize(2);

        ReturnsReportResponse.CashierBreakdown priya =
                report.byCashier().get(0);

        assertThat(priya.cashier()).isEqualTo("priya");
        assertThat(priya.returns()).isEqualTo(3);
        assertThat(priya.approvedReturns()).isEqualTo(2);
        assertThat(priya.pendingReturns()).isEqualTo(1);
        assertThat(priya.rejectedReturns()).isZero();
        assertThat(priya.refundAmount())
                .isEqualByComparingTo("354.00");

        assertThat(report.byDay()).hasSize(3);
        assertThat(report.byDay().get(0).date())
                .isEqualTo(LocalDateTime.of(2026, 12, 1, 0, 0)
                        .toLocalDate());
        assertThat(report.byDay().get(0).units()).isEqualTo(2);
        assertThat(report.byDay().get(0).refundAmount())
                .isEqualByComparingTo("236.00");
    }

    @Test
    void damagedCostUsesItcEligiblePurchaseCostBasis() {

        Product coffee = product(300L, "Coffee");
        Sale sale = new Sale();
        SaleItem coffeeLine = saleItem(sale, coffee, "600.00");
        coffeeLine.setPurchaseTaxRate(new BigDecimal("12"));
        coffeeLine.setItcEligible(true);

        SaleReturn damaged = saleReturn(
                sale,
                "priya",
                SaleReturnStatus.APPROVED,
                RefundMethod.CASH,
                false,
                LocalDateTime.of(2026, 12, 2, 10, 0),
                "1200.00",
                "Damaged"
        );
        damaged.getItems().add(
                line(damaged, coffeeLine, 1, "1200.00")
        );

        when(saleReturnRepository.findForReport(from, to))
                .thenReturn(List.of(damaged));
        when(saleItemRepository.sumSoldUnitsByProduct(from, to))
                .thenReturn(List.of());

        ReturnsReportResponse report =
                returnReportService.getReport(from, to);

        // ₹600 inclusive at 12% GST -> ₹535.71 GST-exclusive cost when
        // ITC is claimable.
        assertThat(report.summary().damagedCost())
                .isEqualByComparingTo("535.71");
        assertThat(byProduct(report, 300L).damagedCost())
                .isEqualByComparingTo("535.71");

        // Turning ITC off puts the full ₹600 purchase cost back in COGS.
        coffeeLine.setItcEligible(false);

        ReturnsReportResponse withoutItc =
                returnReportService.getReport(from, to);

        assertThat(withoutItc.summary().damagedCost())
                .isEqualByComparingTo("600.00");
    }

    @Test
    void returnRateIsNullWhenNothingWasSoldInTheWindow() {

        Product coffee = product(100L, "Coffee");
        Sale sale = new Sale();
        SaleItem coffeeLine = saleItem(sale, coffee, "20.00");

        SaleReturn saleReturn = saleReturn(
                sale,
                "priya",
                SaleReturnStatus.APPROVED,
                RefundMethod.CASH,
                true,
                LocalDateTime.of(2026, 12, 1, 10, 0),
                "118.00",
                "Changed mind"
        );
        saleReturn.getItems().add(
                line(saleReturn, coffeeLine, 1, "118.00")
        );

        when(saleReturnRepository.findForReport(from, to))
                .thenReturn(List.of(saleReturn));
        when(saleItemRepository.sumSoldUnitsByProduct(from, to))
                .thenReturn(List.of());

        ReturnsReportResponse report =
                returnReportService.getReport(from, to);

        assertThat(report.summary().returnRatePct()).isNull();
        assertThat(report.byProduct().get(0).returnRatePct()).isNull();
    }

    @Test
    void rejectsAnInvertedRangeBeforeQuerying() {

        LocalDateTime earlier = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime later = LocalDateTime.of(2026, 12, 2, 0, 0);

        assertThatThrownBy(
                () -> returnReportService.getReport(later, earlier)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("before");

        verifyNoInteractions(saleReturnRepository, saleItemRepository);
    }

    private ReturnsReportResponse.MethodBreakdown byMethod(
            ReturnsReportResponse report,
            RefundMethod method
    ) {
        return report.byMethod()
                .stream()
                .filter(entry -> entry.method() == method)
                .findFirst()
                .orElseThrow();
    }

    private ReturnsReportResponse.ProductBreakdown byProduct(
            ReturnsReportResponse report,
            Long productId
    ) {
        return report.byProduct()
                .stream()
                .filter(entry -> productId.equals(entry.productId()))
                .findFirst()
                .orElseThrow();
    }

    private SaleReturn saleReturn(
            Sale sale,
            String createdBy,
            SaleReturnStatus status,
            RefundMethod method,
            boolean restocked,
            LocalDateTime createdAt,
            String refund,
            String reason
    ) {

        SaleReturn saleReturn = new SaleReturn();

        saleReturn.setSale(sale);
        saleReturn.setStatus(status);
        saleReturn.setRefundMethod(method);
        saleReturn.setRestocked(restocked);
        saleReturn.setCreatedBy(createdBy);
        saleReturn.setCreatedAt(createdAt);
        saleReturn.setReason(reason);

        BigDecimal refundAmount = new BigDecimal(refund);
        BigDecimal taxable = refundAmount.divide(
                new BigDecimal("1.18"),
                2,
                RoundingMode.HALF_UP
        );

        saleReturn.setRefundAmount(refundAmount);
        saleReturn.setTaxableAmount(taxable);
        saleReturn.setTaxAmount(refundAmount.subtract(taxable));

        return saleReturn;
    }

    private SaleReturnItem line(
            SaleReturn saleReturn,
            SaleItem saleItem,
            int quantity,
            String refund
    ) {

        SaleReturnItem line = new SaleReturnItem();

        line.setSaleReturn(saleReturn);
        line.setSaleItem(saleItem);
        line.setQuantity(quantity);
        line.setRefundAmount(new BigDecimal(refund));

        return line;
    }

    private SaleItem saleItem(
            Sale sale,
            Product product,
            String costPrice
    ) {

        SaleItem item = new SaleItem();

        item.setSale(sale);
        item.setProduct(product);
        item.setProductName(product.getName());
        item.setBarcode(product.getBarcode());
        item.setPrice(new BigDecimal("118.00"));
        item.setCostPrice(new BigDecimal(costPrice));
        item.setQuantity(10);
        item.setSubtotal(new BigDecimal("1180.00"));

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
