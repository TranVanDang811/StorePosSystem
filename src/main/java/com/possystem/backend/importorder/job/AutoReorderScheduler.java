package com.possystem.backend.importorder.job;

import com.possystem.backend.importorder.service.AutoReorderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily scheduler ensuring low-stock active items are consolidated into per-supplier
 * DRAFT import orders every day (both at scheduled morning/evening cutoffs and periodic hourly catch-up).
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.auto-reorder.enabled", havingValue = "true", matchIfMissing = true)
public class AutoReorderScheduler {

    private final AutoReorderService autoReorderService;

    @Scheduled(cron = "${app.auto-reorder.cron:0 0 8,21 * * *}")
    public void runDailyCutoffAutoReorder() {
        runSafe("daily-cron");
    }

    @Scheduled(
            initialDelayString = "${app.auto-reorder.startup-delay-ms:20000}",
            fixedDelayString = "${app.auto-reorder.poll-interval-ms:3600000}"
    )
    public void runPeriodicCatchUpAutoReorder() {
        runSafe("periodic-catchup");
    }

    private void runSafe(String triggerSource) {
        try {
            var result = autoReorderService.executeAutoReorderForAll(true);
            if (result != null && result.getTriggeredProductsCount() > 0) {
                log.info("Auto-reorder ({}) created {} and updated {} draft import orders for {} low-stock products.",
                        triggerSource, result.getCreatedOrdersCount(), result.getUpdatedOrdersCount(), result.getTriggeredProductsCount());
            }
        } catch (Exception e) {
            log.error("Auto-reorder ({}) failed: {}", triggerSource, e.getMessage(), e);
        }
    }
}
