package com.bank.payments.assistant.data;

import java.math.BigDecimal;

public record AccountView(String accountType, String maskedNumber, BigDecimal balance) {
}
