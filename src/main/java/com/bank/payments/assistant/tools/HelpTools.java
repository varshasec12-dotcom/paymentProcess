package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.help.HelpSearch;
import com.bank.payments.assistant.help.HelpSection;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

@Component
public class HelpTools {

    private static final int MAX_SECTIONS = 3;

    private final HelpSearch helpSearch;

    public HelpTools(HelpSearch helpSearch) {
        this.helpSearch = helpSearch;
    }

    @Tool(description = "Search the PayFlow help for how the app works: transfers, deposits and withdrawals, "
            + "the daily limit, opening accounts, registering, logging in and lockout, changing email or phone, "
            + "the cooling period and allowed email domains")
    public String searchHelp(@ToolParam(description = "A few keywords, like 'daily transfer limit'") String topic) {
        return ToolSupport.run("searchHelp", () -> {
            ToolSupport.require(topic != null && !topic.isBlank(), "topic is required.");
            List<HelpSection> sections = helpSearch.search(topic, MAX_SECTIONS);
            return sections.isEmpty() ? "No help found on that topic."
                    : sections.stream().map(s -> s.title() + ": " + s.text()).collect(Collectors.joining("\n\n"));
        });
    }
}
