package com.creator.RetailFlow.demo.config;

import com.creator.RetailFlow.demo.service.DemoAccountService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/*
 * Makes sure the advertised demo login works when DEMO_MODE is enabled.
 *
 * This deliberately provisions only the demo account. It never touches
 * products, sales, discounts, settings or any other business row, and
 * it never runs a reset. Those records are cleared only when the owner
 * explicitly calls the reset endpoint.
 */
@Component
@Order(1)
public class DemoAccountInitializer implements ApplicationRunner {

    private final DemoSettings settings;
    private final DemoAccountService accountService;

    public DemoAccountInitializer(
            DemoSettings settings,
            DemoAccountService accountService
    ) {
        this.settings = settings;
        this.accountService = accountService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!settings.isMode()) {
            return;
        }

        settings.validate();
        accountService.ensureDemoAccount();
    }
}
