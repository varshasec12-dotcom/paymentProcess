package com.bank.payments.assistant.data;

import java.time.LocalDateTime;
import java.util.List;

// coolingPeriodUntil is null when no cooling period is active
public record SecurityActivityView(
        List<SecurityEventView> contactChanges,
        List<PendingChangeView> pendingChanges,
        LocalDateTime coolingPeriodUntil
) {
}
