package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.AssistantDataService;
import com.bank.payments.assistant.data.LimitsView;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class LimitTools {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final AssistantDataService data;

    public LimitTools(AssistantDataService data) {
        this.data = data;
    }

    @Tool(description = "Per account: the daily transfer limit, how much was transferred today and how much is left, "
            + "and whether a cooling period after a contact change limits payments")
    public String getTransferLimits(ToolContext context) {
        return ToolSupport.run("getTransferLimits", () -> {
            List<LimitsView> limits = data.getTransferLimits(ToolSupport.customerId(context));
            return limits.isEmpty() ? "The customer has no accounts."
                    : limits.stream().map(LimitTools::text).collect(Collectors.joining("\n"));
        });
    }

    private static String text(LimitsView l) {
        return l.accountType() + " " + l.maskedNumber()
                + ": daily transfer limit " + ToolSupport.money(l.dailyLimit())
                + ", transferred today " + ToolSupport.money(l.sentToday())
                + ", remaining today " + ToolSupport.money(l.remainingToday())
                + (l.coolingPeriodUntil() == null ? ", no cooling period"
                : ", cooling period until " + l.coolingPeriodUntil().format(TIME)
                + ": each withdrawal or transfer is limited to " + ToolSupport.money(l.coolingPeriodLimit()));
    }
}
