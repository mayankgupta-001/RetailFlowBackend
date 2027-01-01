package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.business.service.StoreContext;
import com.creator.RetailFlow.business.service.StoreContextService;
import com.creator.RetailFlow.sale.dto.ReturnsReportResponse;
import com.creator.RetailFlow.sale.entity.RefundMethod;
import com.creator.RetailFlow.sale.entity.SaleItem;
import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnItem;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnRepository;
import com.creator.RetailFlow.tax.GstCalculator;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/*
 * Builds the dedicated returns report. The audit rows are the source of
 * truth: approved rows move the money and unit figures, pending and
 * rejected rows only contribute to the queue counts.
 *
 * Damaged returns are refunded but not restocked, so their cost never
 * comes back out of COGS. That cost is reported separately because it is
 * the margin the shop does not recover.
 */
@Service
public class ReturnReportService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final String NO_REASON = "No reason given";
    private static final String UNATTRIBUTED = "Unattributed";

    private final SaleReturnRepository saleReturnRepository;
    private final SaleItemRepository saleItemRepository;
    private final StoreContextService storeContextService;

    @Autowired
    public ReturnReportService(
            SaleReturnRepository saleReturnRepository,
            SaleItemRepository saleItemRepository,
            StoreContextService storeContextService
    ) {
        this.saleReturnRepository = saleReturnRepository;
        this.saleItemRepository = saleItemRepository;
        this.storeContextService = storeContextService;
    }

    /*
     * Kept for lightweight unit tests and older wiring. Production injection
     * always uses the full constructor above.
     */
    public ReturnReportService(
            SaleReturnRepository saleReturnRepository,
            SaleItemRepository saleItemRepository
    ) {
        this(saleReturnRepository, saleItemRepository, null);
    }

    @Transactional
    public ReturnsReportResponse getReport(
            LocalDateTime from,
            LocalDateTime to
    ) {

        validateRange(from, to);

        StoreContext context = storeContextService == null
                ? null
                : storeContextService.resolve();

        List<SaleReturn> returns = context == null
                ? saleReturnRepository.findForReport(from, to)
                : saleReturnRepository.findForReportInStore(
                        context.storeId(),
                        from,
                        to
                );

        Map<Long, Long> soldUnitsByProduct =
                soldUnitsByProduct(from, to, context);

        long approved = 0;
        long pending = 0;
        long rejected = 0;
        long refundedUnits = 0;
        long damagedUnits = 0;
        long damagedCostedUnits = 0;

        BigDecimal refundTotal = BigDecimal.ZERO;
        BigDecimal refundedTaxable = BigDecimal.ZERO;
        BigDecimal refundedTax = BigDecimal.ZERO;
        BigDecimal damagedRefundTotal = BigDecimal.ZERO;
        BigDecimal damagedCost = BigDecimal.ZERO;

        Map<RefundMethod, MethodAccumulator> methods =
                new EnumMap<>(RefundMethod.class);

        for (RefundMethod method : RefundMethod.values()) {
            methods.put(method, new MethodAccumulator(method));
        }

        Map<String, ReasonAccumulator> reasons = new TreeMap<>();
        Map<Long, ProductAccumulator> products = new HashMap<>();
        Map<String, CashierAccumulator> cashiers = new TreeMap<>();
        Map<LocalDate, DayAccumulator> days = new TreeMap<>();

        for (SaleReturn saleReturn : returns) {

            switch (saleReturn.getStatus()) {
                case APPROVED -> approved++;
                case PENDING -> pending++;
                case REJECTED -> rejected++;
            }

            CashierAccumulator cashier = cashiers.computeIfAbsent(
                    cashierName(saleReturn.getCreatedBy()),
                    CashierAccumulator::new
            );

            cashier.addReturn(saleReturn.getStatus());

            if (saleReturn.getStatus() != SaleReturnStatus.APPROVED) {
                continue;
            }

            BigDecimal returnRefund = nz(saleReturn.getRefundAmount());

            refundTotal = refundTotal.add(returnRefund);
            refundedTaxable = refundedTaxable.add(
                    nz(saleReturn.getTaxableAmount())
            );
            refundedTax = refundedTax.add(
                    nz(saleReturn.getTaxAmount())
            );
            cashier.addRefund(returnRefund);

            RefundMethod method = saleReturn.getRefundMethod();

            if (method != null) {
                methods.get(method).addReturn();
            }

            ReasonAccumulator reason = reasons.computeIfAbsent(
                    reasonKey(saleReturn.getReason()),
                    key -> new ReasonAccumulator(
                            reasonLabel(saleReturn.getReason())
                    )
            );

            reason.addReturn();

            long returnUnits = 0;

            for (SaleReturnItem line : saleReturn.getItems()) {

                int quantity = line.getQuantity() == null
                        ? 0
                        : line.getQuantity();

                BigDecimal lineRefund = nz(line.getRefundAmount());

                returnUnits += quantity;

                if (method != null) {
                    methods.get(method).addLine(quantity, lineRefund);
                }

                reason.addLine(quantity, lineRefund);

                SaleItem saleItem = line.getSaleItem();
                Long productId = saleItem.getProduct() == null
                        ? null
                        : saleItem.getProduct().getId();

                ProductAccumulator product = products.computeIfAbsent(
                        productId == null ? -1L : productId,
                        key -> new ProductAccumulator(
                                productId,
                                productName(saleItem)
                        )
                );

                product.addLine(quantity, lineRefund);

                if (!saleReturn.isRestocked()) {
                    damagedUnits += quantity;
                    damagedRefundTotal = damagedRefundTotal.add(lineRefund);

                    BigDecimal cost = saleItem.getCostPrice();

                    if (cost != null) {
                        damagedCostedUnits += quantity;

                        // ITC-aware: full inclusive cost when ITC is not
                        // available, GST-exclusive cost when it is.
                        BigDecimal lineCost = GstCalculator.costBasis(
                                cost,
                                quantity,
                                saleItem.getPurchaseTaxRate(),
                                saleItem.isItcEligible()
                        );

                        damagedCost = damagedCost.add(lineCost);
                        product.addDamaged(quantity, lineCost);
                    }
                }
            }

            refundedUnits += returnUnits;

            if (saleReturn.getCreatedAt() != null) {
                days.computeIfAbsent(
                        saleReturn.getCreatedAt().toLocalDate(),
                        DayAccumulator::new
                ).addReturn(returnUnits, returnRefund);
            }
        }

        long soldUnits = soldUnitsByProduct.values()
                .stream()
                .mapToLong(Long::longValue)
                .sum();

        for (ProductAccumulator product : products.values()) {
            product.soldUnits = soldUnitsByProduct.getOrDefault(
                    product.productId == null ? -1L : product.productId,
                    0L
            );
        }

        List<ReturnsReportResponse.MethodBreakdown> byMethod =
                methods.values()
                        .stream()
                        .map(MethodAccumulator::toBreakdown)
                        .toList();

        List<ReturnsReportResponse.ReasonBreakdown> byReason =
                reasons.values()
                        .stream()
                        .sorted(
                                Comparator
                                        .comparing(
                                                ReasonAccumulator::refund
                                        )
                                        .reversed()
                                        .thenComparing(
                                                Comparator
                                                        .comparingLong(
                                                                ReasonAccumulator
                                                                        ::returns
                                                        )
                                                        .reversed()
                                        )
                        )
                        .map(ReasonAccumulator::toBreakdown)
                        .toList();

        List<ReturnsReportResponse.ProductBreakdown> byProduct =
                products.values()
                        .stream()
                        .sorted(
                                Comparator
                                        .comparing(
                                                ProductAccumulator::refund
                                        )
                                        .reversed()
                                        .thenComparing(
                                                Comparator
                                                        .comparingLong(
                                                                ProductAccumulator
                                                                        ::returnedUnits
                                                        )
                                                        .reversed()
                                        )
                        )
                        .map(ProductAccumulator::toBreakdown)
                        .toList();

        List<ReturnsReportResponse.CashierBreakdown> byCashier =
                cashiers.values()
                        .stream()
                        .sorted(
                                Comparator
                                        .comparing(
                                                CashierAccumulator::refund
                                        )
                                        .reversed()
                                        .thenComparing(
                                                Comparator
                                                        .comparingLong(
                                                                CashierAccumulator
                                                                        ::returns
                                                        )
                                                        .reversed()
                                        )
                        )
                        .map(CashierAccumulator::toBreakdown)
                        .toList();

        List<ReturnsReportResponse.DayBreakdown> byDay =
                days.values()
                        .stream()
                        .sorted(
                                Comparator.comparing(
                                        DayAccumulator::date
                                )
                        )
                        .map(DayAccumulator::toBreakdown)
                        .toList();

        ReturnsReportResponse.Summary summary =
                new ReturnsReportResponse.Summary(
                        returns.size(),
                        approved,
                        pending,
                        rejected,
                        refundedUnits,
                        damagedUnits,
                        damagedCostedUnits,
                        refundTotal,
                        refundedTaxable,
                        refundedTax,
                        damagedRefundTotal,
                        damagedCost,
                        soldUnits,
                        percentage(refundedUnits, soldUnits)
                );

        return new ReturnsReportResponse(
                from,
                to,
                summary,
                byMethod,
                byReason,
                byProduct,
                byCashier,
                byDay
        );
    }

    private Map<Long, Long> soldUnitsByProduct(
            LocalDateTime from,
            LocalDateTime to,
            StoreContext context
    ) {

        Map<Long, Long> soldUnits = new HashMap<>();

        List<Object[]> rows = context == null
                ? saleItemRepository.sumSoldUnitsByProduct(from, to)
                : saleItemRepository.sumSoldUnitsByProductInStore(
                        context.storeId(),
                        from,
                        to
                );

        for (Object[] row : rows) {

            if (row == null || row.length < 2 || row[0] == null) {
                continue;
            }

            soldUnits.put(
                    ((Number) row[0]).longValue(),
                    row[1] == null
                            ? 0L
                            : ((Number) row[1]).longValue()
            );
        }

        return soldUnits;
    }

    private void validateRange(LocalDateTime from, LocalDateTime to) {

        if (from == null || to == null) {
            throw new IllegalArgumentException(
                    "'from' and 'to' are required"
            );
        }

        if (to.isBefore(from)) {
            throw new IllegalArgumentException(
                    "'to' must not be before 'from'"
            );
        }
    }

    private String cashierName(String createdBy) {

        if (createdBy == null || createdBy.isBlank()) {
            return UNATTRIBUTED;
        }

        return createdBy.trim();
    }

    private String reasonKey(String reason) {

        if (reason == null || reason.isBlank()) {
            return "";
        }

        return reason.trim().toLowerCase();
    }

    private String reasonLabel(String reason) {

        if (reason == null || reason.isBlank()) {
            return NO_REASON;
        }

        return reason.trim();
    }

    private String productName(SaleItem saleItem) {

        if (saleItem.getProductName() != null
                && !saleItem.getProductName().isBlank()) {
            return saleItem.getProductName();
        }

        if (saleItem.getProduct() != null
                && saleItem.getProduct().getName() != null) {
            return saleItem.getProduct().getName();
        }

        return "Unknown product";
    }

    private BigDecimal percentage(long part, long total) {

        if (total <= 0) {
            return null;
        }

        return BigDecimal.valueOf(part)
                .multiply(HUNDRED)
                .divide(
                        BigDecimal.valueOf(total),
                        2,
                        RoundingMode.HALF_UP
                );
    }

    private BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static final class MethodAccumulator {

        private final RefundMethod method;
        private long returns;
        private long units;
        private BigDecimal refund = BigDecimal.ZERO;

        private MethodAccumulator(RefundMethod method) {
            this.method = method;
        }

        private void addReturn() {
            returns++;
        }

        private void addLine(int quantity, BigDecimal amount) {
            units += quantity;
            refund = refund.add(amount);
        }

        private ReturnsReportResponse.MethodBreakdown toBreakdown() {
            return new ReturnsReportResponse.MethodBreakdown(
                    method,
                    returns,
                    units,
                    refund
            );
        }
    }

    private static final class ReasonAccumulator {

        private final String label;
        private long returns;
        private long units;
        private BigDecimal refund = BigDecimal.ZERO;

        private ReasonAccumulator(String label) {
            this.label = label;
        }

        private void addReturn() {
            returns++;
        }

        private void addLine(int quantity, BigDecimal amount) {
            units += quantity;
            refund = refund.add(amount);
        }

        private long returns() {
            return returns;
        }

        private BigDecimal refund() {
            return refund;
        }

        private ReturnsReportResponse.ReasonBreakdown toBreakdown() {
            return new ReturnsReportResponse.ReasonBreakdown(
                    label,
                    returns,
                    units,
                    refund
            );
        }
    }

    private static final class ProductAccumulator {

        private final Long productId;
        private final String productName;
        private long returnedUnits;
        private long soldUnits;
        private BigDecimal refund = BigDecimal.ZERO;
        private long damagedUnits;
        private BigDecimal damagedCost = BigDecimal.ZERO;

        private ProductAccumulator(
                Long productId,
                String productName
        ) {
            this.productId = productId;
            this.productName = productName;
        }

        private void addLine(int quantity, BigDecimal amount) {
            returnedUnits += quantity;
            refund = refund.add(amount);
        }

        private void addDamaged(int quantity, BigDecimal cost) {
            damagedUnits += quantity;
            damagedCost = damagedCost.add(cost);
        }

        private long returnedUnits() {
            return returnedUnits;
        }

        private BigDecimal refund() {
            return refund;
        }

        private ReturnsReportResponse.ProductBreakdown toBreakdown() {
            return new ReturnsReportResponse.ProductBreakdown(
                    productId,
                    productName,
                    returnedUnits,
                    soldUnits,
                    refund,
                    damagedUnits,
                    damagedCost,
                    percentage(returnedUnits, soldUnits)
            );
        }

        private BigDecimal percentage(long part, long total) {

            if (total <= 0) {
                return null;
            }

            return BigDecimal.valueOf(part)
                    .multiply(HUNDRED)
                    .divide(
                            BigDecimal.valueOf(total),
                            2,
                            RoundingMode.HALF_UP
                    );
        }
    }

    private static final class CashierAccumulator {

        private final String cashier;
        private long returns;
        private long approvedReturns;
        private long pendingReturns;
        private long rejectedReturns;
        private BigDecimal refund = BigDecimal.ZERO;

        private CashierAccumulator(String cashier) {
            this.cashier = cashier;
        }

        private void addReturn(SaleReturnStatus status) {
            returns++;

            switch (status) {
                case APPROVED -> approvedReturns++;
                case PENDING -> pendingReturns++;
                case REJECTED -> rejectedReturns++;
            }
        }

        private void addRefund(BigDecimal amount) {
            refund = refund.add(amount);
        }

        private long returns() {
            return returns;
        }

        private BigDecimal refund() {
            return refund;
        }

        private ReturnsReportResponse.CashierBreakdown toBreakdown() {
            return new ReturnsReportResponse.CashierBreakdown(
                    cashier,
                    returns,
                    approvedReturns,
                    pendingReturns,
                    rejectedReturns,
                    refund
            );
        }
    }

    private static final class DayAccumulator {

        private final LocalDate date;
        private long returns;
        private long units;
        private BigDecimal refund = BigDecimal.ZERO;

        private DayAccumulator(LocalDate date) {
            this.date = date;
        }

        private void addReturn(long returnUnits, BigDecimal amount) {
            returns++;
            units += returnUnits;
            refund = refund.add(amount);
        }

        private LocalDate date() {
            return date;
        }

        private ReturnsReportResponse.DayBreakdown toBreakdown() {
            return new ReturnsReportResponse.DayBreakdown(
                    date,
                    returns,
                    units,
                    refund
            );
        }
    }
}
