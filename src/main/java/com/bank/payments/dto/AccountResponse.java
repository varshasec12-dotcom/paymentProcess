package com.bank.payments.dto;

import com.bank.payments.model.Account;

import java.math.BigDecimal;

// What the API shows about an account. Never includes the owner's profile.
public record AccountResponse(String accountNumber, String accountType, BigDecimal balance) {

    public static AccountResponse from(Account account) {
        return new AccountResponse(account.getAccountNumber(), account.getAccountType(), account.getBalance());
    }
}
