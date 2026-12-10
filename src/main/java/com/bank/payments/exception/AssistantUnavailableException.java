package com.bank.payments.exception;

public class AssistantUnavailableException extends RuntimeException {

    public AssistantUnavailableException(Throwable cause) {
        super("The assistant is not available right now. Please try again later.", cause);
    }
}
