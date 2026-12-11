package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.AssistantDataService;
import com.bank.payments.assistant.data.SpendingSummaryView;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class SpendingTools {

    private static final int MAX_RANGE_DAYS = 366;

    private final AssistantDataService data;

    public SpendingTools(AssistantDataService data) {
        this.data = data;
    }

    @Tool(description = "Money in, money out, number of transactions by type and the largest transaction "
            + "per account between two dates. Successful transactions only.")
    public String getSpendingSummary(
            @ToolParam(description = "First day, like 2026-01-01") String fromDate,
            @ToolParam(description = "Last day, like 2026-01-31, at most 366 days after fromDate") String toDate,
            @ToolParam(required = false, description = "Last 4 digits of one account; omit for all") String accountLast4,
            ToolContext context) {
        return ToolSupport.run("getSpendingSummary", () -> {
            LocalDate from = ToolSupport.date("fromDate", fromDate);
            LocalDate to = ToolSupport.date("toDate", toDate);
            ToolSupport.checkRange(from, to, MAX_RANGE_DAYS);
            List<SpendingSummaryView> summaries = data.getSpendingSummary(ToolSupport.customerId(context),
                    ToolSupport.last4(accountLast4), from, to);
            return summaries.isEmpty() ? "The customer has no accounts."
                    : summaries.stream().map(SpendingTools::text).collect(Collectors.joining("\n"));
        });
    }

    private static String text(SpendingSummaryView s) {
        return s.accountType() + " " + s.maskedNumber()
                + ": money in " + ToolSupport.money(s.moneyIn())
                + ", money out " + ToolSupport.money(s.moneyOut())
                + ", transactions " + s.countByType()
                + (s.largest() == null ? "" : ", largest: " + TransactionTools.line(s.largest()));
    }
}
