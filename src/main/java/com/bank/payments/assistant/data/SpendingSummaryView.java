package com.bank.payments.assistant.data;

import java.math.BigDecimal;
import java.util.Map;

// Totals for one account, successful transactions only. largest is null if there were none.
// moneyIn and moneyOut include transfers between the customer's own accounts; ownTransfersIn and
// ownTransfersOut are that part of them, so it can be shown on its own (it isn't income or spending).
public record SpendingSummaryView(
        String accountType,
        BigDecimal moneyIn,
        BigDecimal moneyOut,
        BigDecimal ownTransfersIn,
        BigDecimal ownTransfersOut,
        Map<String, Long> countByType,
        TransactionView largest
) {
}
