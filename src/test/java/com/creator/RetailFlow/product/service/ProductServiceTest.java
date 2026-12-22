package com.creator.RetailFlow.product.service;

import com.creator.RetailFlow.product.dto.CreateProductRequest;
import com.creator.RetailFlow.product.dto.ProductResponse;
import com.creator.RetailFlow.product.dto.UpdateProductRequest;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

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
