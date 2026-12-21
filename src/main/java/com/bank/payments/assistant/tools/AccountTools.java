package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.AccountView;
import com.bank.payments.assistant.data.AssistantDataService;
import com.bank.payments.assistant.data.PayeeLabels;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class AccountTools {

    // Keys in the ToolContext, which is never sent to the model
    public static final String CUSTOMER_ID = "customerId";
    public static final String PAYEE_LABELS = "payeeLabels";

    private final AssistantDataService data;

    public AccountTools(AssistantDataService data) {
        this.data = data;
    }

    @Tool(description = "List the customer's accounts by type with their balances, and the total balance")
    public String getAccountsOverview(ToolContext context) {
        return ToolSupport.run("getAccountsOverview", () -> {
            List<AccountView> accounts = data.getAccounts(ToolSupport.customerId(context));
            if (accounts.isEmpty()) {
                return "The customer has no accounts.";
            }
            BigDecimal total = accounts.stream().map(AccountView::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
            return accounts.stream()
                    .map(a -> ToolSupport.account(a.accountType()) + ": balance " + ToolSupport.money(a.balance()))
                    .collect(Collectors.joining("\n", "", "\nTotal balance: " + ToolSupport.money(total)));
        });
    }

    // The methods below are not tools; AssistantService uses them before asking the model.

    public boolean hasAccountType(Long customerId, String accountType) {
        return data.hasAccountType(customerId, accountType);
    }

    public Optional<String> getOwnAccountType(Long customerId, String accountNumber) {
        return data.getOwnAccountType(customerId, accountNumber);
    }

    public String removeAccountDigits(Long customerId, String question, PayeeLabels labels,
                                      Set<String> confirmed, Set<String> denied) {
        return data.removeAccountDigits(customerId, question, labels, confirmed, denied);
    }

    public boolean hasWrongLengthAccountNumber(String question) {
        return data.hasWrongLengthAccountNumber(question);
    }

    public List<String> findUnclearAccountDigits(Long customerId, String question, Set<String> answered) {
        return data.findUnclearAccountDigits(customerId, question, answered);
    }
}
