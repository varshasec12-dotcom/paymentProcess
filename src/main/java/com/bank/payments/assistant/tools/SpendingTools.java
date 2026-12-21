package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.AssistantDataService;
import com.bank.payments.assistant.data.PayeeLabels;
import com.bank.payments.assistant.data.SpendingSummaryView;
import com.bank.payments.assistant.data.TransactionFilter;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class SpendingTools {

    // Totals, not rows, so a longer range than getTransactions. Also used by getPayeeTotals.
    static final int MAX_RANGE_DAYS = 366;

    private final AssistantDataService data;

    public SpendingTools(AssistantDataService data) {
        this.data = data;
    }

    @Tool(description = "Money in, money out, number of transactions by type and the largest transaction "
            + "per account between two dates. Successful transactions only. Money in and out include transfers "
            + "between the customer's own accounts, which are also shown on a separate line.")
    public String getSpendingSummary(
            @ToolParam(required = false, description = "First day, like 2026-01-01; omit both dates for this month")
            String fromDate,
            @ToolParam(required = false, description = "Last day, like 2026-01-31, at most 366 days after fromDate")
            String toDate,
            @ToolParam(required = false, description = "SAVINGS, CURRENT or SALARY; omit for all accounts")
            String accountType,
            ToolContext context) {
        return ToolSupport.run("getSpendingSummary", () -> {
            ToolSupport.Period period = ToolSupport.period(fromDate, toDate, MAX_RANGE_DAYS);
            List<SpendingSummaryView> summaries = data.getSpendingSummary(ToolSupport.customerId(context),
                    ToolSupport.accountType(accountType), period.from(), period.to(),
                    ToolSupport.payeeLabels(context));
            // The period first, so the model knows which dates it got when it left them out
            return summaries.isEmpty() ? "The customer has no accounts."
                    : summaries.stream().map(SpendingTools::text).collect(Collectors.joining("\n",
                            "From " + period.from() + " to " + period.to() + ":\n", ""));
        });
    }

    @Tool(description = "Compare money in and money out between two months, per account and in total. "
            + "Use this for questions like \"compare this month with last month\".")
    public String compareMonths(
            @ToolParam(required = false, description = "First month, like 2026-10; omit both months for last "
                    + "month and this month") String month1,
            @ToolParam(required = false, description = "Second month, like 2026-11") String month2,
            @ToolParam(required = false, description = "SAVINGS, CURRENT or SALARY; omit for all accounts")
            String accountType,
            ToolContext context) {
        return ToolSupport.run("compareMonths", () -> {
            boolean defaults = month1 == null && month2 == null;
            YearMonth first = defaults ? YearMonth.now().minusMonths(1) : month("month1", month1);
            YearMonth second = defaults ? YearMonth.now() : month("month2", month2);
            Long customerId = ToolSupport.customerId(context);
            PayeeLabels labels = ToolSupport.payeeLabels(context);
            String type = ToolSupport.accountType(accountType);
            List<SpendingSummaryView> a = data.getSpendingSummary(customerId, type,
                    first.atDay(1), first.atEndOfMonth(), labels);
            List<SpendingSummaryView> b = data.getSpendingSummary(customerId, type,
                    second.atDay(1), second.atEndOfMonth(), labels);
            if (a.isEmpty()) {
                return "The customer has no accounts.";
            }
            StringBuilder text = new StringBuilder();
            BigDecimal[] totals = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
            // Both lists hold the same accounts in the same order
            for (int i = 0; i < a.size(); i++) {
                SpendingSummaryView x = a.get(i);
                SpendingSummaryView y = b.get(i);
                text.append(ToolSupport.account(x.accountType())).append(": ")
                        .append(comparison(first, second, x.moneyIn(), x.moneyOut(), y.moneyIn(), y.moneyOut()))
                        .append('\n');
                totals[0] = totals[0].add(x.moneyIn());
                totals[1] = totals[1].add(x.moneyOut());
                totals[2] = totals[2].add(y.moneyIn());
                totals[3] = totals[3].add(y.moneyOut());
            }
            return text.append("All accounts: ")
                    .append(comparison(first, second, totals[0], totals[1], totals[2], totals[3])).toString();
        });
    }

    @Tool(description = "Transfers that repeat: to the same payee with similar amounts in at least 3 of the "
            + "last 6 months, such as rent or bills")
    public String getRecurringTransfers(ToolContext context) {
        return ToolSupport.run("getRecurringTransfers", () -> {
            LocalDate today = LocalDate.now();
            List<RecurringTransfers.Recurring> found = RecurringTransfers.find(data.getTransactions(
                    ToolSupport.customerId(context), new TransactionFilter(null,
                            YearMonth.from(today).minusMonths(5).atDay(1), today, "TRANSFER", null, null),
                    ToolSupport.payeeLabels(context)));
            return found.isEmpty() ? "No recurring transfers in the last 6 months."
                    : found.stream()
                    .map(r -> "To " + r.payee() + ": usually " + ToolSupport.money(r.usualAmount())
                            + ", in " + r.months() + " of the last 6 months, last on " + r.lastDate())
                    .collect(Collectors.joining("\n"));
        });
    }

    private static YearMonth month(String name, String value) {
        try {
            return YearMonth.parse(value == null ? "" : value.trim());
        } catch (DateTimeParseException e) {
            throw new ToolSupport.BadParameterException(name + " must be a month like 2026-01.");
        }
    }

    private static String comparison(YearMonth first, YearMonth second, BigDecimal in1, BigDecimal out1,
                                     BigDecimal in2, BigDecimal out2) {
        return first + " money in " + ToolSupport.money(in1) + ", money out " + ToolSupport.money(out1)
                + "; " + second + " money in " + ToolSupport.money(in2) + ", money out " + ToolSupport.money(out2)
                + "; change in " + signed(in2.subtract(in1)) + ", change out " + signed(out2.subtract(out1));
    }

    private static String signed(BigDecimal amount) {
        return (amount.signum() >= 0 ? "+" : "-") + ToolSupport.money(amount.abs());
    }

    // Two lines per account: the totals, then the part of them that moved between the customer's own
    // accounts, so "money received" can leave it out
    private static String text(SpendingSummaryView s) {
        String account = ToolSupport.account(s.accountType());
        return account
                + ": money in " + ToolSupport.money(s.moneyIn())
                + ", money out " + ToolSupport.money(s.moneyOut())
                + ", transactions " + s.countByType()
                + (s.largest() == null ? "" : ", largest: " + TransactionTools.line(s.largest()))
                + "\n" + account + ", of which between your own accounts: money in "
                + ToolSupport.money(s.ownTransfersIn()) + ", money out " + ToolSupport.money(s.ownTransfersOut());
    }
}
