package com.bank.payments.assistant.data;

import java.math.BigDecimal;
import java.time.LocalDate;

// Every field is optional (null = any). Dates are inclusive; type is a transaction type name.
public record TransactionFilter(
        String accountLast4,
        LocalDate fromDate,
        LocalDate toDate,
        String type,
        BigDecimal amount
) {
}
