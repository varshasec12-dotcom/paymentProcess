package com.bank.payments.assistant.data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// One transaction seen from one of the customer's own accounts, which is named by its type.
// counterpartyLabel: "your Current account", "Payee 1" (see PayeeLabels) or null for cash.
// type, direction and status are enum names as text, so the tools don't depend on the banking model.
public record TransactionView(
        LocalDateTime time,
        String accountType,
        String type,
        String direction,
        BigDecimal amount,
        String counterpartyLabel,
        String status
) {
}
