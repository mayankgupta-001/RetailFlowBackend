package com.creator.RetailFlow.product.service;

import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.product.dto.CreateProductRequest;
import com.creator.RetailFlow.product.dto.ProductResponse;
import com.creator.RetailFlow.product.dto.UpdateProductRequest;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.product.util.BarcodeGenerator;
import com.creator.RetailFlow.product.util.BarcodeImageGenerator;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
public class ProductService {

    private static final int MAX_BARCODE_GENERATION_ATTEMPTS = 5;

    private final ProductRepository productRepository;

    public ProductService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    public ProductResponse createProduct(CreateProductRequest request) {

        String barcode = request.getBarcode();

        if (barcode == null || barcode.isBlank()) {
            barcode = generateUniqueBarcode();
        } else if (productRepository.existsByBarcode(barcode)) {
            throw new IllegalArgumentException("Barcode already exists");
        }

        Product product = new Product();

        product.setName(request.getName());
        product.setBarcode(barcode);
        product.setSellingPrice(request.getSellingPrice());
        product.setCostPrice(request.getCostPrice());
        product.setStock(request.getStock());
        product.setMinStock(request.getMinStock());
        product.setCategory(request.getCategory());
        product.setTaxRate(
                request.getTaxRate() == null
                        ? BigDecimal.ZERO
                        : request.getTaxRate()
        );
        product.setPurchaseTaxRate(
                request.getPurchaseTaxRate() == null
                        ? BigDecimal.ZERO
                        : request.getPurchaseTaxRate()
        );
        product.setItcEligible(Boolean.TRUE.equals(request.getItcEligible()));
        product.setHsnCode(normalizeHsnCode(request.getHsnCode()));

        product.setCreatedAt(LocalDateTime.now());
        product.setUpdatedAt(LocalDateTime.now());

        Product savedProduct = productRepository.save(product);

        return mapToResponse(savedProduct);
    }

    private String generateUniqueBarcode() {
        for (int attempt = 0; attempt < MAX_BARCODE_GENERATION_ATTEMPTS; attempt++) {
            String candidate = BarcodeGenerator.generate();
            if (!productRepository.existsByBarcode(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException(
                "Failed to generate a unique barcode after "
                        + MAX_BARCODE_GENERATION_ATTEMPTS + " attempts"
        );
    }

    public byte[] getBarcodeImage(Long id) {
        Product product = productRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );
        try {
            return BarcodeImageGenerator.generatePng(product.getBarcode());
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to generate barcode image for product id: " + id, e
            );
        }
    }

    public Page<ProductResponse> getProducts(
            String query,
            String category,
            Pageable pageable
    ) {

        String normalizedQuery = query == null ? "" : query.trim();
        String normalizedCategory = category == null ? "" : category.trim();

        Page<Product> products;

        if (!normalizedQuery.isEmpty()) {
            products = productRepository
                    .findByNameContainingIgnoreCaseOrBarcodeContainingIgnoreCaseOrCategoryContainingIgnoreCase(
                            normalizedQuery,
                            normalizedQuery,
                            normalizedQuery,
                            pageable
                    );
        } else if (!normalizedCategory.isEmpty()
                && !"All".equalsIgnoreCase(normalizedCategory)) {
            products = "Uncategorized".equalsIgnoreCase(normalizedCategory)
                    ? productRepository.findUncategorized(pageable)
                    : productRepository.findByCategoryIgnoreCase(
                            normalizedCategory,
                            pageable
                    );
        } else {
            products = productRepository.findAll(pageable);
        }

        return products.map(this::mapToResponse);
    }

    public ProductResponse getProductById(Long id) {

        Product product = productRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );

        return mapToResponse(product);
    }

    public ProductResponse getProductByBarcode(String barcode) {

        Product product = productRepository.findByBarcode(barcode)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with barcode: " + barcode
                        )
                );

        return mapToResponse(product);
    }

    public ProductResponse updateProduct(
            Long id,
            UpdateProductRequest request
    ) {

        Product product = productRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );

        product.setName(request.getName());
        product.setSellingPrice(request.getSellingPrice());
        product.setCostPrice(request.getCostPrice());
        product.setMinStock(request.getMinStock());
        product.setCategory(request.getCategory());

        // Null means "not provided" (older clients), so keep the stored
        // rate instead of silently zeroing a product's GST.
        if (request.getTaxRate() != null) {
            product.setTaxRate(request.getTaxRate());
        }

        if (request.getPurchaseTaxRate() != null) {
            product.setPurchaseTaxRate(request.getPurchaseTaxRate());
        }

        if (request.getItcEligible() != null) {
            product.setItcEligible(request.getItcEligible());
        }

        // Blank clears the code; null leaves it untouched.
        if (request.getHsnCode() != null) {
            product.setHsnCode(normalizeHsnCode(request.getHsnCode()));
        }

        product.setUpdatedAt(LocalDateTime.now());

        Product updatedProduct = productRepository.save(product);

        return mapToResponse(updatedProduct);
    }

    public void deleteProduct(Long id) {

        Product product = productRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );

        productRepository.delete(product);
    }

    private ProductResponse mapToResponse(Product product) {

        return new ProductResponse(
                product.getId(),
                product.getName(),
                product.getBarcode(),
                product.getSellingPrice(),
                product.getCostPrice(),
                product.getStock(),
                product.getMinStock(),
                product.getCategory(),
                product.getTaxRate(),
                product.getPurchaseTaxRate(),
                product.isItcEligible(),
                product.getHsnCode(),
                product.getCreatedAt(),
                product.getUpdatedAt()
        );
    }

    private String normalizeHsnCode(String hsnCode) {
        if (hsnCode == null) {
            return null;
        }
        String trimmed = hsnCode.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}