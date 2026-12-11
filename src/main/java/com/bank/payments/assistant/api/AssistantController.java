package com.bank.payments.assistant.api;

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
            description = "Balances, transactions, spending and transfer limits across all of your accounts. "
                    + "Written by AI and can be wrong. Account numbers are masked before they reach the AI service.")
    @PostMapping("/api/assistant/ask")
    public AskResponse ask(@AuthenticationPrincipal CustomerPrincipal principal,
                           @Valid @RequestBody AskRequest request) {
        return new AskResponse(assistantService.ask(principal.getCustomerId(), request.question()));
    }

    @Operation(summary = "Ask a question about one account", deprecated = true,
            description = "Deprecated: use POST /api/assistant/ask. Your own accounts only.")
    @ApiResponse(responseCode = "404", description = "Not one of your accounts")
    @PostMapping("/api/transactions/ask")
    public AskResponse askAboutAccount(@AuthenticationPrincipal CustomerPrincipal principal,
                                       @Valid @RequestBody AskAccountRequest request) {
        return new AskResponse(assistantService.askAboutAccount(
                principal.getCustomerId(), request.accountNumber(), request.question()));
    }
}
