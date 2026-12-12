package com.creator.RetailFlow.demo;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.repository.InvoiceCounterRepository;
import com.creator.RetailFlow.sale.repository.SaleRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnRepository;
import com.creator.RetailFlow.settings.repository.StoreSettingsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/*
 * Temporary local smoke test: starts the app with demo mode on so the
 * startup runner builds the whole workspace through the real services.
 */
@SpringBootTest(properties = {
        "demo.mode=true",
        "demo.username=demo",
        "demo.password=demo1234",
        "demo.reset-on-startup=true",
        "spring.flyway.enabled=false"
})
@ActiveProfiles("test")
class DemoModeSmokeTest {

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private SaleRepository saleRepository;

    @Autowired
    private SaleReturnRepository saleReturnRepository;

    @Autowired
    private InventoryLogRepository inventoryLogRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private InvoiceCounterRepository invoiceCounterRepository;

    @Autowired
    private StoreSettingsRepository storeSettingsRepository;

    @Test
    void startupBuildsTheDemoWorkspace() {

        assertEquals(23, productRepository.count());
        assertTrue(saleRepository.count() > 300,
                "expected a long sales history");
        assertTrue(saleReturnRepository.count() > 0,
                "expected seeded returns");
        assertTrue(inventoryLogRepository.count() > 100,
                "expected inventory history");
        assertTrue(invoiceCounterRepository.count() == 1,
                "expected a single invoice counter");

        assertTrue(userRepository.findByUsername("demo").isPresent());
        assertEquals(
                Role.ADMIN,
                userRepository.findByUsername("demo").orElseThrow().getRole()
        );

        assertTrue(
                storeSettingsRepository.findFirstByOrderByIdAsc()
                        .orElseThrow()
                        .getShopName()
                        .contains("Demo")
        );

        boolean hasOldSale = saleRepository.findAll().stream()
                .map(Sale::getCreatedAt)
                .anyMatch(createdAt -> createdAt.isBefore(
                        LocalDateTime.now().minusDays(80)
                ));

        assertTrue(hasOldSale, "expected sales older than 80 days");

        assertTrue(
                saleRepository.findAll().stream()
                        .allMatch(sale -> sale.getInvoiceNumber()
                                .startsWith("INV-"))
        );

        assertTrue(
                productRepository.findAll().stream()
                        .allMatch(product -> product.getStock() >= 0)
        );

        assertFalse(
                inventoryLogRepository.findAll().stream()
                        .anyMatch(log -> log.getCreatedAt() == null),
                "every inventory log should have a timestamp"
        );
    }
}
