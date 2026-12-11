package com.bank.payments.assistant.data;

import java.math.BigDecimal;

// No account number at all: a customer has at most one account of each type, so the type names it
public record AccountView(String accountType, BigDecimal balance) {
}
