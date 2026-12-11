package com.bank.payments.assistant.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// accountType: one of the customer's accounts (SAVINGS, CURRENT or SALARY), or left out for all accounts
public record AskRequest(
        @NotBlank(message = "Question is required")
        @Size(max = 500, message = "Question can be at most 500 characters") String question,
        @Pattern(regexp = "(?i)SAVINGS|CURRENT|SALARY", message = "Account type must be SAVINGS, CURRENT or SALARY")
        String accountType
) {
}
