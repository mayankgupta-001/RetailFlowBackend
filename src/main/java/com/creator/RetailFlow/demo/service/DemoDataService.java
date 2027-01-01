package com.creator.RetailFlow.demo.service;

import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.demo.config.DemoSettings;
import com.creator.RetailFlow.demo.dto.DemoResetResult;
import com.creator.RetailFlow.discount.repository.DiscountRepository;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.sale.repository.CheckoutIdempotencyRepository;
import com.creator.RetailFlow.sale.repository.CreditNoteCounterRepository;
import com.creator.RetailFlow.sale.repository.InvoiceCounterRepository;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;
import com.creator.RetailFlow.sale.repository.SalePaymentRepository;
import com.creator.RetailFlow.sale.repository.SaleRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnItemRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnRepository;
import com.creator.RetailFlow.settings.repository.StoreSettingsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/*
 * Manual reset for the public demo workspace.
 *
 * There is no seeding here by design: the demo starts empty and reset
 * simply deletes business rows and visitor-created accounts. Only the
 * owner account and the opt-in demo login account survive, along with
 * the write switch in demo_control. There is no startup reset and no
 * scheduler; this service runs only when the owner calls the endpoint.
 */
@Service
public class DemoDataService {

    private static final Logger log =
            LoggerFactory.getLogger(DemoDataService.class);

    private final DemoSettings settings;
    private final DemoAccountService accountService;
    private final TransactionTemplate transactionTemplate;
    private final ReentrantLock resetLock = new ReentrantLock();

    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final DiscountRepository discountRepository;
    private final StoreSettingsRepository storeSettingsRepository;
    private final SaleRepository saleRepository;
    private final SaleItemRepository saleItemRepository;
    private final SalePaymentRepository salePaymentRepository;
    private final SaleReturnRepository saleReturnRepository;
    private final SaleReturnItemRepository saleReturnItemRepository;
    private final CheckoutIdempotencyRepository checkoutIdempotencyRepository;
    private final InventoryLogRepository inventoryLogRepository;
    private final InvoiceCounterRepository invoiceCounterRepository;
    private final CreditNoteCounterRepository creditNoteCounterRepository;

    public DemoDataService(
            DemoSettings settings,
            DemoAccountService accountService,
            PlatformTransactionManager transactionManager,
            UserRepository userRepository,
            ProductRepository productRepository,
            DiscountRepository discountRepository,
            StoreSettingsRepository storeSettingsRepository,
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            SalePaymentRepository salePaymentRepository,
            SaleReturnRepository saleReturnRepository,
            SaleReturnItemRepository saleReturnItemRepository,
            CheckoutIdempotencyRepository checkoutIdempotencyRepository,
            InventoryLogRepository inventoryLogRepository,
            InvoiceCounterRepository invoiceCounterRepository,
            CreditNoteCounterRepository creditNoteCounterRepository
    ) {
        this.settings = settings;
        this.accountService = accountService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.userRepository = userRepository;
        this.productRepository = productRepository;
        this.discountRepository = discountRepository;
        this.storeSettingsRepository = storeSettingsRepository;
        this.saleRepository = saleRepository;
        this.saleItemRepository = saleItemRepository;
        this.salePaymentRepository = salePaymentRepository;
        this.saleReturnRepository = saleReturnRepository;
        this.saleReturnItemRepository = saleReturnItemRepository;
        this.checkoutIdempotencyRepository = checkoutIdempotencyRepository;
        this.inventoryLogRepository = inventoryLogRepository;
        this.invoiceCounterRepository = invoiceCounterRepository;
        this.creditNoteCounterRepository = creditNoteCounterRepository;
    }

    /*
     * The transaction is opened here rather than with @Transactional so
     * the resetLock covers the commit: a second caller cannot start
     * deleting rows while the first reset has not committed yet.
     */
    public DemoResetResult reset() {

        if (!settings.isMode()) {
            throw new IllegalStateException(
                    "Demo mode is disabled; refusing to reset data"
            );
        }

        resetLock.lock();

        try {
            DemoResetResult result = transactionTemplate.execute(
                    status -> doReset()
            );

            if (result == null) {
                throw new IllegalStateException(
                        "Demo reset finished without a result"
                );
            }

            return result;
        } finally {
            resetLock.unlock();
        }
    }

    private DemoResetResult doReset() {

        long startedAt = System.currentTimeMillis();

        log.info("Clearing demo workspace");

        String owner = settings.getOwnerUsername();
        String demo = settings.getUsername();

        long products = productRepository.count();
        long sales = saleRepository.count();
        long returns = saleReturnRepository.count();
        long discounts = discountRepository.count();

        List<User> staleUsers = userRepository.findAll().stream()
                .filter(user -> !owner.equals(user.getUsername()))
                .filter(user -> !demo.equals(user.getUsername()))
                .toList();

        long users = staleUsers.size();

        purgeBusinessData();

        if (!staleUsers.isEmpty()) {
            userRepository.deleteAllInBatch(staleUsers);
        }

        // Keep the advertised demo login working after visitors edit or
        // delete the account; this still creates no business records.
        accountService.ensureDemoAccount();

        long durationMs = System.currentTimeMillis() - startedAt;

        DemoResetResult result = new DemoResetResult(
                "Demo workspace cleared",
                products,
                sales,
                returns,
                discounts,
                users,
                durationMs,
                LocalDateTime.now()
        );

        log.info(
                "Demo workspace cleared in {} ms: {} products, {} sales, "
                        + "{} returns and {} visitor accounts removed",
                durationMs,
                products,
                sales,
                returns,
                users
        );

        return result;
    }

    /*
     * Delete order follows the foreign keys:
     * idempotency -> return lines -> returns -> payment lines -> sale
     * lines -> sales -> inventory logs -> discounts -> products, then
     * counters and store settings. Nothing is recreated afterwards.
     */
    private void purgeBusinessData() {

        checkoutIdempotencyRepository.deleteAllInBatch();
        saleReturnItemRepository.deleteAllInBatch();
        saleReturnRepository.deleteAllInBatch();
        salePaymentRepository.deleteAllInBatch();
        saleItemRepository.deleteAllInBatch();
        saleRepository.deleteAllInBatch();
        inventoryLogRepository.deleteAllInBatch();
        discountRepository.deleteAllInBatch();
        productRepository.deleteAllInBatch();

        invoiceCounterRepository.deleteAllInBatch();
        creditNoteCounterRepository.deleteAllInBatch();
        storeSettingsRepository.deleteAllInBatch();
    }
}
