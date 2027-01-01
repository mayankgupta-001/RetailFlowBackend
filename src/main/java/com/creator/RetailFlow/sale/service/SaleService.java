package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.service.StoreContext;
import com.creator.RetailFlow.business.service.StoreContextService;
import com.creator.RetailFlow.discount.entity.Discount;
import com.creator.RetailFlow.discount.service.DiscountService;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.entity.StoreInventory;
import com.creator.RetailFlow.inventory.repository.StoreInventoryRepository;
import com.creator.RetailFlow.inventory.service.InventoryService;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.sale.dto.CheckoutItemRequest;
import com.creator.RetailFlow.sale.dto.CheckoutPaymentRequest;
import com.creator.RetailFlow.sale.dto.CheckoutRequest;
import com.creator.RetailFlow.sale.entity.CheckoutIdempotency;
import com.creator.RetailFlow.sale.entity.DiscountType;
import com.creator.RetailFlow.sale.entity.PaymentMethod;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SaleItem;
import com.creator.RetailFlow.sale.entity.SalePayment;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import com.creator.RetailFlow.sale.repository.CheckoutIdempotencyRepository;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;
import com.creator.RetailFlow.sale.repository.SalePaymentRepository;
import com.creator.RetailFlow.sale.repository.SaleRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnRepository;
import com.creator.RetailFlow.tax.GstCalculator;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Service
public class SaleService {

    private static final BigDecimal MAX_PAYMENT_AMOUNT =
            new BigDecimal("9999999999.99");

    private final SaleRepository saleRepository;
    private final SaleItemRepository saleItemRepository;
    private final ProductRepository productRepository;
    private final InventoryService inventoryService;
    private final DiscountService discountService;
    private final InvoiceNumberGenerator invoiceNumberGenerator;
    private final CheckoutIdempotencyRepository checkoutIdempotencyRepository;
    private final SaleReturnRepository saleReturnRepository;
    private final SalePaymentRepository salePaymentRepository;
    private final StoreInventoryRepository storeInventoryRepository;
    private final StoreContextService storeContextService;

    @Value("${discount.max-amount:5000.00}")
    private BigDecimal maxDiscountAmount = new BigDecimal("5000.00");

    @Autowired
    public SaleService(
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            ProductRepository productRepository,
            InventoryService inventoryService,
            DiscountService discountService,
            InvoiceNumberGenerator invoiceNumberGenerator,
            CheckoutIdempotencyRepository checkoutIdempotencyRepository,
            SaleReturnRepository saleReturnRepository,
            SalePaymentRepository salePaymentRepository,
            StoreInventoryRepository storeInventoryRepository,
            StoreContextService storeContextService
    ) {
        this.saleRepository = saleRepository;
        this.saleItemRepository = saleItemRepository;
        this.productRepository = productRepository;
        this.inventoryService = inventoryService;
        this.discountService = discountService;
        this.invoiceNumberGenerator = invoiceNumberGenerator;
        this.checkoutIdempotencyRepository = checkoutIdempotencyRepository;
        this.saleReturnRepository = saleReturnRepository;
        this.salePaymentRepository = salePaymentRepository;
        this.storeInventoryRepository = storeInventoryRepository;
        this.storeContextService = storeContextService;
    }

    /*
     * Kept for lightweight unit tests and older wiring. Production injection
     * always uses the full constructor above.
     */
    public SaleService(
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            ProductRepository productRepository,
            InventoryService inventoryService,
            DiscountService discountService,
            InvoiceNumberGenerator invoiceNumberGenerator,
            CheckoutIdempotencyRepository checkoutIdempotencyRepository,
            SaleReturnRepository saleReturnRepository,
            SalePaymentRepository salePaymentRepository
    ) {
        this(
                saleRepository,
                saleItemRepository,
                productRepository,
                inventoryService,
                discountService,
                invoiceNumberGenerator,
                checkoutIdempotencyRepository,
                saleReturnRepository,
                salePaymentRepository,
                null,
                null
        );
    }

    @Transactional
    public Sale checkout(CheckoutRequest request, String soldBy) {
        return checkout(request, soldBy, null);
    }

