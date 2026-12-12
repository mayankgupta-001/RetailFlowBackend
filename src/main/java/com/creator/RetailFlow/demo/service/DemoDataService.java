package com.creator.RetailFlow.demo.service;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.demo.config.DemoSettings;
import com.creator.RetailFlow.demo.dto.DemoResetResult;
import com.creator.RetailFlow.discount.entity.Discount;
import com.creator.RetailFlow.discount.repository.DiscountRepository;
import com.creator.RetailFlow.inventory.dto.StockAdjustmentRequest;
import com.creator.RetailFlow.inventory.entity.InventoryTransactionType;
import com.creator.RetailFlow.inventory.repository.InventoryLogRepository;
import com.creator.RetailFlow.inventory.service.InventoryService;
import com.creator.RetailFlow.product.entity.Product;
import com.creator.RetailFlow.product.repository.ProductRepository;
import com.creator.RetailFlow.sale.dto.CheckoutItemRequest;
import com.creator.RetailFlow.sale.dto.CheckoutRequest;
import com.creator.RetailFlow.sale.dto.CreateReturnItemRequest;
import com.creator.RetailFlow.sale.dto.CreateReturnRequest;
import com.creator.RetailFlow.sale.entity.DiscountType;
import com.creator.RetailFlow.sale.entity.PaymentMethod;
import com.creator.RetailFlow.sale.entity.RefundMethod;
import com.creator.RetailFlow.sale.entity.Sale;
import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.repository.CheckoutIdempotencyRepository;
import com.creator.RetailFlow.sale.repository.CreditNoteCounterRepository;
import com.creator.RetailFlow.sale.repository.InvoiceCounterRepository;
import com.creator.RetailFlow.sale.repository.SaleItemRepository;
import com.creator.RetailFlow.sale.repository.SaleRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnItemRepository;
import com.creator.RetailFlow.sale.repository.SaleReturnRepository;
import com.creator.RetailFlow.sale.service.ReturnService;
import com.creator.RetailFlow.sale.service.SaleService;
import com.creator.RetailFlow.settings.entity.StoreSettings;
import com.creator.RetailFlow.settings.repository.StoreSettingsRepository;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/*
 * Builds and resets the public demo workspace.
 *
 * The demo is a real ADMIN account on this deployment, so its data must
 * be disposable. Everything here is gated by DEMO_MODE and runs inside a
 * single transaction: a failed seed rolls back instead of leaving half a
 * shop behind.
 *
 * Sales and returns are created through the normal services, never by
 * writing rows directly. That keeps stock movements, GST snapshots,
 * invoice numbers, credit notes and return counters consistent with the
 * app. The only shortcut is backdating the timestamps afterwards with
 * bulk updates, because the entities deliberately make created_at
 * immutable.
 */
@Service
public class DemoDataService {

    private static final Logger log =
            LoggerFactory.getLogger(DemoDataService.class);

    private static final List<String> BASE_CASHIERS =
            List.of("priya", "arjun", "neha", "rahul");

    private static final String CASHIER_PASSWORD = "cashier123";

    private static final int HISTORY_DAYS = 95;

    private static final List<String> RETURN_REASONS = List.of(
            "Size did not fit",
            "Customer changed their mind",
            "Damaged on arrival",
            "Wrong item billed",
            "Quality not as expected"
    );

    // More weight around lunch and the evening rush than at opening.
    private static final int[] WEIGHTED_HOURS = {
            9, 10, 11, 11, 12, 12, 13, 14, 15, 16,
            17, 17, 18, 18, 18, 19, 19, 19, 20, 20, 21
    };

    private final DemoSettings settings;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final ReentrantLock resetLock = new ReentrantLock();

    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final DiscountRepository discountRepository;
    private final StoreSettingsRepository storeSettingsRepository;
    private final SaleRepository saleRepository;
    private final SaleItemRepository saleItemRepository;
    private final SaleReturnRepository saleReturnRepository;
    private final SaleReturnItemRepository saleReturnItemRepository;
    private final CheckoutIdempotencyRepository checkoutIdempotencyRepository;
    private final InventoryLogRepository inventoryLogRepository;
    private final InvoiceCounterRepository invoiceCounterRepository;
    private final CreditNoteCounterRepository creditNoteCounterRepository;
    private final InventoryService inventoryService;
    private final SaleService saleService;
    private final ReturnService returnService;
    private final EntityManager entityManager;

