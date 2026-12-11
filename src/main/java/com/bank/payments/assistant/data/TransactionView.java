package com.bank.payments.assistant.data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// One transaction seen from one of the customer's own accounts. type, direction and status are enum
// names as text, so the assistant's tools don't depend on the banking model.
public record TransactionView(
        LocalDateTime time,
        String maskedAccount,
        String type,
        String direction,
        BigDecimal amount,
        String maskedCounterparty,
        String status
) {
}
