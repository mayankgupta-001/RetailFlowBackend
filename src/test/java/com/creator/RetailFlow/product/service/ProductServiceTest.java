package com.creator.RetailFlow.product.service;

import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.product.dto.CreateProductRequest;
import com.creator.RetailFlow.product.dto.ProductResponse;
import com.creator.RetailFlow.product.dto.UpdateProductRequest;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private SaleItemRepository saleItemRepository;

    @Mock
    private InventoryLogRepository inventoryLogRepository;

    @InjectMocks
    private ProductService productService;

    @Test
    void createDefaultsPurchaseGstAndItcForOlderClients() {

        when(productRepository.save(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CreateProductRequest request = new CreateProductRequest();
        request.setName("Coffee");
        request.setBarcode("8900001");
        request.setSellingPrice(new BigDecimal("1200.00"));
        request.setCostPrice(new BigDecimal("600.00"));
        request.setStock(10);
        request.setMinStock(2);

        ProductResponse response = productService.createProduct(request);

        assertThat(response.getPurchaseTaxRate())
                .isEqualByComparingTo("0");
        assertThat(response.isItcEligible()).isFalse();
        assertThat(response.isArchived()).isFalse();
        assertThat(response.getArchivedAt()).isNull();
    }

    @Test
    void deleteArchivesProductWithSalesHistory() {

        Product product = product();

        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));
        when(saleItemRepository.existsByProductId(1L))
                .thenReturn(true);

        productService.deleteProduct(1L);

        assertThat(product.isArchived()).isTrue();
        assertThat(product.getArchivedAt()).isNotNull();
        verify(productRepository).save(product);
        verify(productRepository, never()).delete(any(Product.class));
        verify(inventoryLogRepository, never()).deleteByProductId(anyLong());
    }

    @Test
    void deletePermanentlyDeletesProductWithoutSalesHistory() {

        Product product = product();

        when(productRepository.findByIdForUpdate(2L))
                .thenReturn(Optional.of(product));
        when(saleItemRepository.existsByProductId(2L))
                .thenReturn(false);

        productService.deleteProduct(2L);

        assertThat(product.isArchived()).isFalse();
        verify(inventoryLogRepository).deleteByProductId(2L);
        verify(productRepository).delete(product);
        verify(productRepository, never()).save(any(Product.class));
    }

    @Test
    void archiveMarksProductArchivedAndRestoreClearsIt() {

        Product product = product();

        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));
        when(productRepository.save(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ProductResponse archived = productService.archiveProduct(1L);

        assertThat(archived.isArchived()).isTrue();
        assertThat(archived.getArchivedAt()).isNotNull();

        ProductResponse restored = productService.restoreProduct(1L);

        assertThat(restored.isArchived()).isFalse();
        assertThat(restored.getArchivedAt()).isNull();
    }

    @Test
    void archiveIsIdempotentForAlreadyArchivedProduct() {

        Product product = product();
        product.setArchived(true);
        LocalDateTime archivedAt = LocalDateTime.now().minusDays(1);
        product.setArchivedAt(archivedAt);

        when(productRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(product));

        ProductResponse response = productService.archiveProduct(1L);

        assertThat(response.isArchived()).isTrue();
        assertThat(response.getArchivedAt()).isEqualTo(archivedAt);
        verify(productRepository, never()).save(any(Product.class));
    }

    @Test
    void createPersistsExplicitPurchaseGstAndItc() {

        when(productRepository.save(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CreateProductRequest request = new CreateProductRequest();
        request.setName("Coffee");
        request.setBarcode("8900002");
        request.setSellingPrice(new BigDecimal("1200.00"));
        request.setCostPrice(new BigDecimal("600.00"));
        request.setTaxRate(new BigDecimal("12"));
        request.setPurchaseTaxRate(new BigDecimal("12"));
        request.setItcEligible(true);
        request.setStock(10);
        request.setMinStock(2);

        ProductResponse response = productService.createProduct(request);

        assertThat(response.getTaxRate()).isEqualByComparingTo("12");
        assertThat(response.getPurchaseTaxRate())
                .isEqualByComparingTo("12");
        assertThat(response.isItcEligible()).isTrue();
    }

    @Test
    void updateKeepsStoredPurchaseGstAndItcWhenFieldsAreOmitted() {

        Product product = product();

        when(productRepository.findById(1L))
                .thenReturn(Optional.of(product));
        when(productRepository.save(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UpdateProductRequest request = new UpdateProductRequest();
        request.setName("Coffee");
        request.setSellingPrice(new BigDecimal("1200.00"));
        request.setMinStock(2);

        ProductResponse response = productService.updateProduct(1L, request);

        assertThat(response.getPurchaseTaxRate())
                .isEqualByComparingTo("12");
        assertThat(response.isItcEligible()).isTrue();
    }

    @Test
    void updateChangesPurchaseGstAndItcWhenSupplied() {

        Product product = product();

        when(productRepository.findById(1L))
                .thenReturn(Optional.of(product));
        when(productRepository.save(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UpdateProductRequest request = new UpdateProductRequest();
        request.setName("Coffee");
        request.setSellingPrice(new BigDecimal("1200.00"));
        request.setMinStock(2);
        request.setPurchaseTaxRate(new BigDecimal("5"));
        request.setItcEligible(false);

        ProductResponse response = productService.updateProduct(1L, request);

        assertThat(response.getPurchaseTaxRate())
                .isEqualByComparingTo("5");
        assertThat(response.isItcEligible()).isFalse();
    }

    private Product product() {
        Product product = new Product();
        product.setName("Coffee");
        product.setBarcode("8900001");
        product.setSellingPrice(new BigDecimal("1200.00"));
        product.setCostPrice(new BigDecimal("600.00"));
        product.setStock(10);
        product.setMinStock(2);
        product.setPurchaseTaxRate(new BigDecimal("12"));
        product.setItcEligible(true);
        return product;
    }
}
