package com.creator.RetailFlow.demo.dto;

import java.time.LocalDateTime;

public record DemoResetResult(
        String message,
        int products,
        int sales,
        int returns,
        int discounts,
        long durationMs,
        LocalDateTime resetAt
) {
}
