package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.service.InventoryService;
import com.creator.RetailFlow.sale.dto.CreateReturnItemRequest;
import com.creator.RetailFlow.sale.dto.CreateReturnRequest;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SaleItem;
import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnItem;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;
import com.creator.RetailFlow.sale.repository.SaleRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnRepository;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/*
 * Returns use an approval workflow. A cashier creates a PENDING request
 * that reserves quantities and money; an admin approves it (moving stock
 * and money) or rejects it (releasing the reservation). An admin who
 * creates a return skips the queue and the return is approved at once.
 */
@Service
public class ReturnService {

    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    private final SaleRepository saleRepository;
    private final SaleItemRepository saleItemRepository;
    private final SaleReturnRepository saleReturnRepository;
    private final InventoryService inventoryService;

    public ReturnService(
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            SaleReturnRepository saleReturnRepository,
            InventoryService inventoryService
    ) {
        this.saleRepository = saleRepository;
        this.saleItemRepository = saleItemRepository;
        this.saleReturnRepository = saleReturnRepository;
        this.inventoryService = inventoryService;
    }

    @Transactional
    public SaleReturn createReturn(
            Long saleId,
            CreateReturnRequest request,
            String createdBy,
            boolean approveImmediately
    ) {

        validateRequest(request);

        Sale sale = lockSale(saleId);

        if (sale.isVoided()) {
            throw new IllegalArgumentException(
                    "Cannot create a return for a voided sale"
            );
        }

        // Aggregate duplicate lines so the same sale item cannot be
        // listed twice to slip past the remaining-quantity check.
        Map<Long, Integer> quantityBySaleItemId = new LinkedHashMap<>();

        for (CreateReturnItemRequest line : request.getItems()) {

            if (line == null
                    || line.getSaleItemId() == null
                    || line.getSaleItemId() <= 0) {

                throw new IllegalArgumentException(
                        "Each return line must have a valid sale item ID"
                );
            }

            if (line.getQuantity() == null || line.getQuantity() <= 0) {
                throw new IllegalArgumentException(
                        "Each return quantity must be greater than 0"
                );
            }

            quantityBySaleItemId.merge(
                    line.getSaleItemId(),
                    line.getQuantity(),
                    Integer::sum
            );
        }

        SaleReturn saleReturn = new SaleReturn();

        saleReturn.setSale(sale);
        saleReturn.setStatus(SaleReturnStatus.PENDING);
        saleReturn.setReason(trimToNull(request.getReason()));
        saleReturn.setRefundMethod(request.getRefundMethod());
        saleReturn.setRestocked(
                request.getRestocked() == null || request.getRestocked()
        );
        saleReturn.setCreatedBy(createdBy);
        saleReturn.setCreatedAt(LocalDateTime.now());
        saleReturn.setReturnNumber(returnNumberFor(sale));

        BigDecimal refundTotal = BigDecimal.ZERO;
        BigDecimal taxableTotal = BigDecimal.ZERO;
        BigDecimal taxTotal = BigDecimal.ZERO;
        BigDecimal cgstTotal = BigDecimal.ZERO;
        BigDecimal sgstTotal = BigDecimal.ZERO;

        for (Map.Entry<Long, Integer> entry
                : quantityBySaleItemId.entrySet()) {

            SaleItem saleItem = saleItemRepository
                    .findByIdAndSaleId(entry.getKey(), saleId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Sale item not found on this invoice: "
                                    + entry.getKey()
                    ));

            int quantity = entry.getValue();
            int remaining = saleItem.getQuantity()
                    - saleItem.getReturnedQuantity()
                    - saleItem.getPendingReturnQuantity();

            if (quantity > remaining) {
                throw new IllegalArgumentException(
                        "Cannot return " + quantity + " of "
                                + saleItem.getProductName()
                                + "; only " + remaining + " remaining"
                );
            }

            Refund refund = calculateRefund(sale, saleItem, quantity);

            SaleReturnItem returnItem = new SaleReturnItem();

            returnItem.setSaleReturn(saleReturn);
            returnItem.setSaleItem(saleItem);
            returnItem.setQuantity(quantity);
            returnItem.setRefundAmount(refund.refund());
            returnItem.setTaxableAmount(refund.taxable());
            returnItem.setTaxAmount(refund.tax());
            returnItem.setCgstAmount(refund.cgst());
            returnItem.setSgstAmount(refund.sgst());

            saleReturn.getItems().add(returnItem);

            // Reserve the units and the money while the admin decides.
            saleItem.setPendingReturnQuantity(
                    saleItem.getPendingReturnQuantity() + quantity
            );
            saleItem.setPendingRefundAmount(
                    nz(saleItem.getPendingRefundAmount())
                            .add(refund.refund())
            );
            saleItem.setPendingTaxableAmount(
                    nz(saleItem.getPendingTaxableAmount())
                            .add(refund.taxable())
            );
            saleItem.setPendingTaxAmount(
                    nz(saleItem.getPendingTaxAmount())
                            .add(refund.tax())
            );
            saleItem.setPendingCgstAmount(
                    nz(saleItem.getPendingCgstAmount())
                            .add(refund.cgst())
            );
            saleItem.setPendingSgstAmount(
                    nz(saleItem.getPendingSgstAmount())
                            .add(refund.sgst())
            );

            refundTotal = refundTotal.add(refund.refund());
            taxableTotal = taxableTotal.add(refund.taxable());
            taxTotal = taxTotal.add(refund.tax());
            cgstTotal = cgstTotal.add(refund.cgst());
            sgstTotal = sgstTotal.add(refund.sgst());
        }

