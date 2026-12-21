package com.bank.payments.assistant.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

// accountType: one of the customer's accounts (SAVINGS, CURRENT or SALARY), or left out for all accounts.
// accountDigits / notAccountDigits: the customer's answer when a previous response asked
// "Do you mean the account ending ••5173?" (Yes -> accountDigits, No -> notAccountDigits).
public record AskRequest(
        @NotBlank(message = "Question is required")
        @Size(max = 500, message = "Question can be at most 500 characters") String question,
        @Pattern(regexp = "(?i)SAVINGS|CURRENT|SALARY", message = "Account type must be SAVINGS, CURRENT or SALARY")
        String accountType,
        @Schema(description = "Digits from confirmAccountDigits that the customer said are an account")
        @Size(max = 10, message = "At most 10 account digit groups")
        List<@Pattern(regexp = "\\d{4}", message = "Account digits must be 4 digits") String> accountDigits,
        @Schema(description = "Digits from confirmAccountDigits that the customer said are not an account")
        @Size(max = 10, message = "At most 10 account digit groups")
        List<@Pattern(regexp = "\\d{4}", message = "Account digits must be 4 digits") String> notAccountDigits
) {
}
