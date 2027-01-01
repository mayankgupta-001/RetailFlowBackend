package com.creator.RetailFlow.sale.controller;

import com.creator.RetailFlow.common.dto.PageResponse;
import com.creator.RetailFlow.sale.dto.CheckoutRequest;
import com.creator.RetailFlow.sale.dto.SaleItemResponse;
import com.creator.RetailFlow.sale.dto.SalePaymentResponse;
import com.creator.RetailFlow.sale.dto.SaleResponse;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.service.SaleService;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/sales")
public class SaleController {

    private final SaleService saleService;

    public SaleController(SaleService saleService) {
        this.saleService = saleService;
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER')")
    @PostMapping("/checkout")
    public ResponseEntity<SaleResponse> checkout(
            @Valid @RequestBody CheckoutRequest request,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey,
            Authentication authentication) {

        // The JWT filter authenticates every request, so the principal is
        // always the signed-in account; its name is the username.
        String soldBy = authentication.getName();
        String key = normalizeIdempotencyKey(idempotencyKey);

        Sale sale;

        try {
            sale = saleService.checkout(request, soldBy, key);
        } catch (DataIntegrityViolationException exception) {
            if (key == null) {
                throw exception;
            }

            /*
             * Another request with the same key won the race and has
             * committed. Return its sale; if the collision came from a
             * different constraint, rethrow the original error.
             */
            sale = saleService
                    .findIdempotentReplay(key, request, soldBy)
                    .orElseThrow(() -> exception);
        }

        return ResponseEntity.ok(toResponse(sale));
    }

    private String normalizeIdempotencyKey(String raw) {

        if (raw == null) {
            return null;
        }

        String key = raw.trim();

        if (key.isEmpty()) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must not be blank"
            );
        }

