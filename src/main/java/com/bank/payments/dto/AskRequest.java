package com.bank.payments.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AskRequest(
        @NotBlank(message = "Account number is required") String accountNumber,
        @NotBlank(message = "Question is required")
        @Size(max = 500, message = "Question can be at most 500 characters") String question
) {
}
