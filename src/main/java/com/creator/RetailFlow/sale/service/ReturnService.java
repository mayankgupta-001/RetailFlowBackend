package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.service.StoreContext;
import com.creator.RetailFlow.business.service.StoreContextService;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.service.InventoryService;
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
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private final CreditNoteNumberGenerator creditNoteNumberGenerator;
    private final StoreContextService storeContextService;

    @Autowired
    public ReturnService(
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            SaleReturnRepository saleReturnRepository,
            InventoryService inventoryService,
            CreditNoteNumberGenerator creditNoteNumberGenerator,
            StoreContextService storeContextService
    ) {
        this.saleRepository = saleRepository;
        this.saleItemRepository = saleItemRepository;
        this.saleReturnRepository = saleReturnRepository;
        this.inventoryService = inventoryService;
        this.creditNoteNumberGenerator = creditNoteNumberGenerator;
        this.storeContextService = storeContextService;
    }

    /*
     * Kept for lightweight unit tests and older wiring. Production injection
     * always uses the full constructor above.
     */
    public ReturnService(
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            SaleReturnRepository saleReturnRepository,
            InventoryService inventoryService,
            CreditNoteNumberGenerator creditNoteNumberGenerator
    ) {
        this(
                saleRepository,
                saleItemRepository,
                saleReturnRepository,
                inventoryService,
                creditNoteNumberGenerator,
                null
        );
    }

    @Transactional
    public SaleReturn createReturn(
            Long saleId,
            CreateReturnRequest request,
            String createdBy,
            boolean approveImmediately
    ) {
        return createReturn(
                saleId,
                request,
                createdBy,
                approveImmediately,
                null
        );
    }

    /*
     * idempotencyKey is optional: callers that do not send one keep the
     * old behaviour. When present, a replay returns the return that was
     * already committed instead of reserving the units and money twice.
     */
    @Transactional
    public SaleReturn createReturn(
            Long saleId,
            CreateReturnRequest request,
            String createdBy,
            boolean approveImmediately,
            String idempotencyKey
    ) {

        validateRequest(request);

        StoreContext context = resolveContext();

        if (idempotencyKey != null) {
            Optional<SaleReturn> previous =
                    saleReturnRepository.findByIdempotencyKey(
                            idempotencyKey
                    );

            if (previous.isPresent()) {
                return replay(
                        previous.get(),
                        request,
                        createdBy,
                        approveImmediately,
                        context
                );
            }
        }

        Sale sale = lockSale(saleId);

        requireAccessToSale(sale, context);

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
        saleReturn.setStore(originatingStore(sale, context));
        saleReturn.setStatus(SaleReturnStatus.PENDING);
        saleReturn.setReason(trimToNull(request.getReason()));
        saleReturn.setRefundMethod(
                resolveRefundMethod(request.getRefundMethod(), sale)
        );
        saleReturn.setRestocked(
                request.getRestocked() == null || request.getRestocked()
        );
        saleReturn.setCreatedBy(createdBy);
        saleReturn.setCreatedAt(LocalDateTime.now());
        saleReturn.setReturnNumber(returnNumberFor(sale));
        saleReturn.setIdempotencyKey(idempotencyKey);
        saleReturn.setRequestHash(
                idempotencyKey == null
                        ? null
                        : requestHash(
                                request,
                                createdBy,
                                approveImmediately
                        )
        );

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

        /*
         * Flush inside this transaction so a concurrent request that
         * already committed the same key fails here and rolls the whole
         * reservation back, instead of creating a second return.
         */
        if (idempotencyKey != null) {
            saleReturnRepository.flush();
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

        requireAccessToReturn(saleReturn, resolveContext());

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

        requireAccessToReturn(saleReturn, resolveContext());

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

        Sale sale = saleRepository.findById(saleId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Sale not found with id: " + saleId
                ));

        requireAccessToSale(sale, resolveContext());

        List<SaleReturn> returns = saleReturnRepository
                .findBySaleIdOrderByCreatedAtDesc(saleId);

        returns.forEach(this::initializeForResponse);

        return returns;
    }

    @Transactional
    public Page<SaleReturn> getReturns(
            SaleReturnStatus status,
            String query,
            Pageable pageable
    ) {

        StoreContext context = resolveContext();
        String normalized = normalizeQuery(query);

        Page<SaleReturn> page = context == null
                ? saleReturnRepository.search(
                        status,
                        normalized,
                        pageable
                )
                : saleReturnRepository.searchInStore(
                        context.storeId(),
                        status,
                        normalized,
                        pageable
                );

        // The controller maps the page after this transaction closes.
        page.getContent().forEach(this::initializeForResponse);

        return page;
    }

    /*
     * Full list for the CSV export. The export covers one date window
     * (and optionally one status), so it is deliberately not paginated;
     * the frontend turns the rows into a file.
     */
    @Transactional
    public List<SaleReturn> getReturnsForExport(
            LocalDateTime from,
            LocalDateTime to,
            SaleReturnStatus status
    ) {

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

        StoreContext context = resolveContext();

        List<SaleReturn> returns = context == null
                ? saleReturnRepository.findForExport(from, to, status)
                : saleReturnRepository.findForExportInStore(
                        context.storeId(),
                        from,
                        to,
                        status
                );

        returns.forEach(this::initializeForResponse);

        return returns;
    }

    /*
     * Used by the controller after a unique-key collision: the request
     * that won has committed, so return its return. Runs outside the
     * rolled-back transaction because the controller is not transactional.
     */
    public Optional<SaleReturn> findIdempotentReplay(
            String idempotencyKey,
            CreateReturnRequest request,
            String createdBy,
            boolean approveImmediately
    ) {
        StoreContext context = resolveContext();
        return saleReturnRepository.findByIdempotencyKey(idempotencyKey)
                .map(previous -> replay(
                        previous,
                        request,
                        createdBy,
                        approveImmediately,
                        context
                ));
    }

    private SaleReturn replay(
            SaleReturn previous,
            CreateReturnRequest request,
            String createdBy,
            boolean approveImmediately,
            StoreContext context
    ) {

        requireAccessToReturn(previous, context);

        String expectedHash = requestHash(
                request,
                createdBy,
                approveImmediately
        );

        if (previous.getRequestHash() == null
                || !previous.getRequestHash().equals(expectedHash)) {

            throw new IllegalArgumentException(
                    "This Idempotency-Key was already used for a different return"
            );
        }

        initializeForResponse(previous);

        return previous;
    }

    @Transactional
    public SaleReturn getById(Long id) {

        SaleReturn saleReturn = saleReturnRepository.findWithItemsById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Return not found with id: " + id
                ));

        requireAccessToReturn(saleReturn, resolveContext());
        initializeForResponse(saleReturn);

        return saleReturn;
    }

    private void applyApproval(
            SaleReturn saleReturn,
            Sale sale,
            String reviewedBy
    ) {

        Map<Long, Integer> restockByProductId = new TreeMap<>();
        Map<Long, Integer> damagedByProductId = new TreeMap<>();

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
            } else {
                /*
                 * The units are refunded but stay out of stock. Log them
                 * so the missing inventory is explainable later.
                 */
                damagedByProductId.merge(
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

        // Damaged units never move stock; the log is the audit trail.
        for (Map.Entry<Long, Integer> entry
                : damagedByProductId.entrySet()) {

            inventoryService.logDamagedReturn(
                    entry.getKey(),
                    entry.getValue(),
                    "Damaged return " + saleReturn.getReturnNumber()
            );
        }

        /*
         * Credit notes get their own FY-consecutive series, not a serial
         * scoped to the invoice. The counter row is locked until this
         * approval commits, so concurrent approvals cannot share a number.
         */
        if (saleReturn.getCreditNoteNumber() == null) {
            saleReturn.setCreditNoteNumber(
                    creditNoteNumberGenerator.next()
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

    /*
     * ORIGINAL means "reverse the sale's original payment method". The
     * sale only stores CASH / UPI / CARD, so resolve it now rather than
     * leaving an ambiguous method on the audit row.
     */
    private RefundMethod resolveRefundMethod(
            RefundMethod requested,
            Sale sale
    ) {

        if (requested != RefundMethod.ORIGINAL) {
            return requested;
        }

        PaymentMethod paymentMethod = sale.getPaymentMethod();

        if (paymentMethod == null) {
            throw new IllegalArgumentException(
                    "The original payment method is not available for this sale"
            );
        }

        return RefundMethod.valueOf(paymentMethod.name());
    }

    private String normalizeQuery(String query) {

        if (query == null) {
            return "";
        }

        String trimmed = query.trim();

        return trimmed.isEmpty() ? "" : trimmed;
    }

    /*
     * Deterministic fingerprint of everything that changes the return:
     * the creator, the aggregated lines, the reason, the refund method,
     * the restock choice and whether it auto-approves. The same request
     * retried hashes identically; an edited one does not, so it cannot
     * silently reuse a previous return.
     */
    String requestHash(
            CreateReturnRequest request,
            String createdBy,
            boolean approveImmediately
    ) {

        StringBuilder canonical = new StringBuilder();

        canonical.append(createdBy == null ? "" : createdBy)
                .append('|');

        // Merge duplicate lines so the same request hashes identically
        // no matter how the client grouped the items.
        Map<Long, Integer> aggregated = new TreeMap<>();

        for (CreateReturnItemRequest item : request.getItems()) {
            aggregated.merge(
                    item.getSaleItemId(),
                    item.getQuantity(),
                    Integer::sum
            );
        }

        aggregated.forEach((saleItemId, quantity) -> canonical
                .append(saleItemId)
                .append('x')
                .append(quantity)
                .append(','));

        canonical.append("|reason=")
                .append(request.getReason() == null
                        ? ""
                        : request.getReason().trim())
                .append("|refund=")
                .append(request.getRefundMethod())
                .append("|restocked=")
                .append(request.getRestocked() == null
                        || request.getRestocked())
                .append("|auto=")
                .append(approveImmediately);

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            return HexFormat.of().formatHex(
                    digest.digest(
                            canonical.toString()
                                    .getBytes(StandardCharsets.UTF_8)
                    )
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 is not available",
                    exception
            );
        }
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

    private StoreContext resolveContext() {
        return storeContextService == null
                ? null
                : storeContextService.resolve();
    }

    /*
     * A return always belongs to the store that made its originating sale.
     * Selected-store mismatches are refused before any stock or counters
     * move, so a void/return requested from another store can never restock
     * the wrong store's inventory.
     */
    private void requireAccessToSale(Sale sale, StoreContext context) {

        if (context == null || sale == null || sale.getStore() == null) {
            return;
        }

        Long originatingStoreId = sale.getStore().getId();

        if (originatingStoreId != null
                && !originatingStoreId.equals(context.storeId())) {
            throw new AccessDeniedException(
                    "Sale " + sale.getInvoiceNumber()
                            + " belongs to a different store"
            );
        }
    }

    private void requireAccessToReturn(
            SaleReturn saleReturn,
            StoreContext context
    ) {

        if (context == null || saleReturn == null) {
            return;
        }

        Store origin = saleReturn.getStore();
        if (origin == null && saleReturn.getSale() != null) {
            origin = saleReturn.getSale().getStore();
        }
        if (origin == null) {
            return;
        }

        Long originatingStoreId = origin.getId();

        if (originatingStoreId != null
                && !originatingStoreId.equals(context.storeId())) {
            throw new AccessDeniedException(
                    "Return " + saleReturn.getReturnNumber()
                            + " belongs to a different store"
            );
        }
    }

    private Store originatingStore(Sale sale, StoreContext context) {

        if (sale != null && sale.getStore() != null) {
            return sale.getStore();
        }

        return context == null ? null : context.store();
    }

    private void initializeForResponse(SaleReturn saleReturn) {

        // The controller maps after this transaction closes, so touch the
        // associations it needs while the session is still open.
        if (saleReturn.getSale() != null) {
            saleReturn.getSale().getInvoiceNumber();
        }

        Store store = saleReturn.getStore();
        if (store != null) {
            store.getName();
            store.getCode();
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
