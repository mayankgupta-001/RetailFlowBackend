package com.creator.RetailFlow.inventory.service;

import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.inventory.dto.InventoryLogResponse;
import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryLog;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import jakarta.transaction.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class InventoryService {

    private final ProductRepository productRepository;
    private final InventoryLogRepository inventoryLogRepository;

    public InventoryService(
            ProductRepository productRepository,
            InventoryLogRepository inventoryLogRepository
    ) {
        this.productRepository = productRepository;
        this.inventoryLogRepository = inventoryLogRepository;
    }

    @Transactional
    public void adjustStock(StockAdjustmentRequest request) {

        // 1. Find the product
//        Product product = productRepository.findById(request.getProductId())
        Product product = productRepository.findByIdForUpdate(request.getProductId())
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: "
                                        + request.getProductId()
                        )
                );

        // 2. Get current stock
        int previousStock = product.getStock();
        int newStock;

        // 3. Calculate new stock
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

        // 4. Update product stock
        product.setStock(newStock);

        // 5. Create inventory log
        InventoryLog inventoryLog = new InventoryLog();

        inventoryLog.setProduct(product);
        inventoryLog.setType(request.getType());
        inventoryLog.setQuantity(request.getQuantity());
        inventoryLog.setPreviousStock(previousStock);
        inventoryLog.setNewStock(newStock);
        inventoryLog.setReason(request.getReason());
        inventoryLog.setCreatedAt(LocalDateTime.now());

        // 6. Save product and inventory log
        productRepository.save(product);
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

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found with id: " + productId
                ));

        int stock = product.getStock();

        InventoryLog inventoryLog = new InventoryLog();

        inventoryLog.setProduct(product);
        inventoryLog.setType(InventoryTransactionType.DAMAGE);
        inventoryLog.setQuantity(quantity);
        inventoryLog.setPreviousStock(stock);
        inventoryLog.setNewStock(stock);
        inventoryLog.setReason(reason);
        inventoryLog.setCreatedAt(LocalDateTime.now());

        inventoryLogRepository.save(inventoryLog);
    }

    public Page<InventoryLogResponse> getProductInventoryHistory(
            Long productId,
            Pageable pageable
    ) {

        // Check whether the product exists
        if (!productRepository.existsById(productId)) {
            throw new ResourceNotFoundException(
                    "Product not found with id: " + productId
            );
        }

        // Get inventory logs and convert them to DTO responses
        return inventoryLogRepository
                .findByProductId(productId, pageable)
                .map(log -> new InventoryLogResponse(
                        log.getId(),
                        log.getProduct().getId(),
                        log.getType(),
                        log.getQuantity(),
                        log.getPreviousStock(),
                        log.getNewStock(),
                        log.getReason(),
                        log.getCreatedAt()
                ));
    }
}
