package com.bank.payments.controller;

import com.bank.payments.dto.TransactionResponse;
import com.bank.payments.model.Transaction;
import com.bank.payments.security.CustomerPrincipal;
import com.bank.payments.service.AccountService;
import com.bank.payments.service.TransactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "Transactions", description = "Transaction history")
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService transactionService;
    private final AccountService accountService;

    public TransactionController(TransactionService transactionService, AccountService accountService) {
        this.transactionService = transactionService;
        this.accountService = accountService;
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