    public DemoDataService(
            DemoSettings settings,
            PasswordEncoder passwordEncoder,
            PlatformTransactionManager transactionManager,
            EntityManager entityManager,
            UserRepository userRepository,
            ProductRepository productRepository,
            DiscountRepository discountRepository,
            StoreSettingsRepository storeSettingsRepository,
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            SaleReturnRepository saleReturnRepository,
            SaleReturnItemRepository saleReturnItemRepository,
            CheckoutIdempotencyRepository checkoutIdempotencyRepository,
            InventoryLogRepository inventoryLogRepository,
            InvoiceCounterRepository invoiceCounterRepository,
            CreditNoteCounterRepository creditNoteCounterRepository,
            InventoryService inventoryService,
            SaleService saleService,
            ReturnService returnService
    ) {
        this.settings = settings;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.entityManager = entityManager;
        this.userRepository = userRepository;
        this.productRepository = productRepository;
        this.discountRepository = discountRepository;
        this.storeSettingsRepository = storeSettingsRepository;
        this.saleRepository = saleRepository;
        this.saleItemRepository = saleItemRepository;
        this.saleReturnRepository = saleReturnRepository;
        this.saleReturnItemRepository = saleReturnItemRepository;
        this.checkoutIdempotencyRepository = checkoutIdempotencyRepository;
        this.inventoryLogRepository = inventoryLogRepository;
        this.invoiceCounterRepository = invoiceCounterRepository;
        this.creditNoteCounterRepository = creditNoteCounterRepository;
        this.inventoryService = inventoryService;
        this.saleService = saleService;
        this.returnService = returnService;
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

        log.info("Resetting demo workspace");

        purgeBusinessData();
        seedStoreSettings();

        List<String> cashiers = seedUsers();
        List<Product> products = seedProducts();
        int discounts = seedDiscounts();

        List<SeededSale> sales = seedSales(products, cashiers);
        int returns = seedReturns(sales);

        applyLowStockShowcase(products);

        long durationMs = System.currentTimeMillis() - startedAt;

        DemoResetResult result = new DemoResetResult(
                "Demo workspace reset",
                products.size(),
                sales.size(),
                returns,
                discounts,
                durationMs,
                LocalDateTime.now()
        );

        log.info(
                "Demo reset complete in {} ms: {} products, {} sales, {} returns",
                durationMs,
                products.size(),
                sales.size(),
                returns
        );

        return result;
    }

    /*
     * Delete order follows the foreign keys:
     * checkout idempotency -> return lines -> returns -> sale lines ->
     * sales -> inventory logs -> discounts -> products.
     */
    private void purgeBusinessData() {

        checkoutIdempotencyRepository.deleteAllInBatch();
        saleReturnItemRepository.deleteAllInBatch();
        saleReturnRepository.deleteAllInBatch();
        saleItemRepository.deleteAllInBatch();
        saleRepository.deleteAllInBatch();
        inventoryLogRepository.deleteAllInBatch();
        discountRepository.deleteAllInBatch();
        productRepository.deleteAllInBatch();

        invoiceCounterRepository.deleteAllInBatch();
        creditNoteCounterRepository.deleteAllInBatch();
    }

    private void seedStoreSettings() {

        List<StoreSettings> existing = storeSettingsRepository.findAll();

        StoreSettings settingsRow = existing.isEmpty()
                ? new StoreSettings()
                : existing.get(0);

        settingsRow.setShopName("RetailFlow Demo Store");
        settingsRow.setAddress(
                "14, 3rd Cross, Indiranagar\nBengaluru, Karnataka 560038"
        );
        settingsRow.setPhone("+91 80 4123 5678");
        settingsRow.setStateCode("29");
        settingsRow.setGstin("29ABCDE1234F1Z5");

        storeSettingsRepository.save(settingsRow);

        if (existing.size() > 1) {
            storeSettingsRepository.deleteAllInBatch(
                    existing.subList(1, existing.size())
            );
        }
    }

