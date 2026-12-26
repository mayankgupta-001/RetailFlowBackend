package com.creator.RetailFlow.product.service;

import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.product.dto.CreateProductRequest;
import com.creator.RetailFlow.product.dto.ProductResponse;
import com.creator.RetailFlow.product.dto.UpdateProductRequest;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.product.util.BarcodeGenerator;
import com.creator.RetailFlow.product.util.BarcodeImageGenerator;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;

import jakarta.transaction.Transactional;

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
    private final SaleItemRepository saleItemRepository;
    private final InventoryLogRepository inventoryLogRepository;

    public ProductService(
            ProductRepository productRepository,
            SaleItemRepository saleItemRepository,
            InventoryLogRepository inventoryLogRepository
    ) {
        this.productRepository = productRepository;
        this.saleItemRepository = saleItemRepository;
        this.inventoryLogRepository = inventoryLogRepository;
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
        product.setArchived(false);
        product.setArchivedAt(null);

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
        return getProductsByArchiveState(
                query,
                category,
                false,
                pageable
        );
    }

    /*
     * Admin-only listing of disconnected products. Archived rows are
     * hidden from the active catalogue above but remain viewable and
     * restorable here.
     */
    public Page<ProductResponse> getArchivedProducts(
            String query,
            String category,
            Pageable pageable
    ) {
        return getProductsByArchiveState(
                query,
                category,
                true,
                pageable
        );
    }

    private Page<ProductResponse> getProductsByArchiveState(
            String query,
            String category,
            boolean archived,
            Pageable pageable
    ) {

        String normalizedQuery = query == null ? "" : query.trim();
        String normalizedCategory = category == null ? "" : category.trim();

        Page<Product> products;

        if (!normalizedQuery.isEmpty()) {
            products = archived
                    ? productRepository.searchArchived(
                            normalizedQuery,
                            pageable
                    )
                    : productRepository.searchActive(
                            normalizedQuery,
                            pageable
                    );
        } else if (!normalizedCategory.isEmpty()
                && !"All".equalsIgnoreCase(normalizedCategory)) {
            boolean uncategorized =
                    "Uncategorized".equalsIgnoreCase(normalizedCategory);

            if (uncategorized) {
                products = archived
                        ? productRepository.findUncategorizedArchived(pageable)
                        : productRepository.findUncategorizedActive(pageable);
            } else {
                products = archived
                        ? productRepository
                                .findByArchivedTrueAndCategoryIgnoreCase(
                                        normalizedCategory,
                                        pageable
                                )
                        : productRepository
                                .findByArchivedFalseAndCategoryIgnoreCase(
                                        normalizedCategory,
                                        pageable
                                );
            }
        } else {
            products = archived
                    ? productRepository.findByArchivedTrue(pageable)
                    : productRepository.findByArchivedFalse(pageable);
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

    /*
     * Barcode lookup is the checkout/POS entry point, so archived
     * products must not resolve here. Archived rows stay readable via
     * getProductById and the admin archived listing.
     */
    public ProductResponse getProductByBarcode(String barcode) {

        Product product = productRepository
                .findByBarcodeAndArchivedFalse(barcode)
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

    /*
     * Safe delete (issue #41). A product referenced by sale_items cannot
     * be removed without breaking historical invoices, returns and
     * reports, so it is archived instead. Products with no sales history
     * are permanently deleted, along with any stock-adjustment logs that
     * would otherwise fail the inventory_logs foreign key.
     *
     * The product row is locked so a concurrent checkout either commits
     * its sale item first (making this an archive) or sees the archived
     * state after the lock and refuses the sale.
     */
    @Transactional
    public void deleteProduct(Long id) {

        Product product = productRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );

        if (saleItemRepository.existsByProductId(id)) {
            archiveLockedProduct(product);
            return;
        }

        inventoryLogRepository.deleteByProductId(id);
        productRepository.delete(product);
    }

    @Transactional
    public ProductResponse archiveProduct(Long id) {

        Product product = productRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );

        archiveLockedProduct(product);

        return mapToResponse(product);
    }

    @Transactional
    public ProductResponse restoreProduct(Long id) {

        Product product = productRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );

        if (product.isArchived()) {
            product.setArchived(false);
            product.setArchivedAt(null);
            product.setUpdatedAt(LocalDateTime.now());
            product = productRepository.save(product);
        }

        return mapToResponse(product);
    }

    private void archiveLockedProduct(Product product) {

        if (product.isArchived()) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();

        product.setArchived(true);
        product.setArchivedAt(now);
        product.setUpdatedAt(now);

        productRepository.save(product);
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
                product.getUpdatedAt(),
                product.isArchived(),
                product.getArchivedAt()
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
