package com.bank.payments.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// What an account may still send out. coolingPeriodUntil is null when no cooling period is active;
// while one is, no single payment may be above coolingPeriodLimit.
public record TransferLimits(
        BigDecimal dailyLimit,
        BigDecimal sentToday,
        BigDecimal remainingToday,
        LocalDateTime coolingPeriodUntil,
        BigDecimal coolingPeriodLimit
) {
}