    /*
     * Keeps the owner and the demo account, removes everything else
     * (including any admin a visitor may have created) and recreates the
     * cashier team.
     */
    private List<String> seedUsers() {

        String owner = settings.getOwnerUsername();
        String demo = settings.getUsername();

        List<String> cashiers = BASE_CASHIERS.stream()
                .filter(name -> !name.equals(owner))
                .filter(name -> !name.equals(demo))
                .toList();

        Set<String> keep = new HashSet<>();
        keep.add(owner);
        keep.add(demo);
        keep.addAll(cashiers);

        List<User> stale = userRepository.findAll().stream()
                .filter(user -> !keep.contains(user.getUsername()))
                .toList();

        if (!stale.isEmpty()) {
            userRepository.deleteAllInBatch(stale);
        }

        upsertUser(demo, settings.getPassword(), Role.ADMIN);

        for (String cashier : cashiers) {
            upsertUser(cashier, CASHIER_PASSWORD, Role.CASHIER);
        }

        return cashiers;
    }

    private void upsertUser(String username, String password, Role role) {

        User user = userRepository.findByUsername(username)
                .orElseGet(User::new);

        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(role);

        userRepository.save(user);
    }

    private List<Product> seedProducts() {

        LocalDateTime createdAt = LocalDateTime.now().minusMonths(6);
        LocalDateTime updatedAt = LocalDateTime.now();

        List<ProductSeed> seeds = List.of(
                new ProductSeed(
                        "Amul Taaza Milk 1L", "890123450001",
                        "Dairy", "72.00", "62.00", 800, 60, "0.00", "0401"
                ),
                new ProductSeed(
                        "Amul Butter 500g", "890123450002",
                        "Dairy", "285.00", "250.00", 500, 40, "12.00", "0405"
                ),
                new ProductSeed(
                        "Farm Fresh Eggs 12s", "890123450003",
                        "Dairy", "84.00", "72.00", 600, 50, "0.00", "0407"
                ),
                new ProductSeed(
                        "Britannia Brown Bread 400g", "890123450004",
                        "Bakery", "55.00", "45.00", 500, 50, "5.00", "1905"
                ),
                new ProductSeed(
                        "Britannia Good Day 200g", "890123450005",
                        "Snacks", "50.00", "40.00", 700, 60, "18.00", "1905"
                ),
                new ProductSeed(
                        "Lay's Classic Salted 78g", "890123450006",
                        "Snacks", "30.00", "24.00", 800, 70, "18.00", "2003"
                ),
                new ProductSeed(
                        "Haldiram's Aloo Bhujia 400g", "890123450007",
                        "Snacks", "120.00", "100.00", 600, 50, "12.00", "2106"
                ),
                new ProductSeed(
                        "Coca-Cola 750ml", "890123450008",
                        "Beverages", "45.00", "35.00", 700, 60, "28.00", "2202"
                ),
                new ProductSeed(
                        "Real Mixed Fruit Juice 1L", "890123450009",
                        "Beverages", "125.00", "105.00", 500, 45, "12.00", "2009"
                ),
                new ProductSeed(
                        "Tata Tea Premium 500g", "890123450010",
                        "Beverages", "285.00", "245.00", 500, 45, "5.00", "0902"
                ),
                new ProductSeed(
                        "Nescafé Classic 100g", "890123450011",
                        "Beverages", "330.00", "290.00", 450, 25, "18.00", "2101"
                ),
                new ProductSeed(
                        "Aashirvaad Atta 5kg", "890123450012",
                        "Staples", "285.00", "250.00", 550, 50, "5.00", "1101"
                ),
                new ProductSeed(
                        "India Gate Basmati Rice 5kg", "890123450013",
                        "Staples", "650.00", "580.00", 450, 40, "5.00", "1006"
                ),
                new ProductSeed(
                        "Fortune Sunflower Oil 1L", "890123450014",
                        "Staples", "145.00", "132.00", 550, 50, "5.00", "1512"
                ),
                new ProductSeed(
                        "Toor Dal 1kg", "890123450015",
                        "Staples", "165.00", "148.00", 600, 55, "5.00", "0713"
                ),
                new ProductSeed(
                        "Sugar 1kg", "890123450016",
                        "Staples", "48.00", "42.00", 700, 60, "5.00", "1701"
                ),
                new ProductSeed(
                        "Colgate Strong Teeth 200g", "890123450017",
                        "Personal Care", "110.00", "92.00", 550, 50, "18.00", "3306"
                ),
                new ProductSeed(
                        "Dove Shampoo 340ml", "890123450018",
                        "Personal Care", "399.00", "340.00", 450, 20, "18.00", "3305"
                ),
                new ProductSeed(
                        "Dettol Handwash 750ml", "890123450019",
                        "Personal Care", "199.00", "170.00", 500, 45, "18.00", "3401"
                ),
                new ProductSeed(
                        "Surf Excel 1kg", "890123450020",
                        "Household", "210.00", "185.00", 550, 50, "18.00", "3402"
                ),
                new ProductSeed(
                        "Vim Dishwash Bar 300g", "890123450021",
                        "Household", "45.00", "38.00", 650, 60, "18.00", "3402"
                ),
                new ProductSeed(
                        "Classmate Notebook 200 pages", "890123450022",
                        "Stationery", "65.00", "50.00", 600, 55, "12.00", "4820"
                ),
                new ProductSeed(
                        "Reynolds Pen 10-pack", "890123450023",
                        "Stationery", "100.00", "80.00", 500, 50, "18.00", "9608"
                )
        );

        List<Product> products = new ArrayList<>(seeds.size());

        for (ProductSeed seed : seeds) {

            Product product = new Product();

            product.setName(seed.name());
            product.setBarcode(seed.barcode());
            product.setCategory(seed.category());
            product.setSellingPrice(new BigDecimal(seed.sellingPrice()));
            product.setCostPrice(new BigDecimal(seed.costPrice()));
            product.setStock(seed.stock());
            product.setMinStock(seed.minStock());
            product.setTaxRate(new BigDecimal(seed.taxRate()));
            product.setHsnCode(seed.hsnCode());
            product.setCreatedAt(createdAt);
            product.setUpdatedAt(updatedAt);

            products.add(productRepository.save(product));
        }

        return products;
    }

