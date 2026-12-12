package com.creator.RetailFlow.demo.config;

import com.creator.RetailFlow.demo.dto.DemoResetResult;
import com.creator.RetailFlow.demo.service.DemoDataService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/*
 * Scheduled fresh start for the public sandbox. The default is every six
 * hours at 00:00, 06:00, 12:00 and 18:00 Asia/Kolkata.
 */
@Component
public class DemoResetScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(DemoResetScheduler.class);

    private final DemoSettings settings;
    private final DemoDataService dataService;

    public DemoResetScheduler(
            DemoSettings settings,
            DemoDataService dataService
    ) {
        this.settings = settings;
        this.dataService = dataService;
    }

    @Scheduled(
            cron = "${demo.reset-cron:0 0 */6 * * *}",
            zone = "${demo.timezone:Asia/Kolkata}"
    )
    public void resetDemoData() {

        if (!settings.isMode()) {
            return;
        }

        try {
            DemoResetResult result = dataService.reset();

            log.info(
                    "Scheduled demo reset built {} products, {} sales, "
                            + "{} returns in {} ms",
                    result.products(),
                    result.sales(),
                    result.returns(),
                    result.durationMs()
            );
        } catch (RuntimeException exception) {
            log.error("Scheduled demo reset failed", exception);
        }
    }
}
