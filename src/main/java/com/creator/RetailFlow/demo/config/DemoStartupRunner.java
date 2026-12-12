package com.creator.RetailFlow.demo.config;

import com.creator.RetailFlow.demo.service.DemoDataService;
import com.creator.RetailFlow.product.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/*
 * Runs after AdminSeeder (@Order(0)) so the owner account exists before
 * the reset deletes every other user. A failed seed is logged instead of
 * aborting startup: the app should still let the owner sign in and fix
 * the problem.
 */
@Component
@Order(1)
public class DemoStartupRunner implements ApplicationRunner {

    private static final Logger log =
            LoggerFactory.getLogger(DemoStartupRunner.class);

    private final DemoSettings settings;
    private final DemoDataService dataService;
    private final ProductRepository productRepository;

    public DemoStartupRunner(
            DemoSettings settings,
            DemoDataService dataService,
            ProductRepository productRepository
    ) {
        this.settings = settings;
        this.dataService = dataService;
        this.productRepository = productRepository;
    }

    @Override
    public void run(ApplicationArguments args) {

        if (!settings.isMode()) {
            return;
        }

        settings.validate();

        boolean empty = productRepository.count() == 0;

        if (!settings.isResetOnStartup() && !empty) {
            return;
        }

        try {
            dataService.reset();
        } catch (RuntimeException exception) {
            log.error("Demo startup reset failed", exception);
        }
    }
}