    private int seedDiscounts() {

        LocalDateTime now = LocalDateTime.now();

        List<Discount> discounts = List.of(
                discount(
                        "Weekend Saver 10%",
                        DiscountType.PERCENTAGE,
                        "10.00",
                        now.minusDays(20),
                        now.plusDays(3),
                        true
                ),
                discount(
                        "Festive Flat ₹100",
                        DiscountType.FIXED,
                        "100.00",
                        now.plusDays(7),
                        now.plusDays(21),
                        true
                ),
                discount(
                        "Bulk Buy 5%",
                        DiscountType.PERCENTAGE,
                        "5.00",
                        now.plusDays(30),
                        now.plusDays(60),
                        true
                ),
                discount(
                        "Clearance 15%",
                        DiscountType.PERCENTAGE,
                        "15.00",
                        now.minusDays(60),
                        now.minusDays(10),
                        false
                )
        );

        discountRepository.saveAll(discounts);

        return discounts.size();
    }

    private Discount discount(
            String name,
            DiscountType type,
            String value,
            LocalDateTime startAt,
            LocalDateTime endAt,
            boolean active
    ) {

        Discount discount = new Discount();

        discount.setName(name);
        discount.setType(type);
        discount.setValue(new BigDecimal(value));
        discount.setStartAt(startAt);
        discount.setEndAt(endAt);
        discount.setActive(active);

        return discount;
    }

