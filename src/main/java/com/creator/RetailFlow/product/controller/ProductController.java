package com.creator.RetailFlow.product.controller;


import com.creator.RetailFlow.common.dto.PageResponse;
import com.creator.RetailFlow.product.dto.CreateProductRequest;
import com.creator.RetailFlow.product.dto.ProductResponse;
import com.creator.RetailFlow.product.dto.UpdateProductRequest;
import com.creator.RetailFlow.product.service.ProductService;

import jakarta.validation.Valid;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/products")
public class ProductController {
    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'STOCKER')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductResponse createProduct(
            @Valid @RequestBody CreateProductRequest request
    ) {
        return productService.createProduct(request);
    }

    /*
     * Paginated active catalogue. `query` matches name, barcode or
     * category; `category` narrows to one category (the "Uncategorized"
     * pseudo-category maps to products without a category). Archived
     * products are excluded.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER', 'STOCKER')")
    @GetMapping
    public PageResponse<ProductResponse> getProducts(
            @RequestParam(value = "query", defaultValue = "") String query,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "lowStock", defaultValue = "false")
            boolean lowStock,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return PageResponse.from(
                productService.getProducts(
                        query,
                        category,
                        lowStock,
                        buildPageable(page, size)
                )
        );
    }

    /*
     * Products whose stock in the selected store is at or below their
     * configured minimum. Missing store inventory rows count as zero.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER', 'STOCKER')")
    @GetMapping("/low-stock")
    public PageResponse<ProductResponse> getLowStockProducts(
            @RequestParam(value = "query", defaultValue = "") String query,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return PageResponse.from(
                productService.getLowStockProducts(
                        query,
                        category,
                        buildPageable(page, size)
                )
        );
    }

    /*
     * Owner/admin/stocker archived listing, same filtering/pagination as the
     * active catalogue. This is how archived products stay visible
     * after deletion and can be selected for restore.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'STOCKER')")
    @GetMapping("/archived")
    public PageResponse<ProductResponse> getArchivedProducts(
            @RequestParam(value = "query", defaultValue = "") String query,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return PageResponse.from(
                productService.getArchivedProducts(
                        query,
                        category,
                        buildPageable(page, size)
                )
        );
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER', 'STOCKER')")
    @GetMapping("/{id}")
    public ProductResponse getProductById(
            @PathVariable Long id
    ) {
        return productService.getProductById(id);
    }

    /*
     * Barcode images are store-scoped product reads. Clients must request
     * them with a bearer token (for example fetch + blob URL) rather than a
     * plain unauthenticated <img> src.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER', 'STOCKER')")
    @GetMapping("/{id}/barcode-image")
    public ResponseEntity<byte[]> getBarcodeImage(
            @PathVariable Long id
    ) {
        byte[] image = productService.getBarcodeImage(id);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .body(image);
    }

    // Active products only: archived barcodes must not resolve at the
    // checkout/POS lookup endpoint.
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER', 'STOCKER')")
    @GetMapping("/barcode/{barcode}")
    public ProductResponse getProductByBarcode(
            @PathVariable String barcode
    ) {
        return productService.getProductByBarcode(barcode);
    }

    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'STOCKER')")
    @PutMapping("/{id}")
    public ProductResponse updateProduct(
            @PathVariable Long id,
            @Valid @RequestBody UpdateProductRequest request
    ) {
        return productService.updateProduct(id, request);
    }

    /*
     * Archives a product regardless of sales history. Idempotent: archiving
     * an already archived product returns its current representation.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'STOCKER')")
    @PostMapping("/{id}/archive")
    public ProductResponse archiveProduct(
            @PathVariable Long id
    ) {
        return productService.archiveProduct(id);
    }

    /*
     * Restores an archived product to the active catalogue. Idempotent:
     * restoring an active product returns it unchanged.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'STOCKER')")
    @PostMapping("/{id}/restore")
    public ProductResponse restoreProduct(
            @PathVariable Long id
    ) {
        return productService.restoreProduct(id);
    }

    /*
     * Deletes a product with no sales history; archives a product that
     * has sales history so invoices/returns keep their product reference.
     */
    @PreAuthorize("@storeAuthorization.hasAnyRole('BUSINESS_OWNER', 'STORE_ADMIN', 'STOCKER')")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProduct(
            @PathVariable Long id
    ) {
        productService.deleteProduct(id);
    }

    private Pageable buildPageable(int page, int size) {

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

        return PageRequest.of(
                page,
                size,
                Sort.by("name").ascending()
                        .and(Sort.by("id").ascending())
        );
    }
}
