package com.bank.payments.assistant.api;

import com.bank.payments.assistant.service.AssistantAnswer;
import com.bank.payments.assistant.service.AssistantService;
import com.bank.payments.security.CustomerPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

// Everyone, including bank staff, can only ask about their own accounts
@RestController
@Tag(name = "Assistant", description = "Ask PayFlow: plain-language questions about your own accounts")
@ApiResponse(responseCode = "200", description = "The answer")
@ApiResponse(responseCode = "400", description = "Invalid question")
@ApiResponse(responseCode = "401", description = "Not logged in")
@ApiResponse(responseCode = "403", description = "Missing or invalid CSRF token")
@ApiResponse(responseCode = "429", description = "Too many questions in the last hour")
@ApiResponse(responseCode = "503", description = "The assistant is unavailable or busy")
public class AssistantController {

    private final AssistantService assistantService;

    public AssistantController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    @Operation(summary = "Ask a question about your accounts",
            description = "Balances, transactions, spending, transfer limits, security activity and app help. "
                    + "Set accountType (SAVINGS, CURRENT or SALARY) to ask about that account only; leave it out "
                    + "for all accounts. Written by AI and can be wrong. No account numbers are sent to the AI "
                    + "service: your accounts are named by type and other parties as Payee 1, Payee 2, ...; the "
                    + "answer shows them as the masked numbers you see on the dashboard. If 4 digits in the "
                    + "question end one of your accounts or payees but could also be something else, the AI is "
                    + "not asked yet: the answer is \"Do you mean the account ending ••5173?\" and "
                    + "confirmAccountDigits lists the digits. Send the question again with them in accountDigits "
                    + "(yes) or notAccountDigits (no).")
    @ApiResponse(responseCode = "404", description = "You don't have an account of that type")
    @PostMapping("/api/assistant/ask")
    public AskResponse ask(@AuthenticationPrincipal CustomerPrincipal principal,
                           @Valid @RequestBody AskRequest request) {
        return response(assistantService.ask(principal.getCustomerId(), request.question(),
                request.accountType(), digits(request.accountDigits()), digits(request.notAccountDigits())));
    }

    @Operation(summary = "Ask a question about one account", deprecated = true,
            description = "Deprecated: use POST /api/assistant/ask. Your own accounts only. The account number "
                    + "is not sent to the AI service, only the account's type.")
    @ApiResponse(responseCode = "404", description = "Not one of your accounts")
    @PostMapping("/api/transactions/ask")
    public AskResponse askAboutAccount(@AuthenticationPrincipal CustomerPrincipal principal,
                                       @Valid @RequestBody AskAccountRequest request) {
        return response(assistantService.askAboutAccount(principal.getCustomerId(), request.accountNumber(),
                request.question(), digits(request.accountDigits()), digits(request.notAccountDigits())));
    }

    private static AskResponse response(AssistantAnswer answer) {
        return new AskResponse(answer.text(), answer.confirmAccountDigits());
    }

    private static Set<String> digits(List<String> digits) {
        return digits == null ? Set.of() : Set.copyOf(digits);
    }
}
