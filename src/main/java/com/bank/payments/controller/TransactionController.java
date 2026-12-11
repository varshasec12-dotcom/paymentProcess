package com.bank.payments.controller;

import com.bank.payments.dto.AskRequest;
import com.bank.payments.dto.AskResponse;
import com.bank.payments.dto.TransactionResponse;
import com.bank.payments.model.Transaction;
import com.bank.payments.security.CustomerPrincipal;
import com.bank.payments.service.AccountService;
import com.bank.payments.service.TransactionAssistantService;
import com.bank.payments.service.TransactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "Transactions", description = "Transaction history and plain-language statement questions")
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService transactionService;
    private final AccountService accountService;
    private final TransactionAssistantService assistantService;

    public TransactionController(TransactionService transactionService, AccountService accountService,
                                 TransactionAssistantService assistantService) {
        this.transactionService = transactionService;
        this.accountService = accountService;
        this.assistantService = assistantService;
    }

    @Operation(summary = "Get an account's transactions", description = "Full history, for the customer's own account (or any account for bank staff).")
    @GetMapping("/account/{accountNumber}")
    public List<TransactionResponse> getTransactionsByAccount(@AuthenticationPrincipal CustomerPrincipal principal,
                                                              @PathVariable String accountNumber) {
        requireAccess(principal, accountNumber);
        return toResponses(transactionService.getTransactionsByAccount(accountNumber), accountNumber, principal);
    }

    @Operation(summary = "Get a mini statement", description = "The 5 most recent transactions.")
    @GetMapping("/account/{accountNumber}/mini-statement")
    public List<TransactionResponse> getMiniStatement(@AuthenticationPrincipal CustomerPrincipal principal,
                                                      @PathVariable String accountNumber) {
        requireAccess(principal, accountNumber);
        return toResponses(transactionService.getMiniStatement(accountNumber), accountNumber, principal);
    }

    // Plain-language question about one account's statement, answered by the AI assistant
    @Operation(summary = "Ask a question about a statement",
            description = "Answered by an AI model from the account's 50 most recent transactions, with other parties' "
                    + "account numbers masked. Customer's own accounts only (any account for bank staff). "
                    + "Returns 503 if the assistant is unavailable.")
    @PostMapping("/ask")
    public AskResponse ask(@AuthenticationPrincipal CustomerPrincipal principal,
                           @Valid @RequestBody AskRequest request) {
        requireAccess(principal, request.accountNumber());
        return new AskResponse(assistantService.ask(request.accountNumber(), request.question()));
    }

    // Customers only see statements for their own accounts; bank staff see any
    private void requireAccess(CustomerPrincipal principal, String accountNumber) {
        if (!principal.isAdmin()) {
            accountService.findOwnedAccount(accountNumber, principal.getCustomerId());
        }
    }

    private List<TransactionResponse> toResponses(List<Transaction> transactions, String accountNumber,
                                                  CustomerPrincipal principal) {
        return transactions.stream()
                .map(transaction -> TransactionResponse.from(transaction, accountNumber, principal.isAdmin()))
                .toList();
    }
}
