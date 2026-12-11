package com.bank.payments.assistant.data;

import java.util.Locale;

// The customer has no account of this type. Says nothing about other customers' accounts.
public class UnknownAccountException extends RuntimeException {

    public UnknownAccountException(String accountType) {
        super("You don't have a " + accountType.toLowerCase(Locale.ROOT) + " account");
    }
}
