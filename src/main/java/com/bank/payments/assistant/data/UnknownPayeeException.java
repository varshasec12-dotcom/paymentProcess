package com.bank.payments.assistant.data;

// A payee label that this question didn't create
public class UnknownPayeeException extends RuntimeException {

    public UnknownPayeeException() {
        super("There is no such payee in this question. Use a label from an earlier tool result, like Payee 1.");
    }
}
