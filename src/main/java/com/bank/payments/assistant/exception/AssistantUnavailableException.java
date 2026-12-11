package com.bank.payments.assistant.exception;

// Answered with 503
public class AssistantUnavailableException extends RuntimeException {

    public AssistantUnavailableException(String message) {
        super(message);
    }

    public AssistantUnavailableException(Throwable cause) {
        super("The assistant is not available right now. Please try again later.", cause);
    }
}
