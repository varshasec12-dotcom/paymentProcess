package com.bank.payments.assistant.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// For the older POST /api/transactions/ask
public record AskAccountRequest(
        @NotBlank(message = "Account number is required") String accountNumber,
        @NotBlank(message = "Question is required")
        @Size(max = 500, message = "Question can be at most 500 characters") String question
) {
}