        saleReturn.setRefundAmount(refundTotal);
        saleReturn.setTaxableAmount(taxableTotal);
        saleReturn.setTaxAmount(taxTotal);
        saleReturn.setCgstAmount(cgstTotal);
        saleReturn.setSgstAmount(sgstTotal);

        sale.setPendingReturnTotal(
                nz(sale.getPendingReturnTotal()).add(refundTotal)
        );

        SaleReturn saved = saleReturnRepository.save(saleReturn);
        saleRepository.save(sale);

        if (approveImmediately) {
            applyApproval(saved, sale, createdBy);
        }

        initializeForResponse(saved);

        return saved;
    }

    @Transactional
    public SaleReturn approve(Long returnId, String reviewedBy) {

        SaleReturn saleReturn = saleReturnRepository
                .findByIdForUpdate(returnId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Return not found with id: " + returnId
                ));

        if (saleReturn.getStatus() != SaleReturnStatus.PENDING) {
            throw new IllegalArgumentException(
                    "Only pending returns can be approved"
            );
        }

        Sale sale = lockSale(saleReturn.getSale().getId());

        if (sale.isVoided()) {
            throw new IllegalArgumentException(
                    "Cannot approve a return for a voided sale"
            );
        }

        applyApproval(saleReturn, sale, reviewedBy);
        initializeForResponse(saleReturn);

        return saleReturn;
    }

    @Transactional
    public SaleReturn reject(
            Long returnId,
            String reviewedBy,
            String reason
    ) {

        SaleReturn saleReturn = saleReturnRepository
                .findByIdForUpdate(returnId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Return not found with id: " + returnId
                ));

        if (saleReturn.getStatus() != SaleReturnStatus.PENDING) {
            throw new IllegalArgumentException(
                    "Only pending returns can be rejected"
            );
        }

        Sale sale = lockSale(saleReturn.getSale().getId());

        BigDecimal refundTotal = BigDecimal.ZERO;

        for (SaleReturnItem line : saleReturn.getItems()) {

            SaleItem item = line.getSaleItem();
            int quantity = line.getQuantity();

            item.setPendingReturnQuantity(
                    item.getPendingReturnQuantity() - quantity
            );
            item.setPendingRefundAmount(
                    nonNegative(item.getPendingRefundAmount()
                            .subtract(line.getRefundAmount()))
            );
            item.setPendingTaxableAmount(
                    nonNegative(item.getPendingTaxableAmount()
                            .subtract(line.getTaxableAmount()))
            );
            item.setPendingTaxAmount(
                    nonNegative(item.getPendingTaxAmount()
                            .subtract(line.getTaxAmount()))
            );
            item.setPendingCgstAmount(
                    nonNegative(item.getPendingCgstAmount()
                            .subtract(line.getCgstAmount()))
            );
            item.setPendingSgstAmount(
                    nonNegative(item.getPendingSgstAmount()
                            .subtract(line.getSgstAmount()))
            );

            refundTotal = refundTotal.add(line.getRefundAmount());
        }

        sale.setPendingReturnTotal(
                nonNegative(sale.getPendingReturnTotal()
                        .subtract(refundTotal))
        );

        saleReturn.setStatus(SaleReturnStatus.REJECTED);
        saleReturn.setReviewedBy(reviewedBy);
        saleReturn.setReviewedAt(LocalDateTime.now());
        saleReturn.setRejectionReason(trimToNull(reason));

        saleReturnRepository.save(saleReturn);
        saleRepository.save(sale);

        initializeForResponse(saleReturn);

        return saleReturn;
    }

    @Transactional
    public List<SaleReturn> getReturnsForSale(Long saleId) {

        if (!saleRepository.existsById(saleId)) {
            throw new ResourceNotFoundException(
                    "Sale not found with id: " + saleId
            );
        }

        return saleReturnRepository
                .findBySaleIdOrderByCreatedAtDesc(saleId);
    }

    @Transactional
    public List<SaleReturn> getReturns(
            SaleReturnStatus status
    ) {

        if (status == null) {
            return saleReturnRepository.findAllByOrderByCreatedAtDesc();
        }

        return saleReturnRepository
                .findByStatusOrderByCreatedAtAsc(status);
    }

    @Transactional
    public SaleReturn getById(Long id) {

        return saleReturnRepository.findWithItemsById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Return not found with id: " + id
                ));
    }

    private void applyApproval(
            SaleReturn saleReturn,
            Sale sale,
            String reviewedBy
    ) {

        Map<Long, Integer> restockByProductId = new TreeMap<>();

        BigDecimal refundTotal = BigDecimal.ZERO;
        BigDecimal taxableTotal = BigDecimal.ZERO;
        BigDecimal taxTotal = BigDecimal.ZERO;
        BigDecimal cgstTotal = BigDecimal.ZERO;
        BigDecimal sgstTotal = BigDecimal.ZERO;

        for (SaleReturnItem line : saleReturn.getItems()) {

            SaleItem item = line.getSaleItem();
            int quantity = line.getQuantity();

            item.setPendingReturnQuantity(
                    item.getPendingReturnQuantity() - quantity
            );
            item.setReturnedQuantity(
                    item.getReturnedQuantity() + quantity
            );

            item.setPendingRefundAmount(
                    nonNegative(item.getPendingRefundAmount()
                            .subtract(line.getRefundAmount()))
            );
            item.setRefundedAmount(
                    item.getRefundedAmount()
                            .add(line.getRefundAmount())
            );

            item.setPendingTaxableAmount(
                    nonNegative(item.getPendingTaxableAmount()
                            .subtract(line.getTaxableAmount()))
            );
            item.setRefundedTaxableAmount(
                    item.getRefundedTaxableAmount()
                            .add(line.getTaxableAmount())
            );

            item.setPendingTaxAmount(
                    nonNegative(item.getPendingTaxAmount()
                            .subtract(line.getTaxAmount()))
            );
            item.setRefundedTaxAmount(
                    item.getRefundedTaxAmount()
                            .add(line.getTaxAmount())
            );

            item.setPendingCgstAmount(
                    nonNegative(item.getPendingCgstAmount()
                            .subtract(line.getCgstAmount()))
            );
            item.setRefundedCgstAmount(
                    item.getRefundedCgstAmount()
                            .add(line.getCgstAmount())
            );

            item.setPendingSgstAmount(
                    nonNegative(item.getPendingSgstAmount()
                            .subtract(line.getSgstAmount()))
            );
            item.setRefundedSgstAmount(
                    item.getRefundedSgstAmount()
                            .add(line.getSgstAmount())
            );

            if (saleReturn.isRestocked()) {
                item.setRestockedQuantity(
                        item.getRestockedQuantity() + quantity
                );
                restockByProductId.merge(
                        item.getProduct().getId(),
                        quantity,
                        Integer::sum
                );
            }

            refundTotal = refundTotal.add(line.getRefundAmount());
            taxableTotal = taxableTotal.add(line.getTaxableAmount());
            taxTotal = taxTotal.add(line.getTaxAmount());
            cgstTotal = cgstTotal.add(line.getCgstAmount());
            sgstTotal = sgstTotal.add(line.getSgstAmount());
        }

        sale.setPendingReturnTotal(
                nonNegative(sale.getPendingReturnTotal()
                        .subtract(refundTotal))
        );
        sale.setReturnedTotal(
                sale.getReturnedTotal().add(refundTotal)
        );
        sale.setRefundedTaxableAmount(
                sale.getRefundedTaxableAmount().add(taxableTotal)
        );
        sale.setRefundedTaxAmount(
                sale.getRefundedTaxAmount().add(taxTotal)
        );
        sale.setRefundedCgstAmount(
                sale.getRefundedCgstAmount().add(cgstTotal)
        );
        sale.setRefundedSgstAmount(
                sale.getRefundedSgstAmount().add(sgstTotal)
        );

        /*
         * InventoryService locks each product. Apply the restock in
         * sorted product order so two approvals touching the same
         * products cannot deadlock.
         */
        for (Map.Entry<Long, Integer> entry
                : restockByProductId.entrySet()) {

            StockAdjustmentRequest adjustment =
                    new StockAdjustmentRequest();

            adjustment.setProductId(entry.getKey());
            adjustment.setType(InventoryTransactionType.STOCK_IN);
            adjustment.setQuantity(entry.getValue());
            adjustment.setReason(
                    "Return " + saleReturn.getReturnNumber()
            );

            inventoryService.adjustStock(adjustment);
        }

        // Count approved returns BEFORE flipping this one to APPROVED so
        // the current row is not included in its own credit-note number.
        if (saleReturn.getCreditNoteNumber() == null) {
            long approvedCount =
                    saleReturnRepository.countBySaleIdAndStatus(
                            sale.getId(),
                            SaleReturnStatus.APPROVED
                    );

            saleReturn.setCreditNoteNumber(
                    "CN-" + sale.getInvoiceNumber() + "-"
                            + (approvedCount + 1)
            );
        }

        saleReturn.setStatus(SaleReturnStatus.APPROVED);
        saleReturn.setReviewedBy(reviewedBy);
        saleReturn.setReviewedAt(LocalDateTime.now());
        saleReturn.setRejectionReason(null);

        saleReturnRepository.save(saleReturn);
        saleRepository.save(sale);
    }

    /*
     * Refunds the post-discount, tax-inclusive value of the returned
     * units. The last return of a line refunds the exact remainder, so
     * rounding never leaves a paisa behind or over-refunds.
     */
    private Refund calculateRefund(
            Sale sale,
            SaleItem item,
            int quantity
    ) {

        int sold = item.getQuantity() == null ? 0 : item.getQuantity();

        if (sold <= 0) {
            throw new IllegalStateException(
                    "Cannot return a line with no sold quantity"
            );
        }

        BigDecimal lineNetTotal = lineNetTotal(sale, item);
        boolean hasTax = item.getTaxableAmount() != null
                && item.getTaxAmount() != null;

        BigDecimal remainingRefund = nonNegative(
                lineNetTotal
                        .subtract(nz(item.getRefundedAmount()))
                        .subtract(nz(item.getPendingRefundAmount()))
        );

        int remainingQuantity = sold
                - item.getReturnedQuantity()
                - item.getPendingReturnQuantity();

        boolean finalReturn = quantity == remainingQuantity;

        BigDecimal refund;
        BigDecimal taxable;
        BigDecimal tax;
        BigDecimal cgst;
        BigDecimal sgst;

        if (finalReturn) {

            refund = remainingRefund;

            if (hasTax) {
                taxable = nonNegative(
                        nz(item.getTaxableAmount())
                                .subtract(nz(item.getRefundedTaxableAmount()))
                                .subtract(nz(item.getPendingTaxableAmount()))
                );
                tax = nonNegative(
                        nz(item.getTaxAmount())
                                .subtract(nz(item.getRefundedTaxAmount()))
                                .subtract(nz(item.getPendingTaxAmount()))
                );
                cgst = nonNegative(
                        nz(item.getCgstAmount())
                                .subtract(nz(item.getRefundedCgstAmount()))
                                .subtract(nz(item.getPendingCgstAmount()))
                );
                sgst = nonNegative(
                        nz(item.getSgstAmount())
                                .subtract(nz(item.getRefundedSgstAmount()))
                                .subtract(nz(item.getPendingSgstAmount()))
                );
            } else {
                taxable = BigDecimal.ZERO;
                tax = BigDecimal.ZERO;
                cgst = BigDecimal.ZERO;
                sgst = BigDecimal.ZERO;
            }

        } else {

            refund = proportional(lineNetTotal, quantity, sold)
                    .min(remainingRefund);

            if (hasTax) {
                taxable = proportional(
                        item.getTaxableAmount(),
                        quantity,
                        sold
                ).min(refund);

                tax = refund.subtract(taxable);
                cgst = tax.divide(TWO, 2, RoundingMode.HALF_UP);
                sgst = tax.subtract(cgst);
            } else {
                taxable = BigDecimal.ZERO;
                tax = BigDecimal.ZERO;
                cgst = BigDecimal.ZERO;
                sgst = BigDecimal.ZERO;
            }
        }

        return new Refund(refund, taxable, tax, cgst, sgst);
    }

    private BigDecimal lineNetTotal(Sale sale, SaleItem item) {

        if (item.getTaxableAmount() != null
                && item.getTaxAmount() != null) {

            return item.getTaxableAmount()
                    .add(item.getTaxAmount());
        }

        /*
         * Pre-GST lines have no tax snapshot. Their stored subtotal is
         * pre-discount, so apportion the sale's discount by value to
         * avoid refunding more than the customer actually paid.
         */
        BigDecimal subtotal = nz(item.getSubtotal());
        BigDecimal saleSubtotal = nz(sale.getSubtotal());

        if (saleSubtotal.signum() == 0) {
            return subtotal;
        }

        return subtotal
                .multiply(nz(sale.getTotal()))
                .divide(saleSubtotal, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal proportional(
            BigDecimal total,
            int quantity,
            int sold
    ) {

        if (sold <= 0) {
            return BigDecimal.ZERO;
        }

        return total
                .multiply(BigDecimal.valueOf(quantity))
                .divide(
                        BigDecimal.valueOf(sold),
                        2,
                        RoundingMode.HALF_UP
                );
    }

    private String returnNumberFor(Sale sale) {

        long existing =
                saleReturnRepository.countBySaleId(sale.getId());

        return "RR-" + sale.getInvoiceNumber() + "-"
                + (existing + 1);
    }

    private Sale lockSale(Long saleId) {

        return saleRepository.findByIdForUpdate(saleId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Sale not found with id: " + saleId
                ));
    }

    private void validateRequest(CreateReturnRequest request) {

        if (request == null
                || request.getItems() == null
                || request.getItems().isEmpty()) {

            throw new IllegalArgumentException(
                    "A return must contain at least one item"
            );
        }

        if (request.getRefundMethod() == null) {
            throw new IllegalArgumentException(
                    "Refund method is required"
            );
        }
    }

    private void initializeForResponse(SaleReturn saleReturn) {

        // The controller maps after this transaction closes, so touch the
        // associations it needs while the session is still open.
        if (saleReturn.getSale() != null) {
            saleReturn.getSale().getInvoiceNumber();
        }

        for (SaleReturnItem item : saleReturn.getItems()) {
            if (item.getSaleItem() != null
                    && item.getSaleItem().getProduct() != null) {

                item.getSaleItem().getProduct().getId();
            }
        }
    }

    private BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private BigDecimal nonNegative(BigDecimal value) {
        return value.signum() < 0 ? BigDecimal.ZERO : value;
    }

    private String trimToNull(String value) {

        if (value == null) {
            return null;
        }

        String trimmed = value.trim();

        return trimmed.isEmpty() ? null : trimmed;
    }

    private record Refund(
            BigDecimal refund,
            BigDecimal taxable,
            BigDecimal tax,
            BigDecimal cgst,
            BigDecimal sgst
    ) {
    }
}
