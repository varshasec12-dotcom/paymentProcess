package com.bank.payments.assistant.data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// coolingPeriodUntil is null when no cooling period is active
public record LimitsView(
        String accountType,
        String maskedNumber,
        BigDecimal dailyLimit,
        BigDecimal sentToday,
        BigDecimal remainingToday,
        LocalDateTime coolingPeriodUntil,
        BigDecimal coolingPeriodLimit
) {
}
