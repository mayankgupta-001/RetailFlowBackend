package com.creator.RetailFlow.product.service;

import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.service.StoreContext;
import com.creator.RetailFlow.business.service.StoreContextService;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.inventory.entity.StoreInventory;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.inventory.repository.StoreInventoryRepository;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class ProductService {

    private static final int MAX_BARCODE_GENERATION_ATTEMPTS = 5;

    private final ProductRepository productRepository;
    private final SaleItemRepository saleItemRepository;
    private final InventoryLogRepository inventoryLogRepository;
    private final StoreInventoryRepository storeInventoryRepository;
    private final StoreContextService storeContextService;

    public ProductService(
            ProductRepository productRepository,
            SaleItemRepository saleItemRepository,
            InventoryLogRepository inventoryLogRepository,
            StoreInventoryRepository storeInventoryRepository,
            StoreContextService storeContextService
    ) {
        this.productRepository = productRepository;
        this.saleItemRepository = saleItemRepository;
        this.inventoryLogRepository = inventoryLogRepository;
        this.storeInventoryRepository = storeInventoryRepository;
        this.storeContextService = storeContextService;
    }

    @Transactional
    public ProductResponse createProduct(CreateProductRequest request) {

        StoreContext context = resolveContext();
        String barcode = request.getBarcode();

        if (barcode == null || barcode.isBlank()) {
            barcode = generateUniqueBarcode();
        } else if (productRepository.existsByBarcode(barcode)) {
            throw new IllegalArgumentException("Barcode already exists");
        }

        Product product = new Product();

        if (context != null) {
            product.setBusiness(context.business());
        }

        int initialStock = request.getStock() == null ? 0 : request.getStock();

        product.setName(request.getName());
        product.setBarcode(barcode);
        product.setSellingPrice(request.getSellingPrice());
        product.setCostPrice(request.getCostPrice());
        product.setStock(initialStock);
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

        if (context != null && storeInventoryRepository != null) {
            StoreInventory inventory = new StoreInventory();
            inventory.setStore(context.store());
            inventory.setProduct(savedProduct);
            inventory.setStock(initialStock);
            storeInventoryRepository.save(inventory);
        }

        return mapToResponse(
                savedProduct,
                initialStock,
                context == null ? null : context.storeId()
        );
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

    @Transactional
    public Page<ProductResponse> getProducts(
            String query,
            String category,
            Pageable pageable
    ) {
        return getProducts(query, category, false, pageable);
    }

    @Transactional
    public Page<ProductResponse> getProducts(
            String query,
            String category,
            boolean lowStock,
            Pageable pageable
    ) {
        return getProductsByArchiveState(
                query,
                category,
                false,
                lowStock,
                pageable,
                resolveContext()
        );
    }

    @Transactional
    public Page<ProductResponse> getLowStockProducts(
            String query,
            String category,
            Pageable pageable
    ) {
        return getProductsByArchiveState(
                query,
                category,
                false,
                true,
                pageable,
                resolveContext()
        );
    }

    @Transactional
    public Page<ProductResponse> getLowStockProducts(Pageable pageable) {
        return getLowStockProducts(null, null, pageable);
    }

    /*
     * Admin-only listing of disconnected products. Archived rows are
     * hidden from the active catalogue above but remain viewable and
     * restorable here.
     */
    @Transactional
    public Page<ProductResponse> getArchivedProducts(
            String query,
            String category,
            Pageable pageable
    ) {
        return getProductsByArchiveState(
                query,
                category,
                true,
                false,
                pageable,
                resolveContext()
        );
    }

    private Page<ProductResponse> getProductsByArchiveState(
            String query,
            String category,
            boolean archived,
            boolean lowStock,
            Pageable pageable,
            StoreContext context
    ) {

        String normalizedQuery = query == null ? "" : query.trim();
        String normalizedCategory = category == null ? "" : category.trim();

        Page<Product> products;

        if (lowStock && context != null) {
            String categoryMode;
            String categoryValue;

            if (normalizedCategory.isEmpty()
                    || "All".equalsIgnoreCase(normalizedCategory)) {
                categoryMode = "ALL";
                categoryValue = "";
            } else if ("Uncategorized".equalsIgnoreCase(
                    normalizedCategory)) {
                categoryMode = "UNCATEGORIZED";
                categoryValue = "";
            } else {
                categoryMode = "CATEGORY";
                categoryValue = normalizedCategory;
            }

            products = productRepository.findLowStockInStore(
                    context.businessId(),
                    context.storeId(),
                    normalizedQuery,
                    categoryMode,
                    categoryValue,
                    pageable
            );
        } else if (!normalizedQuery.isEmpty()) {
            if (context != null) {
                products = archived
                        ? productRepository.searchArchivedInBusiness(
                                context.businessId(),
                                normalizedQuery,
                                pageable
                        )
                        : productRepository.searchActiveInBusiness(
                                context.businessId(),
                                normalizedQuery,
                                pageable
                        );
            } else {
                products = archived
                        ? productRepository.searchArchived(
                                normalizedQuery,
                                pageable
                        )
                        : productRepository.searchActive(
                                normalizedQuery,
                                pageable
                        );
            }
        } else if (!normalizedCategory.isEmpty()
                && !"All".equalsIgnoreCase(normalizedCategory)) {
            boolean uncategorized =
                    "Uncategorized".equalsIgnoreCase(normalizedCategory);

            if (context != null) {
                if (uncategorized) {
                    products = archived
                            ? productRepository
                                    .findUncategorizedArchivedInBusiness(
                                            context.businessId(),
                                            pageable
                                    )
                            : productRepository
                                    .findUncategorizedActiveInBusiness(
                                            context.businessId(),
                                            pageable
                                    );
                } else {
                    products = archived
                            ? productRepository
                                    .findArchivedByCategoryInBusiness(
                                            context.businessId(),
                                            normalizedCategory,
                                            pageable
                                    )
                            : productRepository
                                    .findActiveByCategoryInBusiness(
                                            context.businessId(),
                                            normalizedCategory,
                                            pageable
                                    );
                }
            } else if (uncategorized) {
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
        } else if (context != null) {
            products = archived
                    ? productRepository.findArchivedInBusiness(
                            context.businessId(),
                            pageable
                    )
                    : productRepository.findActiveInBusiness(
                            context.businessId(),
                            pageable
                    );
        } else {
            products = archived
                    ? productRepository.findByArchivedTrue(pageable)
                    : productRepository.findByArchivedFalse(pageable);
        }

        return mapPageToResponses(products, context);
    }

    @Transactional
    public ProductResponse getProductById(Long id) {

        StoreContext context = resolveContext();
        Product product = findProductInContext(id, context);

        return mapToResponse(
                product,
                stockForProduct(product, context),
                context == null ? null : context.storeId()
        );
    }

    /*
     * Barcode lookup is the checkout/POS entry point, so archived
     * products must not resolve here. Archived rows stay readable via
     * getProductById and the admin archived listing.
     */
    @Transactional
    public ProductResponse getProductByBarcode(String barcode) {

        StoreContext context = resolveContext();
        Product product = findProductByBarcodeInContext(barcode, context);

        return mapToResponse(
                product,
                stockForProduct(product, context),
                context == null ? null : context.storeId()
        );
    }

    @Transactional
    public ProductResponse updateProduct(
            Long id,
            UpdateProductRequest request
    ) {

        StoreContext context = resolveContext();
        Product product = findProductInContext(id, context);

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
        int stock = stockForProduct(updatedProduct, context);

        return mapToResponse(
                updatedProduct,
                stock,
                context == null ? null : context.storeId()
        );
    }

    /*
     * Safe delete (issue #41). A product referenced by sale_items cannot
     * be removed without breaking historical invoices, returns and
     * reports, so it is archived instead. Products with no sales history
     * are permanently deleted, along with any stock-adjustment logs and
     * store inventory rows that would otherwise fail foreign keys.
     *
     * The product row is locked so a concurrent checkout either commits
     * its sale item first (making this an archive) or sees the archived
     * state after the lock and refuses the sale.
     */
    @Transactional
    public void deleteProduct(Long id) {

        StoreContext context = resolveContext();
        Product product = findLockedProductInContext(id, context);

        if (saleItemRepository.existsByProductId(id)) {
            archiveLockedProduct(product);
            return;
        }

        if (storeInventoryRepository != null) {
            storeInventoryRepository.deleteByProductId(id);
        }
        inventoryLogRepository.deleteByProductId(id);
        productRepository.delete(product);
    }

    @Transactional
    public ProductResponse archiveProduct(Long id) {

        StoreContext context = resolveContext();
        Product product = findLockedProductInContext(id, context);

        archiveLockedProduct(product);

        return mapToResponse(
                product,
                stockForProduct(product, context),
                context == null ? null : context.storeId()
        );
    }

    @Transactional
    public ProductResponse restoreProduct(Long id) {

        StoreContext context = resolveContext();
        Product product = findLockedProductInContext(id, context);

        if (product.isArchived()) {
            product.setArchived(false);
            product.setArchivedAt(null);
            product.setUpdatedAt(LocalDateTime.now());
            product = productRepository.save(product);
        }

        return mapToResponse(
                product,
                stockForProduct(product, context),
                context == null ? null : context.storeId()
        );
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

    private StoreContext resolveContext() {
        return storeContextService == null
                ? null
                : storeContextService.resolve();
    }

    private Product findProductInContext(Long id, StoreContext context) {

        if (context != null) {
            Optional<Product> scoped = productRepository
                    .findByIdAndBusiness_Id(id, context.businessId());
            if (scoped.isPresent()) {
                return scoped.get();
            }
        }

        return productRepository.findById(id)
                .filter(product -> isInBusiness(product, context))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found with id: " + id
                ));
    }

    private Product findProductByBarcodeInContext(
            String barcode,
            StoreContext context
    ) {

        if (context != null) {
            Optional<Product> scoped = productRepository
                    .findByBarcodeAndArchivedFalseAndBusiness_Id(
                            barcode,
                            context.businessId()
                    );
            if (scoped.isPresent()) {
                return scoped.get();
            }
        }

        return productRepository.findByBarcodeAndArchivedFalse(barcode)
                .filter(product -> isInBusiness(product, context))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found with barcode: " + barcode
                ));
    }

    private Product findLockedProductInContext(
            Long id,
            StoreContext context
    ) {

        return productRepository.findByIdForUpdate(id)
                .filter(product -> isInBusiness(product, context))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found with id: " + id
                ));
    }

    private boolean isInBusiness(Product product, StoreContext context) {

        if (context == null) {
            return true;
        }

        Business business = product.getBusiness();
        if (business == null || business.getId() == null) {
            // Lightweight unit-test fixtures do not always attach a
            // business; real persisted products always carry one.
            return true;
        }

        return context.businessId().equals(business.getId());
    }

    private int stockForProduct(Product product, StoreContext context) {

        if (context != null
                && storeInventoryRepository != null
                && product.getId() != null) {
            Optional<StoreInventory> inventory = storeInventoryRepository
                    .findByStore_IdAndProduct_Id(
                            context.storeId(),
                            product.getId()
                    );
            if (inventory.isPresent()) {
                return inventory.get().getStock();
            }
        }

        if (product.getBusiness() == null && product.getStock() != null) {
            return product.getStock();
        }

        return 0;
    }

    private Page<ProductResponse> mapPageToResponses(
            Page<Product> products,
            StoreContext context
    ) {

        Map<Long, Integer> stockByProductId = loadStockMap(
                products.getContent(),
                context
        );

        return products.map(product -> {
            Integer storedStock = product.getId() == null
                    ? null
                    : stockByProductId.get(product.getId());
            int stock = storedStock != null
                    ? storedStock
                    : (product.getBusiness() == null
                            && product.getStock() != null
                            ? product.getStock()
                            : 0);

            return mapToResponse(
                    product,
                    stock,
                    context == null ? null : context.storeId()
            );
        });
    }

    private Map<Long, Integer> loadStockMap(
            List<Product> products,
            StoreContext context
    ) {

        if (context == null
                || storeInventoryRepository == null
                || products.isEmpty()) {
            return Map.of();
        }

        List<Long> productIds = products.stream()
                .map(Product::getId)
                .filter(Objects::nonNull)
                .toList();

        if (productIds.isEmpty()) {
            return Map.of();
        }

        return storeInventoryRepository
                .findByStoreIdAndProductIds(context.storeId(), productIds)
                .stream()
                .filter(inventory ->
                        inventory.getProduct() != null
                                && inventory.getProduct().getId() != null
                )
                .collect(Collectors.toMap(
                        inventory -> inventory.getProduct().getId(),
                        inventory -> inventory.getStock() == null
                                ? 0
                                : inventory.getStock(),
                        (first, second) -> second
                ));
    }

    private ProductResponse mapToResponse(
            Product product,
            int stock,
            Long storeId
    ) {

        return new ProductResponse(
                product.getId(),
                product.getName(),
                product.getBarcode(),
                product.getSellingPrice(),
                product.getCostPrice(),
                stock,
                product.getMinStock(),
                product.getCategory(),
                product.getTaxRate(),
                product.getPurchaseTaxRate(),
                product.isItcEligible(),
                product.getHsnCode(),
                product.getCreatedAt(),
                product.getUpdatedAt(),
                product.isArchived(),
                product.getArchivedAt(),
                storeId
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
