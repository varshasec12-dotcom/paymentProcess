package com.bank.payments.service;

import com.bank.payments.dto.TransactionResponse;
import com.bank.payments.exception.AssistantUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

// Answers a customer's plain-language question about one account's statement, e.g.
// "How much did I spend last week?". The model only sees text and returns text: it has no
// tools, so it can't read other data or move money. Counterparties are always masked here,
// even for bank staff, because the statement leaves our system.
@Service
public class TransactionAssistantService {

    private static final Logger log = LoggerFactory.getLogger(TransactionAssistantService.class);

    // Enough history for "this month" style questions while keeping each request small
    static final int MAX_TRANSACTIONS = 50;

    private static final String SYSTEM_PROMPT = """
            You are PayFlow's statement assistant. Answer the customer's question using only the
            statement provided. DEBIT means money left the account, CREDIT means money came in.
            Amounts are in INR. If the statement does not contain the answer, say so plainly; it holds
            at most the %d most recent transactions. Do not give financial advice and do not claim you
            can make payments or change anything. Answer in a few short sentences.
            """.formatted(MAX_TRANSACTIONS);

    private final ChatClient chatClient;
    private final TransactionService transactionService;

    public TransactionAssistantService(ChatClient.Builder chatClientBuilder, TransactionService transactionService) {
        this.chatClient = chatClientBuilder.defaultSystem(SYSTEM_PROMPT).build();
        this.transactionService = transactionService;
    }

    // The caller must already have checked that the customer may see this account
    public String ask(String accountNumber, String question) {
        String statement = statementText(accountNumber);
        try {
            return chatClient.prompt()
                    .user(u -> u.text("""
                            Today's date: {today}
                            Statement (newest first):
                            {statement}

                            Question: {question}""")
                            .param("today", LocalDate.now().toString())
                            .param("statement", statement)
                            .param("question", question))
                    .call()
                    .content();
        } catch (RuntimeException e) {
            log.warn("Assistant call failed: {}", e.toString());
            throw new AssistantUnavailableException(e);
        }
    }

    private String statementText(String accountNumber) {
        List<TransactionResponse> lines = transactionService.getTransactionsByAccount(accountNumber).stream()
                .limit(MAX_TRANSACTIONS)
                .map(t -> TransactionResponse.from(t, accountNumber, false))
                .toList();
        if (lines.isEmpty()) {
            return "(no transactions)";
        }
        return lines.stream()
                .map(t -> String.join(" | ",
                        String.valueOf(t.transactionTime()),
                        String.valueOf(t.type()),
                        String.valueOf(t.direction()),
                        t.amount().toPlainString(),
                        t.counterpartyAccount() == null ? "-" : t.counterpartyAccount(),
                        String.valueOf(t.status())))
                .collect(Collectors.joining("\n", "time | type | direction | amount | counterparty | status\n", ""));
    }
}
