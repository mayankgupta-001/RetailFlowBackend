package com.creator.RetailFlow.demo.dto;

import java.time.LocalDateTime;

/*
 * Counts of the rows removed by a manual demo reset. The reset clears
 * business data instead of seeding sample records, so the workspace is
 * left empty afterwards.
 */
public record DemoResetResult(
        String message,
        long products,
        long sales,
        long returns,
        long discounts,
        long users,
        long durationMs,
        LocalDateTime resetAt
) {
}