    private List<SeededSale> seedSales(
            List<Product> products,
            List<String> cashiers
    ) {

        Random random = new Random(System.nanoTime());

        List<Long> productIds = products.stream()
                .map(Product::getId)
                .toList();

        List<String> sellers = cashiers.isEmpty()
                ? List.of(settings.getUsername())
                : cashiers;

        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now();

        List<SeededSale> seeded = new ArrayList<>();

        // Oldest first, so invoice numbers grow with time.
        for (int offset = HISTORY_DAYS; offset >= 0; offset--) {

            LocalDate date = today.minusDays(offset);
            int count = salesForDay(date, now, random);
            List<LocalDateTime> times = timestampsFor(
                    date, count, now, random
            );

            for (LocalDateTime when : times) {

                CheckoutRequest request = buildCheckout(
                        productIds, random
                );

                String soldBy = sellers.get(
                        random.nextInt(sellers.size())
                );

                Sale sale = saleService.checkout(request, soldBy);

                // Flush so the sale lines have IDs before they are
                // remembered for the seeded returns.
                saleRepository.flush();

                Long saleId = sale.getId();
                String invoiceNumber = sale.getInvoiceNumber();

                List<SaleLine> lines = sale.getItems().stream()
                        .map(item -> new SaleLine(
                                item.getId(),
                                item.getQuantity()
                        ))
                        .toList();

                saleRepository.updateCreatedAt(saleId, when);
                inventoryLogRepository.updateCreatedAtByReason(
                        "Sale " + invoiceNumber,
                        when
                );

                seeded.add(new SeededSale(
                        saleId,
                        when,
                        soldBy,
                        lines
                ));

                /*
                 * Drop every managed entity before the next sale. Without
                 * this the transaction accumulates ~900 sales, their lines
                 * and inventory logs, and each flush dirty-checks the whole
                 * growing graph - the seed degrades quadratically and can
                 * take minutes. Only IDs are needed afterwards, so detaching
                 * is safe.
                 */
                entityManager.flush();
                entityManager.clear();
            }
        }

        return seeded;
    }

    private CheckoutRequest buildCheckout(
            List<Long> productIds,
            Random random
    ) {

        int lineCount = 1 + random.nextInt(4);
        List<Integer> chosen = new ArrayList<>(lineCount);

        while (chosen.size() < lineCount
                && chosen.size() < productIds.size()) {

            int index = random.nextInt(productIds.size());

            if (!chosen.contains(index)) {
                chosen.add(index);
            }
        }

        List<CheckoutItemRequest> items = new ArrayList<>(chosen.size());

        for (int index : chosen) {

            CheckoutItemRequest item = new CheckoutItemRequest();

            item.setProductId(productIds.get(index));
            item.setQuantity(quantity(random));

            items.add(item);
        }

        CheckoutRequest request = new CheckoutRequest();

        request.setItems(items);
        request.setPaymentMethod(paymentMethod(random));

        if (random.nextDouble() < 0.20) {
            request.setDiscountType(DiscountType.PERCENTAGE);
            request.setDiscount(
                    BigDecimal.valueOf(random.nextBoolean() ? 5 : 10)
            );
        } else {
            request.setDiscountType(DiscountType.FIXED);
            request.setDiscount(BigDecimal.ZERO);
        }

        return request;
    }

    private int quantity(Random random) {

        double roll = random.nextDouble();

        if (roll < 0.70) {
            return 1;
        }

        if (roll < 0.92) {
            return 2;
        }

        return 3;
    }

    private PaymentMethod paymentMethod(Random random) {

        double roll = random.nextDouble();

        if (roll < 0.45) {
            return PaymentMethod.UPI;
        }

        if (roll < 0.78) {
            return PaymentMethod.CASH;
        }

        return PaymentMethod.CARD;
    }