        if (key.length() > 64) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must be at most 64 characters"
            );
        }

        return key;
    }

    // Open to owners, store admins, and cashiers: finds past invoices by
    // partial invoice number so they can be reprinted. Returns at most 20.
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER')")
    @GetMapping("/lookup")
    public List<SaleResponse> lookup(
            @RequestParam(value = "query", defaultValue = "") String query) {
        return saleService.lookupSales(query)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER')")
    @GetMapping("/{id}")
    public ResponseEntity<SaleResponse> getById(@PathVariable Long id) {
        Sale sale = saleService.getById(id);
        return ResponseEntity.ok(toResponse(sale));
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER')")
    @GetMapping("/invoice/{invoiceNumber}")
    public ResponseEntity<SaleResponse> getByInvoiceNumber(@PathVariable String invoiceNumber) {
        Sale sale = saleService.getByInvoiceNumber(invoiceNumber);
        return ResponseEntity.ok(toResponse(sale));
    }

    // Revenue reports stay limited to owners and store admins.
    //
    // Paginated so the payload stays bounded no matter how large the
    // date range is. Response shape: PageResponse
    // (content, page, size, totalElements, totalPages).
    //
    // Dates are ISO-8601, e.g. from=2026-01-01T00:00:00
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN')")
    @GetMapping
    public PageResponse<SaleResponse> getSalesBetween(
            @RequestParam("from")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime from,
            @RequestParam("to")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime to,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size
    ) {

        if (page < 0) {
            throw new IllegalArgumentException(
                    "'page' must not be negative"
            );
        }

        if (size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "'size' must be between 1 and 100"
            );
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        Page<SaleResponse> responsePage = saleService
                .getSalesBetween(from, to, pageable)
                .map(sale -> toResponse(sale, true));

        return PageResponse.from(responsePage);
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN')")
    @PostMapping("/{id}/void")
    public ResponseEntity<SaleResponse> voidSale(@PathVariable Long id) {
        Sale sale = saleService.voidSale(id);
        return ResponseEntity.ok(toResponse(sale));
    }

    private SaleResponse toResponse(Sale sale) {
        return toResponse(sale, false);
    }

    /*
     * Cost price is deliberately opt-in. Only the owner/store-admin sales
     * report asks for it; checkout, invoice lookup and invoice reprints keep
     * it out of the payload so cashiers never see supplier cost.
     */
    private SaleResponse toResponse(Sale sale, boolean includeCost) {
        SaleResponse response = new SaleResponse();
        response.setId(sale.getId());
        response.setInvoiceNumber(sale.getInvoiceNumber());
        if (sale.getStore() != null) {
            response.setStoreId(sale.getStore().getId());
            response.setStoreName(sale.getStore().getName());
            response.setStoreCode(sale.getStore().getCode());
        }
        response.setSubtotal(sale.getSubtotal());
        response.setDiscount(sale.getDiscount());
        response.setTotal(sale.getTotal());
        response.setTaxableAmount(sale.getTaxableAmount());
        response.setTaxAmount(sale.getTaxAmount());
        response.setCgstAmount(sale.getCgstAmount());
        response.setSgstAmount(sale.getSgstAmount());
        response.setReturnedTotal(sale.getReturnedTotal());
        response.setPendingReturnTotal(sale.getPendingReturnTotal());
        response.setRefundedTaxableAmount(sale.getRefundedTaxableAmount());
        response.setRefundedTaxAmount(sale.getRefundedTaxAmount());
        response.setRefundedCgstAmount(sale.getRefundedCgstAmount());
        response.setRefundedSgstAmount(sale.getRefundedSgstAmount());
        response.setPaymentMethod(sale.getPaymentMethod());

        List<SalePaymentResponse> paymentResponses = sale.getPayments() == null
                ? List.of()
                : sale.getPayments()
                        .stream()
                        .map(payment -> {
                            SalePaymentResponse paymentResponse =
                                    new SalePaymentResponse();
                            paymentResponse.setId(payment.getId());
                            paymentResponse.setMethod(
                                    payment.getPaymentMethod()
                            );
                            paymentResponse.setAmount(payment.getAmount());
                            paymentResponse.setCreatedAt(
                                    payment.getCreatedAt()
                            );
                            return paymentResponse;
                        })
                        .toList();

        response.setPayments(paymentResponses);
        response.setSoldBy(sale.getSoldBy());
        response.setCreatedAt(sale.getCreatedAt());
        response.setVoided(sale.isVoided());

        List<SaleItemResponse> itemResponses = sale.getItems()
                .stream()
                .map(item -> {
                    SaleItemResponse itemResponse = new SaleItemResponse();
                    itemResponse.setId(item.getId());
                    itemResponse.setProductId(
                            item.getProduct() != null
                                    ? item.getProduct().getId()
                                    : null
                    );
                    itemResponse.setProductName(item.getProductName());
                    itemResponse.setBarcode(item.getBarcode());
                    itemResponse.setPrice(item.getPrice());
                    itemResponse.setCostPrice(
                            includeCost ? item.getCostPrice() : null
                    );
                    itemResponse.setPurchaseTaxRate(
                            includeCost ? item.getPurchaseTaxRate() : null
                    );
                    itemResponse.setItcEligible(
                            includeCost ? item.isItcEligible() : null
                    );
                    itemResponse.setQuantity(item.getQuantity());
                    itemResponse.setSubtotal(item.getSubtotal());
                    itemResponse.setTaxRate(item.getTaxRate());
                    itemResponse.setHsnCode(item.getHsnCode());
                    itemResponse.setTaxableAmount(item.getTaxableAmount());
                    itemResponse.setTaxAmount(item.getTaxAmount());
                    itemResponse.setCgstAmount(item.getCgstAmount());
                    itemResponse.setSgstAmount(item.getSgstAmount());
                    itemResponse.setReturnedQuantity(
                            item.getReturnedQuantity()
                    );
                    itemResponse.setPendingReturnQuantity(
                            item.getPendingReturnQuantity()
                    );
                    itemResponse.setRefundedAmount(
                            item.getRefundedAmount()
                    );
                    itemResponse.setRefundedTaxableAmount(
                            item.getRefundedTaxableAmount()
                    );
                    itemResponse.setRefundedTaxAmount(
                            item.getRefundedTaxAmount()
                    );
                    itemResponse.setRefundedCgstAmount(
                            item.getRefundedCgstAmount()
                    );
                    itemResponse.setRefundedSgstAmount(
                            item.getRefundedSgstAmount()
                    );
                    itemResponse.setRestockedQuantity(
                            item.getRestockedQuantity()
                    );
                    return itemResponse;
                })
                .toList();

        response.setItems(itemResponses);
        return response;
    }
}