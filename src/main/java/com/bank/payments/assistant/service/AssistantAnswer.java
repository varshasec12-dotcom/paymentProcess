package com.bank.payments.assistant.service;

import java.util.List;

// What the customer gets back. Usually just the text. When digits in the question could be an account
// number or something else, the text asks "Do you mean the account ending ••5173?" and
// confirmAccountDigits lists the digits being asked about, so the page can show Yes and No. The model
// is not asked until the customer answers.
public record AssistantAnswer(String text, List<String> confirmAccountDigits) {

    static AssistantAnswer of(String text) {
        return new AssistantAnswer(text, List.of());
    }

    static AssistantAnswer confirm(List<String> digits) {
        List<String> masked = digits.stream().map(d -> "••" + d).toList();
        String accounts = masked.size() == 1
                ? "the account ending " + masked.get(0)
                : "the accounts ending " + String.join(", ", masked.subList(0, masked.size() - 1))
                        + " and " + masked.get(masked.size() - 1);
        return new AssistantAnswer("Do you mean " + accounts + "?", List.copyOf(digits));
    }
}
