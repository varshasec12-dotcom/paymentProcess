package com.bank.payments.assistant.data;

import java.math.BigDecimal;

// Totals with one payee across all the customer's accounts, successful transactions only.
// moneyIn came from the payee, moneyOut went to them; the counts are the transactions behind each total.
public record PayeeTotalsView(
        BigDecimal moneyIn,
        long countIn,
        BigDecimal moneyOut,
        long countOut
) {
}
