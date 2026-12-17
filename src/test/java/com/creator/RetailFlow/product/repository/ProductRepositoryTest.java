package com.creator.RetailFlow.product.repository;

import com.creator.RetailFlow.product.entity.Product;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/*
 * Pagination and filtering queries used by GET /api/products.
 */
@DataJpaTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:product_repo_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
class ProductRepositoryTest {

    @Autowired
    private ProductRepository productRepository;

    private Product product(String name, String barcode, String category) {
        Product product = new Product();
        product.setName(name);
        product.setBarcode(barcode);
        product.setSellingPrice(new BigDecimal("100.00"));
        product.setStock(10);
        product.setMinStock(2);
        product.setCategory(category);
        return product;
    }

    private void seed() {
        productRepository.saveAndFlush(product("Cotton Shirt", "8900001", "Apparel"));
        productRepository.saveAndFlush(product("Denim Jacket", "8900002", "Apparel"));
        productRepository.saveAndFlush(product("Rice 5kg", "8900003", "Grocery"));
        productRepository.saveAndFlush(product("Mystery Item", "8900004", null));
    }

    @Test
    void searchMatchesNameBarcodeAndCategoryIgnoringCase() {
        seed();

        Page<Product> byName = productRepository
                .findByNameContainingIgnoreCaseOrBarcodeContainingIgnoreCaseOrCategoryContainingIgnoreCase(
                        "shirt", "shirt", "shirt", PageRequest.of(0, 20)
                );
        assertThat(byName.getContent())
                .extracting(Product::getName)
                .containsExactly("Cotton Shirt");

        Page<Product> byBarcode = productRepository
                .findByNameContainingIgnoreCaseOrBarcodeContainingIgnoreCaseOrCategoryContainingIgnoreCase(
                        "8900003", "8900003", "8900003", PageRequest.of(0, 20)
                );
        assertThat(byBarcode.getContent())
                .extracting(Product::getName)
                .containsExactly("Rice 5kg");

        Page<Product> byCategory = productRepository
                .findByNameContainingIgnoreCaseOrBarcodeContainingIgnoreCaseOrCategoryContainingIgnoreCase(
                        "grocery", "grocery", "grocery", PageRequest.of(0, 20)
                );
        assertThat(byCategory.getContent())
                .extracting(Product::getName)
                .containsExactly("Rice 5kg");
    }

    @Test
    void categoryFilterMatchesExactCategoryAndUncategorized() {
        seed();

        assertThat(productRepository
                .findByCategoryIgnoreCase("apparel", PageRequest.of(0, 20))
                .getTotalElements()).isEqualTo(2);

        assertThat(productRepository
                .findUncategorized(PageRequest.of(0, 20))
                .getContent())
                .extracting(Product::getName)
                .containsExactly("Mystery Item");
    }

    @Test
    void findAllPagesSortedByName() {
        seed();

        Page<Product> firstPage = productRepository.findAll(
                PageRequest.of(0, 2, Sort.by("name").ascending())
        );
        Page<Product> secondPage = productRepository.findAll(
                PageRequest.of(1, 2, Sort.by("name").ascending())
        );

        assertThat(firstPage.getTotalElements()).isEqualTo(4);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(firstPage.getContent())
                .extracting(Product::getName)
                .containsExactly("Cotton Shirt", "Denim Jacket");
        assertThat(secondPage.getContent())
                .extracting(Product::getName)
                .containsExactly("Mystery Item", "Rice 5kg");
    }
}
