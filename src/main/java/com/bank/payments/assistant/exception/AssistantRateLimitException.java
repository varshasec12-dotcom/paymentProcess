package com.bank.payments.assistant.exception;

// One customer asked too many questions. Answered with 429.
public class AssistantRateLimitException extends RuntimeException {

    public AssistantRateLimitException(String message) {
        super(message);
    }
}
