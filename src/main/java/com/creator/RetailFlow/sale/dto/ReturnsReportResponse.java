package com.creator.RetailFlow.sale.dto;

import com.creator.RetailFlow.sale.entity.RefundMethod;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/*
 * Aggregated view of the returns requested in a date window. Approved
 * returns drive the money and unit figures; pending and rejected rows
 * are counted so the queue size is visible next to the refunds.
 *
 * The report is built from the audit rows, not the cached counters on
 * sales, so it stays correct even when a sale was recorded before
 * returns existed.
 */
public record ReturnsReportResponse(
        LocalDateTime from,
        LocalDateTime to,
        Summary summary,
        List<MethodBreakdown> byMethod,
        List<ReasonBreakdown> byReason,
        List<ProductBreakdown> byProduct,
        List<CashierBreakdown> byCashier,
        List<DayBreakdown> byDay
) {

    public record Summary(
            long totalReturns,
            long approvedReturns,
            long pendingReturns,
            long rejectedReturns,
            long refundedUnits,
            long damagedUnits,
            // Damaged units whose sale line carried a cost snapshot.
            long damagedCostedUnits,
            BigDecimal refundTotal,
            BigDecimal refundedTaxable,
            BigDecimal refundedTax,
            BigDecimal damagedRefundTotal,
            // Cost of the units that were refunded but not restocked.
            BigDecimal damagedCost,
            long soldUnits,
            // Null when nothing was sold in the window.
            BigDecimal returnRatePct
    ) {
    }

    public record MethodBreakdown(
            RefundMethod method,
            long returns,
            long units,
            BigDecimal refundAmount
    ) {
    }

    public record ReasonBreakdown(
            String reason,
            long returns,
            long units,
            BigDecimal refundAmount
    ) {
    }

    public record ProductBreakdown(
            Long productId,
            String productName,
            long returnedUnits,
            long soldUnits,
            BigDecimal refundAmount,
            long damagedUnits,
            BigDecimal damagedCost,
            BigDecimal returnRatePct
    ) {
    }

    public record CashierBreakdown(
            String cashier,
            long returns,
            long approvedReturns,
            long pendingReturns,
            long rejectedReturns,
            BigDecimal refundAmount
    ) {
    }

    public record DayBreakdown(
            LocalDate date,
            long returns,
            long units,
            BigDecimal refundAmount
    ) {
    }
}