    private int salesForDay(
            LocalDate date,
            LocalDateTime now,
            Random random
    ) {

        DayOfWeek day = date.getDayOfWeek();

        int base = day == DayOfWeek.SATURDAY
                || day == DayOfWeek.SUNDAY
                ? 10
                : 6;

        int count = Math.max(3, base + random.nextInt(5) - 2);

        if (date.equals(now.toLocalDate())) {

            int hour = now.getHour();

            double fraction = hour < 9
                    ? 0.20
                    : Math.min(1.0, 0.25 + (hour - 9) * 0.075);

            count = Math.max(
                    1,
                    (int) Math.round(count * fraction)
            );
        }

        return count;
    }

    /*
     * Builds business-hours timestamps for one day. Today is truncated
     * at the current time so the dashboard never shows a future sale.
     */
    private List<LocalDateTime> timestampsFor(
            LocalDate date,
            int count,
            LocalDateTime now,
            Random random
    ) {

        LocalDateTime open = date.atTime(9, 0);
        LocalDateTime close = date.atTime(21, 0);

        if (!date.isBefore(now.toLocalDate())) {
            close = now.minusMinutes(2);
        }

        if (!close.isAfter(open)) {
            open = date.atStartOfDay();
            close = now.minusMinutes(2);
        }

        if (!close.isAfter(open)) {
            return List.of();
        }

        long spanMinutes = Duration.between(open, close).toMinutes();

        List<LocalDateTime> times = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {

            LocalDateTime candidate;

            if (spanMinutes < 60) {
                candidate = open.plusMinutes(
                        random.nextInt((int) Math.max(1, spanMinutes))
                );
            } else {
                int hour = WEIGHTED_HOURS[
                        random.nextInt(WEIGHTED_HOURS.length)
                ];

                candidate = date.atTime(hour, random.nextInt(60));

                if (candidate.isBefore(open)) {
                    candidate = open.plusMinutes(
                            random.nextInt((int) spanMinutes)
                    );
                }

                if (candidate.isAfter(close)) {
                    candidate = close.minusMinutes(random.nextInt(30));
                }
            }

            if (candidate.isBefore(open)) {
                candidate = open;
            }

            if (candidate.isAfter(close)) {
                candidate = close;
            }

            times.add(candidate);
        }

        times.sort(Comparator.naturalOrder());

        return times;
    }

    private int seedReturns(List<SeededSale> sales) {

        Random random = new Random(System.nanoTime());

        String owner = settings.getOwnerUsername();
        LocalDateTime now = LocalDateTime.now();

        int created = 0;

        for (SeededSale sale : sales) {

            if (sale.lines().isEmpty()) {
                continue;
            }

            // Returns need a little time to happen.
            if (sale.createdAt().isAfter(now.minusDays(2))) {
                continue;
            }

            if (random.nextDouble() >= 0.09) {
                continue;
            }

            SaleLine line = sale.lines().get(
                    random.nextInt(sale.lines().size())
            );

            if (line.quantity() == null || line.quantity() < 1) {
                continue;
            }

            int quantity = line.quantity() > 1
                    && random.nextDouble() < 0.25
                    ? line.quantity()
                    : 1;

            boolean damaged = random.nextDouble() < 0.15;

            CreateReturnRequest request = new CreateReturnRequest();

            CreateReturnItemRequest item = new CreateReturnItemRequest();
            item.setSaleItemId(line.saleItemId());
            item.setQuantity(quantity);

            request.setItems(List.of(item));
            request.setReason(
                    RETURN_REASONS.get(
                            random.nextInt(RETURN_REASONS.size())
                    )
            );
            request.setRefundMethod(refundMethod(random));
            request.setRestocked(!damaged);

            LocalDateTime createdAt = sale.createdAt()
                    .plusHours(6 + random.nextInt(60));

            if (createdAt.isAfter(now.minusMinutes(15))) {
                createdAt = now.minusMinutes(
                        15 + random.nextInt(180)
                );
            }

            if (createdAt.isBefore(sale.createdAt().plusMinutes(30))) {
                createdAt = sale.createdAt().plusMinutes(30);
            }

            SaleReturn saleReturn;

            try {
                saleReturn = returnService.createReturn(
                        sale.saleId(),
                        request,
                        sale.soldBy(),
                        false,
                        null
                );
            } catch (RuntimeException exception) {
                log.warn(
                        "Skipping seeded return for sale {}: {}",
                        sale.saleId(),
                        exception.getMessage()
                );
                continue;
            }

            Long returnId = saleReturn.getId();
            String returnNumber = saleReturn.getReturnNumber();

            try {

                double outcome = random.nextDouble();
                LocalDateTime reviewedAt = null;
                boolean approved = false;

                if (outcome < 0.18) {
                    // Pending: left in the admin queue on purpose.
                } else if (outcome < 0.82) {
                    returnService.approve(returnId, owner);
                    approved = true;
                    reviewedAt = reviewTime(createdAt, now, random);
                } else {
                    returnService.reject(
                            returnId,
                            owner,
                            "Item did not match the invoice"
                    );
                    reviewedAt = reviewTime(createdAt, now, random);
                }

                saleReturnRepository.updateTimestamps(
                        returnId,
                        createdAt,
                        reviewedAt
                );

                if (approved) {
                    inventoryLogRepository.updateCreatedAtByReason(
                            "Return " + returnNumber,
                            reviewedAt
                    );
                    inventoryLogRepository.updateCreatedAtByReason(
                            "Damaged return " + returnNumber,
                            reviewedAt
                    );
                }

                created++;

            } catch (RuntimeException exception) {
                log.warn(
                        "Return {} for sale {} stayed pending: {}",
                        returnNumber,
                        sale.saleId(),
                        exception.getMessage()
                );
            }

            // Keep the persistence context bounded across dozens of returns.
            entityManager.flush();
            entityManager.clear();
        }

        return created;
    }

