package com.bank.payments.assistant.data;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// "Payee 1", "Payee 2", ... for the other parties in one question, numbered in order of first appearance.
// Created by AssistantService for each question and passed to the tools in the ToolContext, which is never
// sent to the model. The account numbers behind the labels stay here, on the server. Labels mean nothing
// outside their question: the same payee may get another number next time, so nothing can be linked.
public final class PayeeLabels {

    private static final Pattern LABEL = Pattern.compile("\\bPayee (\\d{1,4})\\b");
    private static final Pattern LABEL_INPUT = Pattern.compile("(?i)\\s*payee\\s*(\\d{1,4})\\s*");

    private final Map<String, String> labelByAccount = new LinkedHashMap<>();
    private final Map<String, String> accountByLabel = new HashMap<>();

    // The label for another party's account, adding one if this question hasn't seen it yet
    synchronized String labelFor(String accountNumber) {
        return labelByAccount.computeIfAbsent(accountNumber, number -> {
            String label = "Payee " + (labelByAccount.size() + 1);
            accountByLabel.put(label, number);
            return label;
        });
    }

    // Accepts "Payee 2", "payee 2" or "payee2"
    synchronized Optional<String> accountNumberFor(String label) {
        Matcher matcher = LABEL_INPUT.matcher(label == null ? "" : label);
        return matcher.matches()
                ? Optional.ofNullable(accountByLabel.get("Payee " + Integer.parseInt(matcher.group(1))))
                : Optional.empty();
    }

    // For the customer, after the model has answered: "Payee 1" becomes "account ••7788", the masked
    // number the dashboard already shows. Labels this question didn't create are left as they are.
    public synchronized String detokenize(String answer) {
        Matcher matcher = LABEL.matcher(answer);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String number = accountByLabel.get("Payee " + Integer.parseInt(matcher.group(1)));
            String replacement = number == null ? matcher.group() : "account ••" + last4(number);
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        return matcher.appendTail(result).toString();
    }

    private static String last4(String accountNumber) {
        return accountNumber.substring(Math.max(0, accountNumber.length() - 4));
    }

    // Never shows the account numbers, in case this object ends up in a log
    @Override
    public synchronized String toString() {
        return "PayeeLabels[" + labelByAccount.size() + " labels]";
    }
}
