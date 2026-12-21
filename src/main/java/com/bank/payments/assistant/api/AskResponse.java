package com.bank.payments.assistant.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

// confirmAccountDigits is left out of the JSON unless the answer is a question back to the customer
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AskResponse(
        String answer,
        @Schema(description = "Present when the answer asks \"Do you mean the account ending ••5173?\": the digits "
                + "being asked about. Send the same question again with them in accountDigits (yes) or "
                + "notAccountDigits (no).")
        List<String> confirmAccountDigits
) {
}
