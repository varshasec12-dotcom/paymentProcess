package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.AssistantDataService;
import com.bank.payments.assistant.data.SecurityActivityView;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.stream.Collectors;

@Component
public class SecurityActivityTools {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final AssistantDataService data;

    public SecurityActivityTools(AssistantDataService data) {
        this.data = data;
    }

    @Tool(description = "The customer's email and phone number changes in the last 12 months (type and date only), "
            + "any change waiting for its one-time password, and whether a cooling period is active")
    public String getSecurityActivity(ToolContext context) {
        return ToolSupport.run("getSecurityActivity", () -> {
            SecurityActivityView activity = data.getSecurityActivity(ToolSupport.customerId(context));
            String changes = activity.contactChanges().isEmpty()
                    ? "No email or phone number changes in the last 12 months."
                    : activity.contactChanges().stream()
                    .map(e -> e.action() + " on " + e.date())
                    .collect(Collectors.joining(", ", "Changes in the last 12 months: ", "."));
            String pending = activity.pendingChanges().isEmpty()
                    ? "No change is waiting to be confirmed."
                    : activity.pendingChanges().stream()
                    .map(p -> p.contactType() + " change, expires " + p.expiresAt().format(TIME))
                    .collect(Collectors.joining(", ", "Waiting to be confirmed: ", "."));
            String cooling = activity.coolingPeriodUntil() == null
                    ? "No cooling period is active."
                    : "A cooling period is active until " + activity.coolingPeriodUntil().format(TIME) + ".";
            return changes + "\n" + pending + "\n" + cooling;
        });
    }
}
