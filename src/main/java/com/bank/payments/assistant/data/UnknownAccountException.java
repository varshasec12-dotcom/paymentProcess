package com.bank.payments.assistant.data;

// Same message whether the account doesn't exist or belongs to someone else
public class UnknownAccountException extends RuntimeException {

    public UnknownAccountException(String accountLast4) {
        super("No account ending in " + accountLast4);
    }
}
