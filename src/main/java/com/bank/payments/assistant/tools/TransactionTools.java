package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.AssistantDataService;
import com.bank.payments.assistant.data.PayeeTotalsView;
import com.bank.payments.assistant.data.TransactionFilter;
import com.bank.payments.assistant.data.TransactionView;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class TransactionTools {

    private static final int MAX_RANGE_DAYS = 92;
    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;
    private static final int MAX_FOUND = 10;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final AssistantDataService data;

    public TransactionTools(AssistantDataService data) {
        this.data = data;
    }

    @Tool(description = "List the customer's transactions between two dates, newest first. Other parties are "
            + "shown as Payee 1, Payee 2, ... For totals use getSpendingSummary instead of adding these up.")
    public String getTransactions(
            @ToolParam(required = false, description = "First day, like 2026-01-01; omit both dates for this month")
            String fromDate,
            @ToolParam(required = false, description = "Last day, like 2026-01-31, at most 92 days after fromDate")
            String toDate,
            @ToolParam(required = false, description = "SAVINGS, CURRENT or SALARY; omit for all accounts")
            String accountType,
            @ToolParam(required = false, description = "DEPOSIT, WITHDRAW or TRANSFER; omit for all") String type,
            @ToolParam(required = false, description = "How many to return, 1 to 50, default 20") Integer limit,
            ToolContext context) {
        return ToolSupport.run("getTransactions", () -> {
            ToolSupport.Period period = ToolSupport.period(fromDate, toDate, MAX_RANGE_DAYS);
            int max = limit == null ? DEFAULT_LIMIT : limit;
            ToolSupport.require(max >= 1 && max <= MAX_LIMIT, "limit must be between 1 and " + MAX_LIMIT + ".");
            return list(data.getTransactions(ToolSupport.customerId(context), new TransactionFilter(
                    ToolSupport.accountType(accountType), period.from(), period.to(), ToolSupport.type(type), null,
                    null), ToolSupport.payeeLabels(context)), max);
        });
    }

    @Tool(description = "Find specific transactions by day, exact amount and/or payee, with their status")
    public String findTransactions(
            @ToolParam(required = false, description = "The day, like 2026-01-31") String onDate,
            @ToolParam(required = false, description = "The exact amount, like 250.50") String amount,
            @ToolParam(required = false, description = "SAVINGS, CURRENT or SALARY; omit for all accounts")
            String accountType,
            @ToolParam(required = false, description = "A payee label from an earlier tool result, like Payee 2")
            String payee,
            ToolContext context) {
        return ToolSupport.run("findTransactions", () -> {
            LocalDate day = ToolSupport.date("onDate", onDate);
            List<TransactionView> found = data.getTransactions(ToolSupport.customerId(context),
                    new TransactionFilter(ToolSupport.accountType(accountType), day, day, null,
                            ToolSupport.amount(amount), ToolSupport.payee(payee)),
                    ToolSupport.payeeLabels(context));
            return list(found, MAX_FOUND) + explanation(found.stream().limit(MAX_FOUND).toList());
        });
    }

    @Tool(description = "Total money from and to one payee between two dates, across all accounts, with the "
            + "number of transactions behind each total. Successful transactions only. Use this instead of "
            + "adding up findTransactions results, which shows at most 10.")
    public String getPayeeTotals(
            @ToolParam(description = "A payee label from an earlier tool result or the question, like Payee 1")
            String payee,
            @ToolParam(required = false, description = "First day, like 2026-01-01; omit both dates for this month")
            String fromDate,
            @ToolParam(required = false, description = "Last day, like 2026-12-31, at most 366 days after fromDate")
            String toDate,
            ToolContext context) {
        return ToolSupport.run("getPayeeTotals", () -> {
            String label = ToolSupport.payee(payee);
            ToolSupport.require(label != null, "payee is required, like Payee 1.");
            ToolSupport.Period period = ToolSupport.period(fromDate, toDate, SpendingTools.MAX_RANGE_DAYS);
            PayeeTotalsView totals = data.getPayeeTotals(ToolSupport.customerId(context), label, period.from(),
                    period.to(), ToolSupport.payeeLabels(context));
            return "From " + label + ": money in " + ToolSupport.money(totals.moneyIn()) + count(totals.countIn())
                    + " | to " + label + ": money out " + ToolSupport.money(totals.moneyOut())
                    + count(totals.countOut());
        });
    }

    // " (25 transactions)", " (1 transaction)"
    private static String count(long n) {
        return " (" + n + (n == 1 ? " transaction)" : " transactions)");
    }

    private static String list(List<TransactionView> transactions, int max) {
        if (transactions.isEmpty()) {
            return "No matching transactions.";
        }
        String lines = transactions.stream().limit(max).map(TransactionTools::line).collect(Collectors.joining("\n"));
        return transactions.size() > max
                ? lines + "\nOnly the newest " + max + " of " + transactions.size() + " are shown."
                : lines;
    }

    // e.g. "2026-12-09 10:15 | Savings account | TRANSFER | money out INR 2500.00 | to Payee 1 | SUCCESS"
    static String line(TransactionView t) {
        boolean out = "DEBIT".equals(t.direction());
        String counterparty = t.counterpartyLabel() == null ? ""
                : (out ? " | to " : " | from ") + t.counterpartyLabel();
        return t.time().format(TIME) + " | " + ToolSupport.account(t.accountType()) + " | " + t.type() + " | "
                + (out ? "money out " : "money in ") + ToolSupport.money(t.amount()) + counterparty
                + " | " + t.status();
    }

    private static String explanation(List<TransactionView> transactions) {
        String text = "";
        if (transactions.stream().anyMatch(t -> "FAILED".equals(t.status()))) {
            text += "\nFAILED means the transaction did not complete.";
        }
        if (transactions.stream().anyMatch(t -> "PENDING".equals(t.status()))) {
            text += "\nPENDING means the transaction has not completed yet.";
        }
        return text;
    }
}
