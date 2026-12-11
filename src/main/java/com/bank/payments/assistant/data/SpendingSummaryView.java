package com.bank.payments.assistant.data;

import java.math.BigDecimal;
import java.util.Map;

// Totals for one account, successful transactions only. largest is null if there were none.
public record SpendingSummaryView(
        String accountType,
        String maskedNumber,
        BigDecimal moneyIn,
        BigDecimal moneyOut,
        Map<String, Long> countByType,
        TransactionView largest
) {
}
