package com.creator.RetailFlow.sale.controller;

import com.creator.RetailFlow.auth.service.StoreAuthorizationService;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.common.dto.PageResponse;
import com.creator.RetailFlow.sale.dto.CreateReturnRequest;
import com.creator.RetailFlow.sale.dto.RejectReturnRequest;
import com.creator.RetailFlow.sale.dto.ReturnItemResponse;
import com.creator.RetailFlow.sale.dto.ReturnResponse;
import com.creator.RetailFlow.sale.dto.ReturnsReportResponse;
import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnItem;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import com.creator.RetailFlow.sale.service.ReturnReportService;
import com.creator.RetailFlow.sale.service.ReturnService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api")
public class ReturnController {

    private final ReturnService returnService;
    private final ReturnReportService returnReportService;
    private final StoreAuthorizationService storeAuthorizationService;

    public ReturnController(
            ReturnService returnService,
            ReturnReportService returnReportService,
            StoreAuthorizationService storeAuthorizationService
    ) {
        this.returnService = returnService;
        this.returnReportService = returnReportService;
        this.storeAuthorizationService = storeAuthorizationService;
    }

    /*
     * Open to owners, store admins, and cashiers. A cashier's request
     * waits in PENDING; an owner/store-admin request is approved
     * immediately because that role can approve returns.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER')")
    @PostMapping("/sales/{saleId}/returns")
    public ResponseEntity<ReturnResponse> create(
            @PathVariable Long saleId,
            @Valid @RequestBody CreateReturnRequest request,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey,
            Authentication authentication
    ) {

        String createdBy = authentication.getName();
        boolean approveImmediately = storeAuthorizationService
                .isCurrentRoleIn("BUSINESS_OWNER", "STORE_ADMIN");
        String key = normalizeIdempotencyKey(idempotencyKey);

        SaleReturn saleReturn;

        try {
            saleReturn = returnService.createReturn(
                    saleId,
                    request,
                    createdBy,
                    approveImmediately,
                    key
            );
        } catch (DataIntegrityViolationException exception) {
            if (key == null) {
                throw exception;
            }

            /*
             * Another request with the same key won the race and has
             * committed. Return its return; if the collision came from a
             * different constraint, rethrow the original error.
             */
            saleReturn = returnService
                    .findIdempotentReplay(
                            key,
                            request,
                            createdBy,
                            approveImmediately
                    )
                    .orElseThrow(() -> exception);
        }

        return ResponseEntity.ok(toResponse(saleReturn));
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER')")
    @GetMapping("/sales/{saleId}/returns")
    public List<ReturnResponse> getForSale(@PathVariable Long saleId) {

        return returnService.getReturnsForSale(saleId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /*
     * Owner/store-admin approval queue / history. Without a status, every return is
     * listed newest first; the UI passes status=PENDING for the queue.
     * Paginated so the payload stays bounded no matter how many returns
     * the shop has recorded.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN')")
    @GetMapping("/returns")
    public PageResponse<ReturnResponse> getReturns(
            @RequestParam(value = "status", required = false)
            SaleReturnStatus status,
            @RequestParam(value = "query", defaultValue = "")
            String query,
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

        Page<ReturnResponse> responsePage = returnService
                .getReturns(status, query, pageable)
                .map(this::toResponse);

        return PageResponse.from(responsePage);
    }

    /*
     * Refunds by method, reason, product, cashier and day for one date
     * window. Owner/store-admin only: it exposes cost and margin data.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN')")
    @GetMapping("/returns/report")
    public ReturnsReportResponse getReport(
            @RequestParam("from")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime from,
            @RequestParam("to")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime to
    ) {

        return returnReportService.getReport(from, to);
    }

    /*
     * Full return list for the CSV export. The frontend formats the rows
     * so the file matches the on-screen report exactly.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN')")
    @GetMapping("/returns/export")
    public List<ReturnResponse> exportReturns(
            @RequestParam("from")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime from,
            @RequestParam("to")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime to,
            @RequestParam(value = "status", required = false)
            SaleReturnStatus status
    ) {

        return returnService.getReturnsForExport(from, to, status)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN')")
    @GetMapping("/returns/{id}")
    public ResponseEntity<ReturnResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(toResponse(returnService.getById(id)));
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN')")
    @PostMapping("/returns/{id}/approve")
    public ResponseEntity<ReturnResponse> approve(
            @PathVariable Long id,
            Authentication authentication
    ) {

        SaleReturn saleReturn = returnService.approve(
                id,
                authentication.getName()
        );

        return ResponseEntity.ok(toResponse(saleReturn));
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN')")
    @PostMapping("/returns/{id}/reject")
    public ResponseEntity<ReturnResponse> reject(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) RejectReturnRequest request,
            Authentication authentication
    ) {

        String reason = request == null ? null : request.getReason();

        SaleReturn saleReturn = returnService.reject(
                id,
                authentication.getName(),
                reason
        );

        return ResponseEntity.ok(toResponse(saleReturn));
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

    private ReturnResponse toResponse(SaleReturn saleReturn) {

        ReturnResponse response = new ReturnResponse();

        response.setId(saleReturn.getId());
        response.setReturnNumber(saleReturn.getReturnNumber());
        response.setCreditNoteNumber(saleReturn.getCreditNoteNumber());
        response.setSaleId(saleReturn.getSale().getId());
        response.setInvoiceNumber(
                saleReturn.getSale().getInvoiceNumber()
        );
        Store store = saleReturn.getStore() != null
                ? saleReturn.getStore()
                : saleReturn.getSale().getStore();
        if (store != null) {
            response.setStoreId(store.getId());
            response.setStoreName(store.getName());
            response.setStoreCode(store.getCode());
        }
        response.setStatus(saleReturn.getStatus());
        response.setReason(saleReturn.getReason());
        response.setRefundMethod(saleReturn.getRefundMethod());
        response.setRestocked(saleReturn.isRestocked());
        response.setRefundAmount(saleReturn.getRefundAmount());
        response.setTaxableAmount(saleReturn.getTaxableAmount());
        response.setTaxAmount(saleReturn.getTaxAmount());
        response.setCgstAmount(saleReturn.getCgstAmount());
        response.setSgstAmount(saleReturn.getSgstAmount());
        response.setCreatedBy(saleReturn.getCreatedBy());
        response.setCreatedAt(saleReturn.getCreatedAt());
        response.setReviewedBy(saleReturn.getReviewedBy());
        response.setReviewedAt(saleReturn.getReviewedAt());
        response.setRejectionReason(saleReturn.getRejectionReason());

        response.setItems(
                saleReturn.getItems()
                        .stream()
                        .map(this::toItemResponse)
                        .toList()
        );

        return response;
    }

    private ReturnItemResponse toItemResponse(SaleReturnItem line) {

        ReturnItemResponse response = new ReturnItemResponse();

        response.setId(line.getId());
        response.setSaleItemId(line.getSaleItem().getId());
        response.setProductId(
                line.getSaleItem().getProduct() != null
                        ? line.getSaleItem().getProduct().getId()
                        : null
        );
        response.setProductName(line.getSaleItem().getProductName());
        response.setBarcode(line.getSaleItem().getBarcode());
        response.setQuantity(line.getQuantity());
        response.setRefundAmount(line.getRefundAmount());
        response.setTaxableAmount(line.getTaxableAmount());
        response.setTaxAmount(line.getTaxAmount());
        response.setCgstAmount(line.getCgstAmount());
        response.setSgstAmount(line.getSgstAmount());

        return response;
    }
}
