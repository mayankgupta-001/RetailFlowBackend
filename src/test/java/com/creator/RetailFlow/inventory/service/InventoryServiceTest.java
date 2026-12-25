package com.creator.RetailFlow.inventory.service;

import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private InventoryLogRepository inventoryLogRepository;

    @InjectMocks
    private InventoryService inventoryService;

    @Test
    void adjustStockRejectsIntegerOverflowDuringStockIn() {

        Product product = new Product();
        product.setStock(Integer.MAX_VALUE - 5);

        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.STOCK_IN);
        request.setQuantity(10);

        assertThatThrownBy(() -> inventoryService.adjustStock(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("overflow");

        assertThat(product.getStock()).isEqualTo(Integer.MAX_VALUE - 5);

        verify(productRepository, never()).save(any(Product.class));
        verify(inventoryLogRepository, never()).save(any());
    }
     @Test
    void adjustStockSuccessfullyAddsStock() {

        Product product = new Product();
        product.setStock(20);

        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.STOCK_IN);
        request.setQuantity(5);

        inventoryService.adjustStock(request);

        assertThat(product.getStock()).isEqualTo(25);
        verify(productRepository).save(product);
        verify(inventoryLogRepository).save(any());
    }

    @Test
    void adjustStockSuccessfullyRemovesStock() {

        Product product = new Product();
        product.setStock(20);

        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.STOCK_OUT);
        request.setQuantity(5);

        inventoryService.adjustStock(request);

        assertThat(product.getStock()).isEqualTo(15);
        verify(productRepository).save(product);
        verify(inventoryLogRepository).save(any());
    }

    @Test
    void adjustStockSuccessfullySetsStockForAdjustment() {

        Product product = new Product();
        product.setStock(20);

        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.ADJUSTMENT);
        request.setQuantity(12);

        inventoryService.adjustStock(request);

        assertThat(product.getStock()).isEqualTo(12);
        verify(productRepository).save(product);
        verify(inventoryLogRepository).save(any());
    }
}
