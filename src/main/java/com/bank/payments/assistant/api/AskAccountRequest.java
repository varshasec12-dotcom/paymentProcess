package com.bank.payments.assistant.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

// For the older POST /api/transactions/ask. accountDigits / notAccountDigits work as in AskRequest.
public record AskAccountRequest(
        @NotBlank(message = "Account number is required") String accountNumber,
        @NotBlank(message = "Question is required")
        @Size(max = 500, message = "Question can be at most 500 characters") String question,
        @Schema(description = "Digits from confirmAccountDigits that the customer said are an account")
        @Size(max = 10, message = "At most 10 account digit groups")
        List<@Pattern(regexp = "\\d{4}", message = "Account digits must be 4 digits") String> accountDigits,
        @Schema(description = "Digits from confirmAccountDigits that the customer said are not an account")
        @Size(max = 10, message = "At most 10 account digit groups")
        List<@Pattern(regexp = "\\d{4}", message = "Account digits must be 4 digits") String> notAccountDigits
) {
}
