package com.bank.payments.assistant.tools;

import com.bank.payments.IntegrationTest;
import com.bank.payments.model.Account;
import com.bank.payments.model.ContactChangeRequest;
import com.bank.payments.model.ContactChangeRequest.ContactType;
import com.bank.payments.model.Customer;
import com.bank.payments.model.CustomerAuditLog;
import com.bank.payments.model.CustomerAuditLog.AuditAction;
import com.bank.payments.model.Transaction;
import com.bank.payments.model.Transaction.TransactionStatus;
import com.bank.payments.model.Transaction.TransactionType;
import com.bank.payments.repository.AccountRepository;
import com.bank.payments.repository.ContactChangeRequestRepository;
import com.bank.payments.repository.CustomerAuditLogRepository;
import com.bank.payments.repository.TransactionRepository;
import com.bank.payments.service.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// Calls the tools the way the model would, without a model
class AssistantToolsTest extends IntegrationTest {

    @Autowired
    private AccountTools accountTools;
    @Autowired
    private TransactionTools transactionTools;
    @Autowired
    private SpendingTools spendingTools;
    @Autowired
    private LimitTools limitTools;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private TransactionRepository transactionRepository;
    @Autowired
    private TransactionService transactionService;
    @Autowired
    private CustomerAuditLogRepository auditLogRepository;
    @Autowired
    private ContactChangeRequestRepository contactChangeRepository;

    private final String today = LocalDate.now().toString();
    private Customer owner;
    private Account own;
    private Account others;
    private ToolContext context;

    @BeforeEach
    void createAccounts() {
        owner = new Customer("Ownerfirst", "Ownerlast", "owner@example.com", "9876543210");
        owner.setPasswordHash("stored-password-hash");
        owner = customerRepository.save(owner);
        Customer other = customerRepository.save(
                new Customer("Otherfirst", "Otherlast", "other@example.com", "9876543211"));
        own = accountRepository.save(new Account(owner, "100000000001", "SAVINGS", new BigDecimal("1000.00")));
        others = accountRepository.save(new Account(other, "100000000002", "SAVINGS", new BigDecimal("7777.77")));
        transactionService.recordTransaction(own, others, new BigDecimal("250.00"), TransactionType.TRANSFER);
        context = new ToolContext(Map.of(AccountTools.CUSTOMER_ID, owner.getCustomerId()));
    }

    private String transactions(String from, String to, String last4, String type, Integer limit) {
        return transactionTools.getTransactions(from, to, last4, type, limit, context);
    }

    // Privacy: nothing a tool returns may contain any of this. Every new tool belongs in the list below.
    @Test
    void noToolReturnsConfidentialData() {
        LocalDateTime now = LocalDateTime.now();
        auditLogRepository.save(new CustomerAuditLog(owner, AuditAction.EMAIL_CHANGED,
                "old@example.com", "owner@example.com", now));
        contactChangeRepository.save(new ContactChangeRequest(owner, ContactType.PHONE,
                "9876543210", "9876500000", "stored-otp-hash", now, now.plusMinutes(10)));
        owner.setContactChangedAt(now);
        owner = customerRepository.save(owner);

        List<String> outputs = List.of(
                accountTools.getAccountsOverview(context),
                transactions(today, today, null, null, null),
                transactions(today, today, "0002", null, null),
                transactionTools.findTransactions(today, "250", null, context),
                spendingTools.getSpendingSummary(today, today, null, context),
                limitTools.getTransferLimits(context));

        assertThat(outputs).allSatisfy(output -> assertThat(output).isNotBlank().doesNotContainIgnoringCase(
                "Ownerfirst", "Ownerlast", "Otherfirst", "Otherlast", "example.com",
                "9876543210", "9876543211", "9876500000", "password", "hash", "otp",
                "100000000001", "100000000002", "7777.77"));
    }

    @Test
    void anotherCustomersAccountIsNotFound() {
        assertThat(transactions(today, today, "0002", null, null)).isEqualTo("No account ending in 0002");
        assertThat(transactionTools.findTransactions(null, null, "0002", context))
                .isEqualTo("No account ending in 0002");
        assertThat(spendingTools.getSpendingSummary(today, today, "0002", context))
                .isEqualTo("No account ending in 0002");
    }

    @Test
    void overviewShowsOwnBalancesAndTotal() {
        accountRepository.save(new Account(owner, "100000000003", "SALARY", new BigDecimal("500.50")));

        assertThat(accountTools.getAccountsOverview(context)).isEqualTo("""
                SAVINGS ********0001: balance INR 1000.00
                SALARY ********0003: balance INR 500.50
                Total balance: INR 1500.50""");
    }

    @Test
    void transactionsSayWhenThereAreMore() {
        transactionService.recordTransaction(null, own, new BigDecimal("90.00"), TransactionType.DEPOSIT);

        assertThat(transactions(today, today, null, null, 1))
                .contains("DEPOSIT | money in INR 90.00", "Only the newest 1 of 2 are shown.");
        assertThat(transactions(today, today, "0001", "transfer", null))
                .contains("money out INR 250.00 | to ********0002 | SUCCESS").doesNotContain("DEPOSIT", "shown");
    }

    @Test
    void failedTransactionIsExplained() {
        Transaction failed = new Transaction();
        failed.setFromAccount(own);
        failed.setAmount(new BigDecimal("33.00"));
        failed.setTransactionType(TransactionType.WITHDRAW);
        failed.setStatus(TransactionStatus.FAILED);
        failed.setTransactionTime(LocalDateTime.now());
        transactionRepository.save(failed);

        assertThat(transactionTools.findTransactions(null, "33", null, context))
                .contains("| FAILED", "FAILED means the transaction did not complete.").doesNotContain("250.00");
        assertThat(transactionTools.findTransactions(null, "34", null, context))
                .isEqualTo("No matching transactions.");
    }

    @Test
    void spendingSummaryAndLimitsAreReported() {
        assertThat(spendingTools.getSpendingSummary(today, today, null, context))
                .contains("money in INR 0.00", "money out INR 250.00", "{TRANSFER=1}");
        assertThat(limitTools.getTransferLimits(context))
                .contains("transferred today INR 250.00", "remaining today INR 49750.00", "no cooling period");
    }

    @Test
    void badParametersGetAShortErrorInsteadOfFailing() {
        assertThat(transactions("yesterday", today, null, null, null)).startsWith("fromDate must be a date");
        assertThat(transactions(null, today, null, null, null)).isEqualTo("fromDate and toDate are required.");
        assertThat(transactions("2026-02-01", "2026-01-01", null, null, null))
                .isEqualTo("fromDate must not be after toDate.");
        assertThat(transactions("2026-01-01", "2026-04-03", null, null, null)).startsWith("No ");
        assertThat(transactions("2026-01-01", "2026-04-04", null, null, null)).contains("at most 92 days");
        assertThat(spendingTools.getSpendingSummary("2025-01-01", "2026-01-03", null, context))
                .contains("at most 366 days");
        assertThat(transactions(today, today, "12a4", null, null)).contains("exactly 4 digits");
        assertThat(transactions(today, today, "100000000001", null, null)).contains("exactly 4 digits");
        assertThat(transactions(today, today, null, "REFUND", null)).startsWith("type must be");
        assertThat(transactions(today, today, null, null, 51)).startsWith("limit must be");
        assertThat(transactions(today, today, null, null, 0)).startsWith("limit must be");
        assertThat(transactionTools.findTransactions(null, "1e999999999", null, context))
                .startsWith("amount must be");
    }
}