    /*
     * idempotencyKey is optional: callers that do not send one keep the
     * old behaviour. When present, a replayed key returns the sale that
     * was already committed instead of charging the cart twice.
     */
    @Transactional
    public Sale checkout(
            CheckoutRequest request,
            String soldBy,
            String idempotencyKey
    ) {

        if (request == null || request.getItems() == null
                || request.getItems().isEmpty()) {
            throw new IllegalArgumentException(
                    "A sale must contain at least one item"
            );
        }

        if (request.getPayments() != null) {
            validatePaymentEntries(request.getPayments());
        } else if (request.getPaymentMethod() == null) {
            throw new IllegalArgumentException(
                    "Payment method is required"
            );
        }

        if (request.getDiscountType() == null) {
            throw new IllegalArgumentException(
                    "Discount type is required"
            );
        }

        BigDecimal discountValue = request.getDiscount() == null
                ? BigDecimal.ZERO
                : request.getDiscount();

        if (discountValue.signum() < 0) {
            throw new IllegalArgumentException(
                    "Discount cannot be negative"
            );
        }

        /*
         * A scheduled discount and a manual discount are mutually
         * exclusive - no stacking (issue #15, out of scope).
         */
        if (request.getDiscountId() != null
                && discountValue.signum() > 0) {
            throw new IllegalArgumentException(
                    "Use either a manual discount or a scheduled discount, not both"
            );
        }

        StoreContext context = resolveContext();

        /*
         * A retry of a checkout that already committed must not run the
         * work again. Check the key before any product is locked or any
         * stock is touched.
         */
        if (idempotencyKey != null) {
            Optional<CheckoutIdempotency> previous =
                    checkoutIdempotencyRepository.findById(
                            idempotencyKey
                    );

            if (previous.isPresent()) {
                return replay(previous.get(), request, soldBy, context);
            }
        }

        // Aggregate duplicate product lines and validate quantities up
        // front, before locking or touching anything.
        Map<Long, Integer> quantityByProductId = new LinkedHashMap<>();

        for (CheckoutItemRequest itemRequest : request.getItems()) {

            if (itemRequest == null
                    || itemRequest.getProductId() == null
                    || itemRequest.getProductId() <= 0) {

                throw new IllegalArgumentException(
                        "Each item must have a valid product ID"
                );
            }

            Integer requestedQuantity = itemRequest.getQuantity();

            if (requestedQuantity == null || requestedQuantity <= 0) {
                throw new IllegalArgumentException(
                        "Each item quantity must be greater than 0"
                );
            }

            quantityByProductId.merge(
                    itemRequest.getProductId(),
                    requestedQuantity,
                    Integer::sum
            );
        }

        // Lock products in a consistent sorted order across all
        // checkouts, so two concurrent carts touching the same
        // products cannot deadlock waiting on each other's locks.
        List<Long> sortedProductIds = quantityByProductId.keySet()
                .stream()
                .sorted(Comparator.naturalOrder())
                .toList();

        Sale sale = new Sale();
        if (context != null) {
            sale.setStore(context.store());
        }
        sale.setInvoiceNumber(invoiceNumberGenerator.next());

        BigDecimal subtotal = BigDecimal.ZERO;

        Map<Long, Product> lockedProducts = new LinkedHashMap<>();
        Map<Long, BigDecimal> subtotalByProductId = new LinkedHashMap<>();

        // Pass 1:
        // Lock every product, verify stock and calculate subtotals.
        //
        // No stock is mutated yet. If anything fails here, nothing
        // has changed.
        for (Long productId : sortedProductIds) {

            Product product = productRepository
                    .findByIdForUpdate(productId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Product not found with id: " + productId
                    ));

            // Archived products stay in the database for historical
            // invoices/returns, but can never be part of a new sale.
            if (product.isArchived()) {
                throw new IllegalArgumentException(
                        "Product is archived and cannot be sold: "
                                + product.getName()
                );
            }

            requireProductInBusiness(product, context);

            int quantity = quantityByProductId.get(productId);
            int availableStock = availableStock(
                    product,
                    productId,
                    context
            );

            if (availableStock < quantity) {
                throw new IllegalArgumentException(
                        "Insufficient stock for product: "
                                + product.getName()
                                + ". Available stock: "
                                + availableStock
                );
            }

            BigDecimal itemSubtotal = product.getSellingPrice()
                    .multiply(BigDecimal.valueOf(quantity));

            lockedProducts.put(productId, product);
            subtotalByProductId.put(productId, itemSubtotal);

            subtotal = subtotal.add(itemSubtotal);
        }

