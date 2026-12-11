package com.bank.payments.assistant.service;

import com.bank.payments.assistant.exception.AssistantUnavailableException;
import com.bank.payments.assistant.tools.AccountTools;
import com.bank.payments.assistant.tools.LimitTools;
import com.bank.payments.assistant.tools.SpendingTools;
import com.bank.payments.assistant.tools.TransactionTools;
import com.bank.payments.exception.AccountNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.stereotype.Service;

import java.util.Map;

// Answers one question: checks the limits, then lets the model look up what it needs through the
// read-only tools. Never logs the question, what the tools returned or the answer.
@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    private final ChatClient chatClient;
    private final AssistantRateLimiter rateLimiter;
    private final AccountTools accountTools;
    private final TransactionTools transactionTools;
    private final SpendingTools spendingTools;
    private final LimitTools limitTools;

    public AssistantService(ChatClient assistantChatClient, AssistantRateLimiter rateLimiter,
                            AccountTools accountTools, TransactionTools transactionTools,
                            SpendingTools spendingTools, LimitTools limitTools) {
        this.chatClient = assistantChatClient;
        this.rateLimiter = rateLimiter;
        this.accountTools = accountTools;
        this.transactionTools = transactionTools;
        this.spendingTools = spendingTools;
        this.limitTools = limitTools;
    }

    // About all of the customer's accounts
    public String ask(Long customerId, String question) {
        rateLimiter.acquire(customerId);
        long start = System.nanoTime();
        try {
            String answer = chatClient.prompt()
                    .system(SystemPrompt.forToday())
                    .user(question)
                    .tools(accountTools, transactionTools, spendingTools, limitTools)
                    .toolContext(Map.of(AccountTools.CUSTOMER_ID, customerId))
                    .call()
                    .content();
            if (answer == null || answer.isBlank()) {
                throw new IllegalStateException("The model returned no text");
            }
            log.info("Assistant question answered: customerId={}, questionLength={}, ms={}",
                    customerId, question.length(), (System.nanoTime() - start) / 1_000_000);
            return answer;
        } catch (RuntimeException e) {
            log.warn("Assistant call failed: customerId={}, {}", customerId, describe(e));
            throw new AssistantUnavailableException(e);
        }
    }

    // About one account, which must be the customer's own
    public String askAboutAccount(Long customerId, String accountNumber, String question) {
        if (!accountTools.isOwnAccount(customerId, accountNumber)) {
            throw new AccountNotFoundException("Account not found.");
        }
        String last4 = accountNumber.substring(Math.max(0, accountNumber.length() - 4));
        return ask(customerId, "About my account ending in " + last4 + ": " + question);
    }

    // The AI service's own error (e.g. a wrong key or model name) is needed to fix it. Other messages
    // could contain the question or customer data, so only their type is logged.
    private static String describe(RuntimeException e) {
        return e instanceof NonTransientAiException || e instanceof TransientAiException
                ? e.toString()
                : e.getClass().getName();
    }
}
