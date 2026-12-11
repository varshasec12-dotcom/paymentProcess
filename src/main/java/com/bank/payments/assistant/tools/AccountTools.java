package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.AccountView;
import com.bank.payments.assistant.data.AssistantDataService;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class AccountTools {

    // Key of the logged-in customer's id in the ToolContext
    public static final String CUSTOMER_ID = "customerId";

    private final AssistantDataService data;

    public AccountTools(AssistantDataService data) {
        this.data = data;
    }

    @Tool(description = "List the customer's accounts with type, last 4 digits and balance, and the total balance")
    public String getAccountsOverview(ToolContext context) {
        return ToolSupport.run("getAccountsOverview", () -> {
            List<AccountView> accounts = data.getAccounts(ToolSupport.customerId(context));
            if (accounts.isEmpty()) {
                return "The customer has no accounts.";
            }
            BigDecimal total = accounts.stream().map(AccountView::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
            return accounts.stream()
                    .map(a -> a.accountType() + " " + a.maskedNumber() + ": balance " + ToolSupport.money(a.balance()))
                    .collect(Collectors.joining("\n", "", "\nTotal balance: " + ToolSupport.money(total)));
        });
    }

    // Not a tool: lets the service check an account before a question about it is asked
    public boolean isOwnAccount(Long customerId, String accountNumber) {
        return data.isOwnAccount(customerId, accountNumber);
    }
}