        /*
         * Calculate the actual discount only after the real subtotal
         * has been calculated from database product prices.
         *
         * The frontend does not control the final discount amount.
         *
         * A scheduled discount is referenced by ID and resolved by the
         * backend (value, type and schedule come from the database).
         */
        BigDecimal discount;
        if (request.getDiscountId() != null) {
            Discount scheduled =
                    discountService.getApplicableDiscount(
                            request.getDiscountId()
                    );
            discount = calculateDiscount(
                    subtotal,
                    scheduled.getValue(),
                    scheduled.getType()
            );
        } else {
            discount = calculateDiscount(
                    subtotal,
                    discountValue,
                    request.getDiscountType()
            );
        }

        /*
         * GST (issue #21). Prices are tax-inclusive, so the discount is
         * apportioned across lines (largest remainder, exact) and each
         * line splits into taxable value + tax. This never changes what
         * the customer pays: taxable + tax == subtotal - discount.
         */
        GstCalculator.Breakdown taxBreakdown = GstCalculator.calculate(
                discount,
                sortedProductIds.stream()
                        .map(productId -> new GstCalculator.Line(
                                subtotalByProductId.get(productId),
                                lockedProducts.get(productId).getTaxRate()
                        ))
                        .toList()
        );

        BigDecimal total = subtotal.subtract(discount);

        /*
         * Resolve and validate payments against the final total before
         * Pass 2 touches stock. Underpayment, overpayment or invalid
         * entries therefore leave inventory and sales untouched.
         */
        PaymentResolution paymentResolution =
                resolvePayments(request, sale, total);

        sale.setSubtotal(subtotal);
        sale.setDiscount(discount);
        sale.setTotal(total);
        sale.setTaxableAmount(taxBreakdown.taxableAmount());
        sale.setTaxAmount(taxBreakdown.taxAmount());
        sale.setCgstAmount(taxBreakdown.cgstAmount());
        sale.setSgstAmount(taxBreakdown.sgstAmount());
        sale.setPaymentMethod(paymentResolution.summaryMethod());
        sale.setSoldBy(soldBy);

        /*
         * Pass 2:
         * Everything has been validated.
         * Now build sale items and reduce stock.
         */
        for (int lineIndex = 0;
             lineIndex < sortedProductIds.size();
             lineIndex++) {

            Long productId = sortedProductIds.get(lineIndex);
            Product product = lockedProducts.get(productId);
            int quantity = quantityByProductId.get(productId);
            BigDecimal itemSubtotal = subtotalByProductId.get(productId);
            GstCalculator.LineTax lineTax =
                    taxBreakdown.lines().get(lineIndex);

            SaleItem saleItem = new SaleItem();

            saleItem.setSale(sale);
            saleItem.setProduct(product);
            saleItem.setProductName(product.getName());
            saleItem.setBarcode(product.getBarcode());
            saleItem.setPrice(product.getSellingPrice());
            // Snapshot the cost and purchase-side GST/ITC at checkout so
            // margin reporting reflects the price paid to the supplier at
            // the time of the sale, not later edits.
            saleItem.setCostPrice(product.getCostPrice());
            saleItem.setPurchaseTaxRate(product.getPurchaseTaxRate());
            saleItem.setItcEligible(product.isItcEligible());
            saleItem.setQuantity(quantity);
            saleItem.setSubtotal(itemSubtotal);

            // Snapshot the tax data: editing the product later must not
            // change an invoice that has already been issued.
            saleItem.setTaxRate(product.getTaxRate());
            saleItem.setHsnCode(product.getHsnCode());
            saleItem.setTaxableAmount(lineTax.taxableAmount());
            saleItem.setTaxAmount(lineTax.taxAmount());
            saleItem.setCgstAmount(lineTax.cgstAmount());
            saleItem.setSgstAmount(lineTax.sgstAmount());

            sale.getItems().add(saleItem);

            StockAdjustmentRequest adjustment =
                    new StockAdjustmentRequest();

            adjustment.setProductId(productId);
            adjustment.setType(InventoryTransactionType.STOCK_OUT);
            adjustment.setQuantity(quantity);
            adjustment.setReason(
                    "Sale " + sale.getInvoiceNumber()
            );

            inventoryService.adjustStock(adjustment);
        }

