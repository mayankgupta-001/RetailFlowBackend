package com.creator.RetailFlow.inventory.controller;

import com.creator.RetailFlow.common.dto.PageResponse;
import com.creator.RetailFlow.inventory.dto.InventoryLogResponse;
import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.service.InventoryService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'STOCKER')")
    @PostMapping("/adjust")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void adjustStock(
            @Valid @RequestBody StockAdjustmentRequest request
    ) {
        inventoryService.adjustStock(request);
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'STOCKER')")
    @GetMapping("/logs/product/{productId}")
    public PageResponse<InventoryLogResponse> getProductInventoryHistory(
            @PathVariable Long productId,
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
                        .and(Sort.by(Sort.Direction.DESC, "id"))
        );

        return PageResponse.from(
                inventoryService.getProductInventoryHistory(
                        productId,
                        pageable
                )
        );
    }
}