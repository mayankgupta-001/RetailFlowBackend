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

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductResponse createProduct(
            @Valid @RequestBody CreateProductRequest request
    ) {
        return productService.createProduct(request);
    }

    /*
     * Paginated catalogue. `query` matches name, barcode or category;
     * `category` narrows to one category (the "Uncategorized" pseudo-
     * category maps to products without a category).
     */
    @GetMapping
    public PageResponse<ProductResponse> getProducts(
            @RequestParam(value = "query", defaultValue = "") String query,
            @RequestParam(value = "category", required = false) String category,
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
                Sort.by("name").ascending()
                        .and(Sort.by("id").ascending())
        );

        return PageResponse.from(
                productService.getProducts(query, category, pageable)
        );
    }

    @GetMapping("/{id}")
    public ProductResponse getProductById(
            @PathVariable Long id
    ) {
        return productService.getProductById(id);
    }

    // Deliberately NOT restricted by @PreAuthorize: the browser loads this
    // through a plain <img> tag, which cannot send an Authorization header.
    // SecurityConfig also permits this path. A barcode image only encodes
    // the product's barcode number, which is printed on the product anyway.
    @GetMapping("/{id}/barcode-image")
    public ResponseEntity<byte[]> getBarcodeImage(
            @PathVariable Long id
    ) {
        byte[] image = productService.getBarcodeImage(id);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .body(image);
    }

    @GetMapping("/barcode/{barcode}")
    public ProductResponse getProductByBarcode(
            @PathVariable String barcode
    ) {
        return productService.getProductByBarcode(barcode);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{id}")
    public ProductResponse updateProduct(
            @PathVariable Long id,
            @Valid @RequestBody UpdateProductRequest request
    ) {
        return productService.updateProduct(id, request);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProduct(
            @PathVariable Long id
    ) {
        productService.deleteProduct(id);
    }
}