    private LocalDateTime reviewTime(
            LocalDateTime createdAt,
            LocalDateTime now,
            Random random
    ) {

        LocalDateTime reviewedAt = createdAt.plusHours(
                1 + random.nextInt(20)
        );

        if (reviewedAt.isAfter(now.minusMinutes(5))) {
            reviewedAt = now.minusMinutes(
                    5 + random.nextInt(60)
            );
        }

        if (reviewedAt.isBefore(createdAt)) {
            reviewedAt = createdAt.plusMinutes(30);
        }

        if (reviewedAt.isAfter(now)) {
            reviewedAt = now.minusMinutes(1);
        }

        return reviewedAt;
    }

    private RefundMethod refundMethod(Random random) {

        double roll = random.nextDouble();

        if (roll < 0.60) {
            return RefundMethod.ORIGINAL;
        }

        return random.nextBoolean()
                ? RefundMethod.CASH
                : RefundMethod.UPI;
    }

    /*
     * Two products are deliberately left below their minimum so the
     * dashboard and inventory page have low-stock cards to show.
     */
    private void applyLowStockShowcase(List<Product> products) {

        setStock(products, "Nescafé Classic 100g", 12);
        setStock(products, "Dove Shampoo 340ml", 8);
    }

    private void setStock(
            List<Product> products,
            String productName,
            int target
    ) {

        products.stream()
                .filter(product -> productName.equals(product.getName()))
                .findFirst()
                .ifPresent(product -> {

                    String reason = "Stock count correction - "
                            + product.getName();

                    StockAdjustmentRequest request =
                            new StockAdjustmentRequest();

                    request.setProductId(product.getId());
                    request.setType(InventoryTransactionType.ADJUSTMENT);
                    request.setQuantity(target);
                    request.setReason(reason);

                    inventoryService.adjustStock(request);

                    inventoryLogRepository.updateCreatedAtByReason(
                            reason,
                            LocalDateTime.now().minusDays(1)
                    );
                });
    }

    private record ProductSeed(
            String name,
            String barcode,
            String category,
            String sellingPrice,
            String costPrice,
            int stock,
            int minStock,
            String taxRate,
            String hsnCode
    ) {
    }

    private record SaleLine(Long saleItemId, Integer quantity) {
    }

    private record SeededSale(
            Long saleId,
            LocalDateTime createdAt,
            String soldBy,
            List<SaleLine> lines
    ) {
    }
}
