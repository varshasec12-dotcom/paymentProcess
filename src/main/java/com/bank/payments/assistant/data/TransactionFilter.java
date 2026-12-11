package com.bank.payments.assistant.data;

import java.math.BigDecimal;
import java.time.LocalDate;

// Every field is optional (null = any). Dates are inclusive. accountType is SAVINGS, CURRENT or SALARY;
// type is a transaction type name; payee is a label from this question, like "Payee 2".
public record TransactionFilter(
        String accountType,
        LocalDate fromDate,
        LocalDate toDate,
        String type,
        BigDecimal amount,
        String payee
) {
}
