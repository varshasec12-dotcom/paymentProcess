package com.bank.payments.assistant.service;

import com.bank.payments.assistant.data.PayeeLabels;
import com.bank.payments.assistant.exception.AssistantUnavailableException;
import com.bank.payments.assistant.tools.AccountTools;
import com.bank.payments.assistant.tools.HelpTools;
import com.bank.payments.assistant.tools.LimitTools;
import com.bank.payments.assistant.tools.SecurityActivityTools;
import com.bank.payments.assistant.tools.SpendingTools;
import com.bank.payments.assistant.tools.TransactionTools;
import com.bank.payments.exception.AccountNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

// Answers one question: checks the limits, removes account digits from the question, lets the model
// look up what it needs through the read-only tools, then puts the payee labels back as masked numbers.
// The model never sees a digit of any account number. Never logs the question, tool results or answer.
@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    private final ChatClient chatClient;
    private final AssistantRateLimiter rateLimiter;
    private final AccountTools accountTools;
    // Everything the model may call. All read-only.
    private final Object[] tools;

    public AssistantService(ChatClient assistantChatClient, AssistantRateLimiter rateLimiter,
                            AccountTools accountTools, TransactionTools transactionTools,
                            SpendingTools spendingTools, LimitTools limitTools,
                            SecurityActivityTools securityActivityTools, HelpTools helpTools) {
        this.chatClient = assistantChatClient;
        this.rateLimiter = rateLimiter;
        this.accountTools = accountTools;
        this.tools = new Object[] {accountTools, transactionTools, spendingTools, limitTools,
                securityActivityTools, helpTools};
    }

    static final String WRONG_LENGTH_ANSWER =
            "Account numbers have 12 digits. Please check the number, or use its last 4 digits.";
    static final String NOT_ANSWERED = "Sorry, I couldn't work that out. Please try again or ask in another way.";
    // {"name": "getSpendingSummary", "parameters": {...}} (or "arguments")
    private static final Pattern TOOL_CALL_AS_TEXT =
            Pattern.compile("\\{\\s*\"name\"\\s*:\\s*\"\\w+\"\\s*,\\s*\"(?:parameters|arguments)\"\\s*:");

    // accountType: the account the customer chose on the page (SAVINGS, CURRENT or SALARY), or null for all.
    // confirmed / denied: 4-digit groups the customer said are / are not an account, after an earlier
    // answer asked "Do you mean the account ending ••5173?"
    public AssistantAnswer ask(Long customerId, String question, String accountType,
                               Set<String> confirmed, Set<String> denied) {
        String type = accountType == null ? null : accountType.toUpperCase(Locale.ROOT);
        if (type != null && !accountTools.hasAccountType(customerId, type)) {
            throw new AccountNotFoundException("You don't have a " + type.toLowerCase(Locale.ROOT) + " account.");
        }
        // The two checks below are answered here: the model is not called and the question doesn't count
        // against the limits. Only the reason is logged, never the question or the digits.
        // A mistyped account number
        if (accountTools.hasWrongLengthAccountNumber(question)) {
            logAnsweredHere(customerId, question, "wrongLengthAccountNumber");
            return AssistantAnswer.of(WRONG_LENGTH_ANSWER);
        }
        // Digits that end one of the customer's accounts or payees, with nothing saying whether they are one:
        // ask instead of guessing
        Set<String> answered = new HashSet<>(confirmed);
        answered.addAll(denied);
        List<String> unclear = accountTools.findUnclearAccountDigits(customerId, question, answered);
        if (!unclear.isEmpty()) {
            logAnsweredHere(customerId, question, "unclearAccountDigits");
            return AssistantAnswer.confirm(unclear);
        }
        rateLimiter.acquire(customerId);
        long start = System.nanoTime();
        try {
            // New labels for every question, so nothing can be linked across questions
            PayeeLabels labels = new PayeeLabels();
            String safeQuestion = accountTools.removeAccountDigits(customerId, question, labels, confirmed, denied);
            String answer = chatClient.prompt()
                    .system(SystemPrompt.forToday(type))
                    .user(safeQuestion)
                    .tools(tools)
                    // Stays on the server: Spring AI never sends the ToolContext to the model
                    .toolContext(Map.of(AccountTools.CUSTOMER_ID, customerId, AccountTools.PAYEE_LABELS, labels))
                    .call()
                    .content();
            if (answer == null || answer.isBlank()) {
                throw new IllegalStateException("The model returned no text");
            }
            // Small local models sometimes write a tool call as text instead of making it. That is not an
            // answer, so the customer gets a short message instead of the raw call.
            if (TOOL_CALL_AS_TEXT.matcher(answer).find()) {
                log.info("Assistant model wrote a tool call as text: customerId={}", customerId);
                return AssistantAnswer.of(NOT_ANSWERED);
            }
            log.info("Assistant question answered: customerId={}, questionLength={}, ms={}",
                    customerId, question.length(), (System.nanoTime() - start) / 1_000_000);
            return AssistantAnswer.of(labels.detokenize(answer));
        } catch (RuntimeException e) {
            log.warn("Assistant call failed: customerId={}, {}", customerId, describe(e));
            throw new AssistantUnavailableException(e);
        }
    }

    // For the older endpoint, which receives a full account number: it must be the customer's own, and
    // only its type is passed on
    public AssistantAnswer askAboutAccount(Long customerId, String accountNumber, String question,
                                           Set<String> confirmed, Set<String> denied) {
        String type = accountTools.getOwnAccountType(customerId, accountNumber)
                .orElseThrow(() -> new AccountNotFoundException("Account not found."));
        String name = type.substring(0, 1) + type.substring(1).toLowerCase(Locale.ROOT);
        return ask(customerId, "About my " + name + " account: " + question, null, confirmed, denied);
    }

    private static void logAnsweredHere(Long customerId, String question, String reason) {
        log.info("Assistant question answered without the model: customerId={}, questionLength={}, reason={}",
                customerId, question.length(), reason);
    }

    // The AI service's own error (e.g. a wrong key or model name) is needed to fix it. Other messages
    // could contain the question or customer data, so only their type is logged.
    private static String describe(RuntimeException e) {
        return e instanceof NonTransientAiException || e instanceof TransientAiException
                ? e.toString()
                : e.getClass().getName();
    }
}