        sale.getPayments().addAll(paymentResolution.payments());

        Sale saved = saleRepository.save(sale);

        if (idempotencyKey != null) {
            /*
             * saveAndFlush checks the unique key now, inside the same
             * transaction as the sale and the stock movement. A
             * concurrent request with the same key fails here, which
             * rolls the whole checkout back instead of committing a
             * second invoice.
             */
            checkoutIdempotencyRepository.saveAndFlush(
                    new CheckoutIdempotency(
                            idempotencyKey,
                            requestHash(request, soldBy, context),
                            saved
                    )
            );
        }

        return saved;
    }

    /*
     * Used by the controller after a unique-key collision: the request
     * that won has committed, so return its sale. Runs outside the
     * rolled-back transaction because the controller is not transactional.
     */
    @Transactional
    public Optional<Sale> findIdempotentReplay(
            String idempotencyKey,
            CheckoutRequest request,
            String soldBy
    ) {
        StoreContext context = resolveContext();
        return checkoutIdempotencyRepository.findById(idempotencyKey)
                .map(record -> replay(record, request, soldBy, context));
    }

    private Sale replay(
            CheckoutIdempotency record,
            CheckoutRequest request,
            String soldBy,
            StoreContext context
    ) {
        if (context != null
                && record.getSale() != null
                && record.getSale().getStore() != null
                && record.getSale().getStore().getId() != null
                && !context.storeId().equals(
                        record.getSale().getStore().getId()
                )) {
            throw new AccessDeniedException(
                    "The sale for this Idempotency-Key belongs to a different store"
            );
        }

        if (!record.getRequestHash().equals(
                requestHash(request, soldBy, context)
        )) {
            throw new IllegalArgumentException(
                    "This Idempotency-Key was already used for a different checkout"
            );
        }

        Sale sale = saleRepository.findWithItemsById(record.getSale().getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Sale not found for the replayed checkout"
                ));

        // The controller maps the response after this transaction closes.
        sale.getPayments().size();

        return sale;
    }

    /*
     * Deterministic fingerprint of everything that changes what is sold:
     * the cashier, the aggregated lines, the discount and the payments.
     * The same cart retried hashes identically; an edited cart or altered
     * payment split does not, so it cannot silently reuse a sale.
     */
    private String requestHash(
            CheckoutRequest request,
            String soldBy,
            StoreContext context
    ) {
        StringBuilder canonical = new StringBuilder();

        canonical.append(soldBy == null ? "" : soldBy)
                .append("|store=")
                .append(context == null || context.storeId() == null
                        ? ""
                        : context.storeId())
                .append('|');

        // Merge duplicate lines so the same cart hashes identically no
        // matter how the client grouped the items.
        Map<Long, Integer> aggregated = new TreeMap<>();

        for (CheckoutItemRequest item : request.getItems()) {
            aggregated.merge(
                    item.getProductId(),
                    item.getQuantity(),
                    Integer::sum
            );
        }

        aggregated.forEach((productId, quantity) -> canonical
                .append(productId)
                .append('x')
                .append(quantity)
                .append(','));

        canonical.append("|discount=")
                .append(request.getDiscount() == null
                        ? "0"
                        : request.getDiscount()
                                .stripTrailingZeros()
                                .toPlainString())
                .append("|type=")
                .append(request.getDiscountType())
                .append("|discountId=")
                .append(request.getDiscountId() == null
                        ? ""
                        : request.getDiscountId());

        if (request.getPayments() != null) {
            canonical.append("|payments=");

            // Sort the payment entries so the same split submitted in a
            // different order still replays the original sale.
            request.getPayments().stream()
                    .map(payment -> payment.getMethod()
                            + ":"
                            + (payment.getAmount() == null
                                    ? ""
                                    : payment.getAmount()
                                            .stripTrailingZeros()
                                            .toPlainString()))
                    .sorted()
                    .forEach(payment -> canonical
                            .append(payment)
                            .append(','));
        } else {
            canonical.append("|payment=")
                    .append(request.getPaymentMethod());
        }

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

    private void validatePaymentEntries(
            List<CheckoutPaymentRequest> payments
    ) {
        if (payments == null || payments.isEmpty()) {
            throw new IllegalArgumentException(
                    "At least one payment is required"
            );
        }

        for (CheckoutPaymentRequest payment : payments) {
            if (payment == null) {
                throw new IllegalArgumentException(
                        "Each payment entry is required"
                );
            }

            if (payment.getMethod() == null) {
                throw new IllegalArgumentException(
                        "Payment method is required"
                );
            }

            BigDecimal amount = payment.getAmount();

            if (amount == null) {
                throw new IllegalArgumentException(
                        "Payment amount is required"
                );
            }

            if (amount.signum() <= 0) {
                throw new IllegalArgumentException(
                        "Payment amount must be greater than 0"
                );
            }

            if (amount.scale() > 2) {
                throw new IllegalArgumentException(
                        "Payment amount must have at most 2 decimal places"
                );
            }

            if (amount.compareTo(MAX_PAYMENT_AMOUNT) > 0) {
                throw new IllegalArgumentException(
                        "Payment amount is too large"
                );
            }
        }
    }

    private PaymentResolution resolvePayments(
            CheckoutRequest request,
            Sale sale,
            BigDecimal total
    ) {
        List<SalePayment> payments = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        if (request.getPayments() != null) {
            BigDecimal paidTotal = BigDecimal.ZERO;
            Set<PaymentMethod> methods = new LinkedHashSet<>();

            for (CheckoutPaymentRequest entry : request.getPayments()) {
                paidTotal = paidTotal.add(entry.getAmount());
                methods.add(entry.getMethod());
            }

            if (paidTotal.compareTo(total) < 0) {
                throw new IllegalArgumentException(
                        "Underpayment: payments total "
                                + paidTotal.toPlainString()
                                + " but sale total is "
                                + total.toPlainString()
                );
            }

            if (paidTotal.compareTo(total) > 0) {
                throw new IllegalArgumentException(
                        "Overpayment: payments total "
                                + paidTotal.toPlainString()
                                + " but sale total is "
                                + total.toPlainString()
                );
            }

            for (CheckoutPaymentRequest entry : request.getPayments()) {
                SalePayment payment = new SalePayment();
                payment.setSale(sale);
                payment.setPaymentMethod(entry.getMethod());
                payment.setAmount(
                        entry.getAmount().setScale(
                                2,
                                RoundingMode.UNNECESSARY
                        )
                );
                payment.setCreatedAt(now);
                payments.add(payment);
            }

            PaymentMethod summaryMethod = methods.size() == 1
                    ? methods.iterator().next()
                    : null;

            return new PaymentResolution(payments, summaryMethod);
        }

        /*
         * Legacy single-payment request: no amount was supplied, so the
         * whole final total is attributed to the requested method. A
         * zero-total sale (100% discount) has no money movement and
         * therefore no payment row.
         */
        PaymentMethod method = request.getPaymentMethod();

        if (total.signum() > 0) {
            SalePayment payment = new SalePayment();
            payment.setSale(sale);
            payment.setPaymentMethod(method);
            payment.setAmount(
                    total.setScale(2, RoundingMode.UNNECESSARY)
            );
            payment.setCreatedAt(now);
            payments.add(payment);
        }

        return new PaymentResolution(payments, method);
    }

    private BigDecimal calculateDiscount(
            BigDecimal subtotal,
            BigDecimal discountValue,
            DiscountType discountType
    ) {

        if (discountValue == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }

        if (discountType == null) {
            throw new IllegalArgumentException(
                    "Discount type is required"
            );
        }

        if (discountValue.signum() < 0) {
            throw new IllegalArgumentException(
                    "Discount cannot be negative"
            );
        }

        BigDecimal calculatedDiscount;

        switch (discountType) {

            case FIXED -> {
                calculatedDiscount = discountValue;
            }

            case PERCENTAGE -> {

                if (discountValue.compareTo(
                        BigDecimal.valueOf(100)
                ) > 0) {

                    throw new IllegalArgumentException(
                            "Percentage discount cannot exceed 100%"
                    );
                }

                calculatedDiscount = subtotal
                        .multiply(discountValue)
                        .divide(
                                BigDecimal.valueOf(100),
                                2,
                                RoundingMode.HALF_UP
                        );
            }

            default -> throw new IllegalArgumentException(
                    "Unsupported discount type"
            );
        }

        /*
         * A discount can never make the total negative.
         */
        if (calculatedDiscount.compareTo(subtotal) > 0) {
            throw new IllegalArgumentException(
                    "Discount cannot be greater than subtotal"
            );
        }

        /*
         * Enforce the configured maximum discount amount.
         */
        if (calculatedDiscount.compareTo(maxDiscountAmount) > 0) {
            throw new IllegalArgumentException(
                    "Discount exceeds the maximum allowed amount"
            );
        }

        return calculatedDiscount.setScale(
                2,
                RoundingMode.HALF_UP
        );
    }

    public Sale getById(Long id) {

        StoreContext context = resolveContext();

        Sale sale = saleRepository.findWithItemsById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Sale not found with id: " + id
                ));

        requireSaleInStore(sale, context);

        loadPayments(sale);
        initializeSaleForResponse(sale);

        return sale;
    }

    public Sale getByInvoiceNumber(String invoiceNumber) {

        StoreContext context = resolveContext();

        Sale sale = saleRepository.findByInvoiceNumber(invoiceNumber)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Sale not found with invoice number: "
                                + invoiceNumber
                ));

        requireSaleInStore(sale, context);

        loadPayments(sale);
        initializeSaleForResponse(sale);

        return sale;
    }

    // Paginated report listing. Pages the sales in the database, then
    // loads every item (and payment) of the page with two extra queries,
    // so the whole request costs 3 queries regardless of page size
    // (instead of one query per sale, the classic N+1).
    public Page<Sale> getSalesBetween(
            LocalDateTime start,
            LocalDateTime end,
            Pageable pageable
    ) {

        if (start.isAfter(end)) {
            throw new IllegalArgumentException(
                    "'from' must not be after 'to'"
            );
        }

        StoreContext context = resolveContext();

        Page<Sale> page = context == null
                ? saleRepository.findByCreatedAtBetween(
                        start,
                        end,
                        pageable
                )
                : saleRepository.findByStore_IdAndCreatedAtBetween(
                        context.storeId(),
                        start,
                        end,
                        pageable
                );

        loadItemsForPage(page.getContent());
        loadPaymentsForPage(page.getContent());
        page.getContent().forEach(this::initializeSaleForResponse);

        return page;
    }

    // Fetches all items belonging to the given sales in a single query
    // and attaches them to their sale, so the response can be mapped
    // after the transaction/session is gone (open-in-view is disabled).
    private void loadItemsForPage(List<Sale> sales) {

        if (sales.isEmpty()) {
            return;
        }

        Map<Long, List<SaleItem>> itemsBySaleId = saleItemRepository
                .findBySaleIn(sales)
                .stream()
                .collect(Collectors.groupingBy(
                        item -> item.getSale().getId()
                ));

        for (Sale sale : sales) {
            sale.setItems(
                    itemsBySaleId.getOrDefault(
                            sale.getId(),
                            List.of()
                    )
            );
        }
    }

    private void loadPayments(Sale sale) {

        List<SalePayment> payments = salePaymentRepository
                .findBySaleIdOrderByIdAsc(sale.getId());

        sale.setPayments(payments == null ? List.of() : payments);
    }

    private void loadPaymentsForPage(List<Sale> sales) {

        if (sales.isEmpty()) {
            return;
        }

        List<SalePayment> loaded = salePaymentRepository
                .findBySaleInOrderByIdAsc(sales);

        Map<Long, List<SalePayment>> paymentsBySaleId = (loaded == null
                ? List.<SalePayment>of()
                : loaded)
                .stream()
                .collect(Collectors.groupingBy(
                        payment -> payment.getSale().getId()
                ));

        for (Sale sale : sales) {
            sale.setPayments(
                    paymentsBySaleId.getOrDefault(
                            sale.getId(),
                            List.of()
                    )
            );
        }
    }

    // Used by the Invoices page so any logged-in user
    // (including cashiers) can find a past invoice to reprint.
    // Capped at 20 results.
    public List<Sale> lookupSales(String query) {

        String text = query == null
                ? ""
                : query.trim();

        StoreContext context = resolveContext();

        List<Sale> sales = context == null
                ? saleRepository
                        .findTop20ByInvoiceNumberContainingIgnoreCaseOrderByCreatedAtDesc(
                                text
                        )
                : saleRepository
                        .findTop20ByStore_IdAndInvoiceNumberContainingIgnoreCaseOrderByCreatedAtDesc(
                                context.storeId(),
                                text
                        );

        loadPaymentsForPage(sales);
        sales.forEach(this::initializeSaleForResponse);

        return sales;
    }

    @Transactional
    public Sale voidSale(Long id) {

        StoreContext context = resolveContext();

        // Lock the sale so a concurrent return cannot slip between the
        // return check below and the restock.
        Sale sale = saleRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Sale not found with id: " + id
                ));

        requireSaleInStore(sale, context);

        if (sale.isVoided()) {
            throw new IllegalArgumentException(
                    "Sale is already voided"
            );
        }

        /*
         * An approved return already put its units back on the shelf. A
         * pending return will do so when approved. Voiding the whole sale
         * would restock those units a second time, so it is refused until
         * the pending request is rejected.
         */
        if (saleReturnRepository.existsBySaleIdAndStatusIn(
                id,
                List.of(
                        SaleReturnStatus.PENDING,
                        SaleReturnStatus.APPROVED
                )
        )) {
            throw new IllegalArgumentException(
                    "Cannot void a sale that has pending or approved returns"
            );
        }

        for (SaleItem item : sale.getItems()) {

            StockAdjustmentRequest adjustment = new StockAdjustmentRequest();

            adjustment.setProductId(
                    item.getProduct().getId()
            );

            adjustment.setType(
                    InventoryTransactionType.STOCK_IN
            );

            adjustment.setQuantity(
                    item.getQuantity()
            );

            adjustment.setReason(
                    "Void of sale "
                            + sale.getInvoiceNumber()
            );

            inventoryService.adjustStock(adjustment);
        }

        sale.setVoided(true);

        // Initialise the payment collection and store while the session is
        // open so the controller can map the void response after commit.
        sale.getPayments().size();
        initializeSaleForResponse(sale);

        return saleRepository.save(sale);
    }

    private void requireSaleInStore(Sale sale, StoreContext context) {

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

    private void initializeSaleForResponse(Sale sale) {

        if (sale == null || sale.getStore() == null) {
            return;
        }

        Store store = sale.getStore();
        // Touch the fields mapped into SaleResponse while the session is
        // still open (open-in-view is disabled).
        store.getName();
        store.getCode();
    }

    private StoreContext resolveContext() {
        return storeContextService == null
                ? null
                : storeContextService.resolve();
    }

    private void requireProductInBusiness(
            Product product,
            StoreContext context
    ) {

        if (context == null) {
            return;
        }

        Business business = product.getBusiness();
        if (business != null
                && business.getId() != null
                && !context.businessId().equals(business.getId())) {
            throw new ResourceNotFoundException(
                    "Product not found with id: " + product.getId()
            );
        }
    }

    private int availableStock(
            Product product,
            Long productId,
            StoreContext context
    ) {

        if (context != null
                && storeInventoryRepository != null
                && productId != null) {
            Optional<StoreInventory> inventory = storeInventoryRepository
                    .findByStore_IdAndProduct_Id(
                            context.storeId(),
                            productId
                    );

            if (inventory.isPresent()) {
                Integer stock = inventory.get().getStock();
                return stock == null ? 0 : stock;
            }

            if (product.getBusiness() != null) {
                return 0;
            }
        }

        Integer fallbackStock = product.getStock();
        return fallbackStock == null ? 0 : fallbackStock;
    }

    private record PaymentResolution(
            List<SalePayment> payments,
            PaymentMethod summaryMethod
    ) {
    }
}