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
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/*
 * Pagination and filtering queries used by GET /api/products and the
 * admin archived listing.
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

    private Product archivedProduct(
            String name,
            String barcode,
            String category
    ) {
        Product product = product(name, barcode, category);
        product.setArchived(true);
        product.setArchivedAt(LocalDateTime.now());
        return product;
    }

    private void seed() {
        productRepository.saveAndFlush(product("Cotton Shirt", "8900001", "Apparel"));
        productRepository.saveAndFlush(product("Denim Jacket", "8900002", "Apparel"));
        productRepository.saveAndFlush(product("Rice 5kg", "8900003", "Grocery"));
        productRepository.saveAndFlush(product("Mystery Item", "8900004", null));
    }

    private void seedArchived() {
        productRepository.saveAndFlush(
                archivedProduct("Cork Hat", "8900010", "Apparel")
        );
        productRepository.saveAndFlush(
                archivedProduct("Old Spice", "8900011", "Grocery")
        );
        productRepository.saveAndFlush(
                archivedProduct("Lost Item", "8900012", null)
        );
    }

    @Test
    void searchMatchesNameBarcodeAndCategoryIgnoringCase() {
        seed();

        Page<Product> byName = productRepository.searchActive(
                "shirt", PageRequest.of(0, 20)
        );
        assertThat(byName.getContent())
                .extracting(Product::getName)
                .containsExactly("Cotton Shirt");

        Page<Product> byBarcode = productRepository.searchActive(
                "8900003", PageRequest.of(0, 20)
        );
        assertThat(byBarcode.getContent())
                .extracting(Product::getName)
                .containsExactly("Rice 5kg");

        Page<Product> byCategory = productRepository.searchActive(
                "grocery", PageRequest.of(0, 20)
        );
        assertThat(byCategory.getContent())
                .extracting(Product::getName)
                .containsExactly("Rice 5kg");
    }

    @Test
    void categoryFilterMatchesExactCategoryAndUncategorized() {
        seed();

        assertThat(productRepository
                .findByArchivedFalseAndCategoryIgnoreCase(
                        "apparel",
                        PageRequest.of(0, 20)
                )
                .getTotalElements()).isEqualTo(2);

        assertThat(productRepository
                .findUncategorizedActive(PageRequest.of(0, 20))
                .getContent())
                .extracting(Product::getName)
                .containsExactly("Mystery Item");
    }

    @Test
    void activeListPagesSortedByName() {
        seed();

        Page<Product> firstPage = productRepository.findByArchivedFalse(
                PageRequest.of(0, 2, Sort.by("name").ascending())
        );
        Page<Product> secondPage = productRepository.findByArchivedFalse(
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

    @Test
    void archivedProductsAreExcludedFromActiveQueries() {
        seed();
        seedArchived();

        assertThat(productRepository
                .findByArchivedFalse(PageRequest.of(0, 20))
                .getContent())
                .extracting(Product::getName)
                .doesNotContain("Cork Hat", "Old Spice", "Lost Item");

        assertThat(productRepository
                .searchActive("hat", PageRequest.of(0, 20))
                .getTotalElements()).isZero();

        assertThat(productRepository
                .findByArchivedFalseAndCategoryIgnoreCase(
                        "apparel",
                        PageRequest.of(0, 20)
                )
                .getContent())
                .extracting(Product::getName)
                .containsExactly("Cotton Shirt", "Denim Jacket");

        assertThat(productRepository
                .findUncategorizedActive(PageRequest.of(0, 20))
                .getContent())
                .extracting(Product::getName)
                .containsExactly("Mystery Item");
    }

    @Test
    void archivedQueriesReturnOnlyArchivedProductsWithSameFilters() {
        seed();
        seedArchived();

        assertThat(productRepository
                .findByArchivedTrue(PageRequest.of(0, 20))
                .getContent())
                .extracting(Product::getName)
                .containsExactlyInAnyOrder(
                        "Cork Hat",
                        "Old Spice",
                        "Lost Item"
                );

        assertThat(productRepository
                .searchArchived("hat", PageRequest.of(0, 20))
                .getContent())
                .extracting(Product::getName)
                .containsExactly("Cork Hat");

        assertThat(productRepository
                .findByArchivedTrueAndCategoryIgnoreCase(
                        "grocery",
                        PageRequest.of(0, 20)
                )
                .getContent())
                .extracting(Product::getName)
                .containsExactly("Old Spice");

        assertThat(productRepository
                .findUncategorizedArchived(PageRequest.of(0, 20))
                .getContent())
                .extracting(Product::getName)
                .containsExactly("Lost Item");
    }

    @Test
    void barcodeLookupForCheckoutExcludesArchivedProducts() {
        seed();
        seedArchived();

        assertThat(productRepository.findByBarcodeAndArchivedFalse("8900001"))
                .isPresent();
        assertThat(productRepository.findByBarcodeAndArchivedFalse("8900010"))
                .isEmpty();

        // The generic lookup still resolves the archived row for admin use.
        assertThat(productRepository.findByBarcode("8900010"))
                .isPresent();
    }
}
