package com.creator.RetailFlow.inventory.service;

import com.creator.RetailFlow.business.entity.Business;
import com.creator.RetailFlow.business.entity.Store;
import com.creator.RetailFlow.business.service.StoreContext;
import com.creator.RetailFlow.business.service.StoreContextService;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryLog;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.entity.StoreInventory;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.inventory.repository.StoreInventoryRepository;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private InventoryLogRepository inventoryLogRepository;

    @Mock
    private StoreInventoryRepository storeInventoryRepository;

    @Mock
    private StoreContextService storeContextService;

    @InjectMocks
    private InventoryService inventoryService;

    @Test
    void adjustStockRejectsIntegerOverflowDuringStockIn() {

        StoreContext context = context(1L, 10L);
        StoreInventory inventory = inventory(20L, 10L, Integer.MAX_VALUE - 5);
        Product product = product(1L, context.business());
        product.setStock(99);

        when(storeContextService.resolve()).thenReturn(context);
        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));
        when(storeInventoryRepository.findByStoreAndProductForUpdate(10L, 1L))
                .thenReturn(Optional.of(inventory));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.STOCK_IN);
        request.setQuantity(10);

        assertThatThrownBy(() -> inventoryService.adjustStock(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("overflow");

        assertThat(inventory.getStock()).isEqualTo(Integer.MAX_VALUE - 5);

        verify(storeInventoryRepository, never()).save(any());
        verify(productRepository, never()).save(any(Product.class));
        verify(inventoryLogRepository, never()).save(any());
    }

    @Test
    void adjustStockSuccessfullyAddsStockToSelectedStore() {

        StoreContext context = context(1L, 10L);
        StoreInventory inventory = inventory(20L, 10L, 20);
        Product product = product(1L, context.business());

        when(storeContextService.resolve()).thenReturn(context);
        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));
        when(storeInventoryRepository.findByStoreAndProductForUpdate(10L, 1L))
                .thenReturn(Optional.of(inventory));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.STOCK_IN);
        request.setQuantity(5);
        request.setReason("Restock");

        inventoryService.adjustStock(request);

        assertThat(inventory.getStock()).isEqualTo(25);
        verify(storeInventoryRepository).save(inventory);
        verify(productRepository, never()).save(any(Product.class));

        ArgumentCaptor<InventoryLog> logCaptor =
                ArgumentCaptor.forClass(InventoryLog.class);
        verify(inventoryLogRepository).save(logCaptor.capture());
        InventoryLog log = logCaptor.getValue();
        assertThat(log.getStore()).isSameAs(context.store());
        assertThat(log.getPreviousStock()).isEqualTo(20);
        assertThat(log.getNewStock()).isEqualTo(25);
        assertThat(log.getType()).isEqualTo(InventoryTransactionType.STOCK_IN);
    }

    @Test
    void adjustStockSuccessfullyRemovesStock() {

        StoreContext context = context(1L, 10L);
        StoreInventory inventory = inventory(20L, 10L, 20);
        Product product = product(1L, context.business());

        when(storeContextService.resolve()).thenReturn(context);
        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));
        when(storeInventoryRepository.findByStoreAndProductForUpdate(10L, 1L))
                .thenReturn(Optional.of(inventory));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.STOCK_OUT);
        request.setQuantity(5);

        inventoryService.adjustStock(request);

        assertThat(inventory.getStock()).isEqualTo(15);
        verify(storeInventoryRepository).save(inventory);
        verify(inventoryLogRepository).save(any());
    }

    @Test
    void adjustStockSuccessfullySetsStockForAdjustment() {

        StoreContext context = context(1L, 10L);
        StoreInventory inventory = inventory(20L, 10L, 20);
        Product product = product(1L, context.business());

        when(storeContextService.resolve()).thenReturn(context);
        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));
        when(storeInventoryRepository.findByStoreAndProductForUpdate(10L, 1L))
                .thenReturn(Optional.of(inventory));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.ADJUSTMENT);
        request.setQuantity(12);

        inventoryService.adjustStock(request);

        assertThat(inventory.getStock()).isEqualTo(12);
        verify(storeInventoryRepository).save(inventory);
        verify(inventoryLogRepository).save(any());
    }

    @Test
    void adjustStockCreatesMissingInventoryRowForSelectedStore() {

        StoreContext context = context(1L, 10L);
        Product product = product(1L, context.business());

        when(storeContextService.resolve()).thenReturn(context);
        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));
        when(storeInventoryRepository.findByStoreAndProductForUpdate(10L, 1L))
                .thenReturn(Optional.empty());
        when(storeInventoryRepository.save(any(StoreInventory.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.STOCK_IN);
        request.setQuantity(7);

        inventoryService.adjustStock(request);

        ArgumentCaptor<StoreInventory> inventoryCaptor =
                ArgumentCaptor.forClass(StoreInventory.class);
        verify(storeInventoryRepository).save(inventoryCaptor.capture());
        assertThat(inventoryCaptor.getValue().getStore())
                .isSameAs(context.store());
        assertThat(inventoryCaptor.getValue().getStock()).isEqualTo(7);
    }

    @Test
    void adjustStockRejectsProductFromAnotherBusiness() {

        StoreContext context = context(1L, 10L);
        Business otherBusiness = mock(Business.class);
        when(otherBusiness.getId()).thenReturn(2L);
        Product product = product(1L, otherBusiness);

        when(storeContextService.resolve()).thenReturn(context);
        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));

        StockAdjustmentRequest request = new StockAdjustmentRequest();
        request.setProductId(1L);
        request.setType(InventoryTransactionType.STOCK_IN);
        request.setQuantity(1);

        assertThatThrownBy(() -> inventoryService.adjustStock(request))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(storeInventoryRepository, never()).save(any());
        verify(inventoryLogRepository, never()).save(any());
    }

    private StoreContext context(Long businessId, Long storeId) {
        Business business = mock(Business.class);
        lenient().when(business.getId()).thenReturn(businessId);
        Store store = mock(Store.class);
        lenient().when(store.getId()).thenReturn(storeId);
        return new StoreContext(business, store);
    }

    private Product product(Long id, Business business) {
        Product product = new Product();
        product.setBusiness(business);
        product.setName("Coffee");
        product.setBarcode("8900001");
        product.setSellingPrice(new java.math.BigDecimal("100.00"));
        product.setMinStock(1);
        return product;
    }

    private StoreInventory inventory(
            Long productId,
            Long storeId,
            int stock
    ) {
        StoreInventory inventory = new StoreInventory();
        inventory.setStock(stock);
        return inventory;
    }
}
