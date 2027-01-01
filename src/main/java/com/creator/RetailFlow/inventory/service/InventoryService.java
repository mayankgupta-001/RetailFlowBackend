package com.creator.RetailFlow.inventory.service;

import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.service.StoreContext;
import com.creator.RetailFlow.business.service.StoreContextService;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.inventory.dto.InventoryLogResponse;
import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryLog;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.entity.StoreInventory;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.inventory.repository.StoreInventoryRepository;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class InventoryService {

    private final ProductRepository productRepository;
    private final InventoryLogRepository inventoryLogRepository;
    private final StoreInventoryRepository storeInventoryRepository;
    private final StoreContextService storeContextService;

    @Autowired
    public InventoryService(
            ProductRepository productRepository,
            InventoryLogRepository inventoryLogRepository,
            StoreInventoryRepository storeInventoryRepository,
            StoreContextService storeContextService
    ) {
        this.productRepository = productRepository;
        this.inventoryLogRepository = inventoryLogRepository;
        this.storeInventoryRepository = storeInventoryRepository;
        this.storeContextService = storeContextService;
    }

    /*
     * Kept for lightweight unit tests and older wiring. Production injection
     * always uses the four-argument constructor above.
     */
    public InventoryService(
            ProductRepository productRepository,
            InventoryLogRepository inventoryLogRepository
    ) {
        this(productRepository, inventoryLogRepository, null, null);
    }

    @Transactional
    public void adjustStock(StockAdjustmentRequest request) {

        StoreContext context = resolveContext();

        // Lock the product first, in the same global order used by checkout
        // and catalogue deletion, then lock/create that store's stock row.
        Product product = productRepository.findByIdForUpdate(request.getProductId())
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: "
                                        + request.getProductId()
                        )
                );

        requireProductInContext(product, context);

        StoreInventory storeInventory = lockStoreInventory(
                product,
                request.getProductId(),
                context
        );

        int previousStock = storeInventory != null
                ? stockOf(storeInventory)
                : stockOf(product);
        int newStock;

        if (request.getType() == InventoryTransactionType.STOCK_IN) {

            // Add stock while preventing integer overflow
            try {
                newStock = Math.addExact(previousStock, request.getQuantity());
            } catch (ArithmeticException exception) {
                throw new IllegalArgumentException(
                        "Stock adjustment would cause integer overflow",
                        exception
                );
            }

        } else if (request.getType() == InventoryTransactionType.STOCK_OUT) {

            // Remove stock
            newStock = previousStock - request.getQuantity();

            // Prevent negative stock
            if (newStock < 0) {
                throw new IllegalArgumentException(
                        "Insufficient stock. Available stock: "
                                + previousStock
                );
            }

        } else if (request.getType()
                == InventoryTransactionType.ADJUSTMENT) {

            // Set stock to the actual physical quantity
            newStock = request.getQuantity();

        } else {

            throw new IllegalArgumentException(
                    "Invalid inventory transaction type"
            );
        }

        if (storeInventory != null) {
            storeInventory.setStock(newStock);
            storeInventoryRepository.save(storeInventory);
            product.setStock(newStock);
        } else {
            product.setStock(newStock);
            productRepository.save(product);
        }

        InventoryLog inventoryLog = new InventoryLog();

        inventoryLog.setProduct(product);
        if (context != null) {
            inventoryLog.setStore(context.store());
        }
        inventoryLog.setType(request.getType());
        inventoryLog.setQuantity(request.getQuantity());
        inventoryLog.setPreviousStock(previousStock);
        inventoryLog.setNewStock(newStock);
        inventoryLog.setReason(request.getReason());
        inventoryLog.setCreatedAt(LocalDateTime.now());

        inventoryLogRepository.save(inventoryLog);
    }

    /*
     * Damaged returns are refunded but deliberately not put back on the
     * shelf. The stock level does not change, so this must not go through
     * adjustStock: ADJUSTMENT treats the quantity as the new stock level.
     * previousStock == newStock keeps the log explainable without moving
     * inventory.
     */
    @Transactional
    public void logDamagedReturn(
            Long productId,
            int quantity,
            String reason
    ) {

        StoreContext context = resolveContext();

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found with id: " + productId
                ));

        requireProductInContext(product, context);

        int stock = currentStock(product, productId, context);

        InventoryLog inventoryLog = new InventoryLog();

        inventoryLog.setProduct(product);
        if (context != null) {
            inventoryLog.setStore(context.store());
        }
        inventoryLog.setType(InventoryTransactionType.DAMAGE);
        inventoryLog.setQuantity(quantity);
        inventoryLog.setPreviousStock(stock);
        inventoryLog.setNewStock(stock);
        inventoryLog.setReason(reason);
        inventoryLog.setCreatedAt(LocalDateTime.now());

        inventoryLogRepository.save(inventoryLog);
    }

    @Transactional
    public Page<InventoryLogResponse> getProductInventoryHistory(
            Long productId,
            Pageable pageable
    ) {

        StoreContext context = resolveContext();

        Product product = context == null
                ? productRepository.findById(productId).orElse(null)
                : productRepository
                        .findByIdAndBusiness_Id(
                                productId,
                                context.businessId()
                        )
                        .orElse(null);

        if (product == null) {
            throw new ResourceNotFoundException(
                    "Product not found with id: " + productId
            );
        }

        Page<InventoryLog> logs = context == null
                ? inventoryLogRepository.findByProductId(productId, pageable)
                : inventoryLogRepository.findByStore_IdAndProduct_Id(
                        context.storeId(),
                        productId,
                        pageable
                );

        return logs.map(log -> new InventoryLogResponse(
                log.getId(),
                log.getProduct().getId(),
                log.getType(),
                log.getQuantity(),
                log.getPreviousStock(),
                log.getNewStock(),
                log.getReason(),
                log.getCreatedAt(),
                log.getStore() != null
                        ? log.getStore().getId()
                        : (context == null ? null : context.storeId())
        ));
    }

    private StoreContext resolveContext() {
        return storeContextService == null
                ? null
                : storeContextService.resolve();
    }

    private void requireProductInContext(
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

    private StoreInventory lockStoreInventory(
            Product product,
            Long productId,
            StoreContext context
    ) {

        if (context == null || storeInventoryRepository == null) {
            return null;
        }

        if (productId != null) {
            Optional<StoreInventory> existing = storeInventoryRepository
                    .findByStoreAndProductForUpdate(
                            context.storeId(),
                            productId
                    );

            if (existing.isPresent()) {
                return existing.get();
            }
        }

        return newStoreInventory(product, context);
    }

    private StoreInventory newStoreInventory(
            Product product,
            StoreContext context
    ) {

        StoreInventory inventory = new StoreInventory();
        inventory.setStore(context.store());
        inventory.setProduct(product);
        inventory.setStock(0);
        return inventory;
    }

    private int currentStock(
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
                return stockOf(inventory.get());
            }
        }

        return stockOf(product);
    }

    private int stockOf(StoreInventory inventory) {
        return inventory.getStock() == null ? 0 : inventory.getStock();
    }

    private int stockOf(Product product) {
        return product.getStock() == null ? 0 : product.getStock();
    }
}
