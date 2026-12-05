package com.creator.RetailFlow.sale.controller;

import com.creator.RetailFlow.sale.dto.CreateReturnRequest;
import com.creator.RetailFlow.sale.dto.RejectReturnRequest;
import com.creator.RetailFlow.sale.dto.ReturnItemResponse;
import com.creator.RetailFlow.sale.dto.ReturnResponse;
import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.entity.SaleReturnItem;
import com.creator.RetailFlow.sale.entity.SaleReturnStatus;
import com.creator.RetailFlow.sale.service.ReturnService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class ReturnController {

    private final ReturnService returnService;

    public ReturnController(ReturnService returnService) {
        this.returnService = returnService;
    }

    /*
     * Open to any signed-in user. A cashier's request waits in PENDING
     * for an admin; an admin's request is approved immediately because
     * the admin is the approver.
     */
    @PostMapping("/sales/{saleId}/returns")
    public ResponseEntity<ReturnResponse> create(
            @PathVariable Long saleId,
            @Valid @RequestBody CreateReturnRequest request,
            Authentication authentication
    ) {

        SaleReturn saleReturn = returnService.createReturn(
                saleId,
                request,
                authentication.getName(),
                isAdmin(authentication)
        );

        return ResponseEntity.ok(toResponse(saleReturn));
    }

    @GetMapping("/sales/{saleId}/returns")
    public List<ReturnResponse> getForSale(@PathVariable Long saleId) {

        return returnService.getReturnsForSale(saleId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // Admin approval queue. Without a status, every return is listed
    // newest first; the UI passes status=PENDING for the queue.
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/returns")
    public List<ReturnResponse> getReturns(
            @RequestParam(value = "status", required = false)
            SaleReturnStatus status
    ) {

        return returnService.getReturns(status)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/returns/{id}")
    public ResponseEntity<ReturnResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(toResponse(returnService.getById(id)));
    }

    @PreAuthorize("hasRole('ADMIN')")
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

    @PreAuthorize("hasRole('ADMIN')")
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

    private boolean isAdmin(Authentication authentication) {

        return authentication != null
                && authentication.getAuthorities()
                .stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(
                        authority.getAuthority()
                ));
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
