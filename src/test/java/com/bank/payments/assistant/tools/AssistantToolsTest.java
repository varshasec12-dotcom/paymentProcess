package com.bank.payments.assistant.tools;

import com.bank.payments.IntegrationTest;
import com.bank.payments.assistant.data.PayeeLabels;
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
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// Calls the tools the way the model would, without a model. Test accounts end in 7391, 8462, 5173 and
// 3846: digits that can't appear in the amounts, dates or times these tests produce.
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
    private SecurityActivityTools securityActivityTools;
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
    private final String thisMonth = YearMonth.now().toString();
    private Customer owner;
    private Account savings;
    private Account salary;
    // Another customer's account, which the owner pays (Payee 1 once a tool has listed it)
    private Account others;
    private ToolContext context;

    @BeforeEach
    void createAccounts() {
        owner = new Customer("Ownerfirst", "Ownerlast", "owner@example.com", "9876543210");
        owner.setPasswordHash("stored-password-hash");
        owner = customerRepository.save(owner);
        Customer other = customerRepository.save(
                new Customer("Otherfirst", "Otherlast", "other@example.com", "9876543211"));
        savings = accountRepository.save(new Account(owner, "100000007391", "SAVINGS", new BigDecimal("1000.00")));
        salary = accountRepository.save(new Account(owner, "100000008462", "SALARY", new BigDecimal("500.50")));
        others = accountRepository.save(
                new Account(other, "100000005173", "SAVINGS", new BigDecimal("7777.77")));
        accountRepository.save(new Account(other, "100000003846", "CURRENT", new BigDecimal("6666.66")));
        transactionService.recordTransaction(savings, others, new BigDecimal("250.00"), TransactionType.TRANSFER);
        transactionService.recordTransaction(savings, salary, new BigDecimal("40.00"), TransactionType.TRANSFER);
        context = new ToolContext(Map.of(AccountTools.CUSTOMER_ID, owner.getCustomerId(),
                AccountTools.PAYEE_LABELS, new PayeeLabels()));
    }

    private void save(Account from, Account to, String amount, TransactionType type, TransactionStatus status,
                      LocalDateTime time) {
        Transaction t = new Transaction();
        t.setFromAccount(from);
        t.setToAccount(to);
        t.setAmount(new BigDecimal(amount));
        t.setTransactionType(type);
        t.setStatus(status);
        t.setTransactionTime(time);
        transactionRepository.save(t);
    }

    private String transactions(String from, String to, String accountType, String type, Integer limit) {
        return transactionTools.getTransactions(from, to, accountType, type, limit, context);
    }

    // Privacy: nothing a tool returns may contain any of this. Every new tool belongs in the list below.
    // (searchHelp is left out: it returns only the help document, which holds no customer data.)
    @Test
    void noToolReturnsConfidentialDataOrAccountDigits() {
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
                transactions(today, today, "SAVINGS", null, null),
                transactions(today, today, "CURRENT", null, null),
                transactionTools.findTransactions(today, "250", null, null, context),
                transactionTools.findTransactions(null, null, null, "Payee 1", context),
                transactionTools.getPayeeTotals("Payee 1", today, today, context),
                spendingTools.getSpendingSummary(today, today, null, context),
                spendingTools.compareMonths(thisMonth, thisMonth, null, context),
                spendingTools.getRecurringTransfers(context),
                limitTools.getTransferLimits(context),
                securityActivityTools.getSecurityActivity(context));

        assertThat(outputs).allSatisfy(output -> assertThat(output).isNotBlank().doesNotContainIgnoringCase(
                "Ownerfirst", "Ownerlast", "Otherfirst", "Otherlast", "example.com",
                "9876543210", "9876543211", "9876500000", "password", "hash", "otp",
                "100000007391", "100000008462", "100000005173", "100000003846",
                "7391", "8462", "5173", "3846", "7777.77", "6666.66"));
    }

    @Test
    void accountTypeTheCustomerDoesNotHaveIsNotFoundEvenIfSomeoneElseHasIt() {
        assertThat(transactions(today, today, "CURRENT", null, null)).isEqualTo("You don't have a current account");
        assertThat(transactionTools.findTransactions(null, null, "current", null, context))
                .isEqualTo("You don't have a current account");
        assertThat(spendingTools.getSpendingSummary(today, today, "CURRENT", context))
                .isEqualTo("You don't have a current account");
    }

    @Test
    void overviewShowsOwnAccountsByTypeAndTheTotal() {
        assertThat(accountTools.getAccountsOverview(context)).isEqualTo("""
                Savings account: balance INR 1000.00
                Salary account: balance INR 500.50
                Total balance: INR 1500.50""");
    }

    @Test
    void transactionsNameOwnAccountsByTypeAndOthersByLabel() {
        assertThat(transactions(today, today, "SAVINGS", null, null)).contains(
                "Savings account | TRANSFER | money out INR 250.00 | to Payee 1 | SUCCESS",
                "Savings account | TRANSFER | money out INR 40.00 | to your Salary account | SUCCESS");
        assertThat(transactions(today, today, "SALARY", null, null))
                .contains("Salary account | TRANSFER | money in INR 40.00 | from your Savings account | SUCCESS");
    }

    @Test
    void transactionsSayWhenThereAreMore() {
        transactionService.recordTransaction(null, savings, new BigDecimal("90.00"), TransactionType.DEPOSIT);

        assertThat(transactions(today, today, "SAVINGS", null, 1)).contains("Only the newest 1 of 3 are shown.");
        assertThat(transactions(today, today, "SAVINGS", "deposit", null))
                .contains("DEPOSIT | money in INR 90.00").doesNotContain("TRANSFER", "shown");
    }

    @Test
    void transactionsCanBeFoundByPayeeLabel() {
        transactions(today, today, null, null, null);

        assertThat(transactionTools.findTransactions(null, null, null, "payee 1", context))
                .contains("money out INR 250.00 | to Payee 1").doesNotContain("40.00");
        assertThat(transactionTools.findTransactions(null, null, null, "Payee 7", context))
                .startsWith("There is no such payee in this question.");
        assertThat(transactionTools.findTransactions(null, null, null, "Bob", context))
                .startsWith("payee must be a label");
    }

    @Test
    void payeeTotalsCoverEveryTransactionNotJustTheFirstTen() {
        for (int i = 0; i < 25; i++) {
            transactionService.recordTransaction(others, savings, new BigDecimal("1800.00"), TransactionType.TRANSFER);
        }
        save(savings, others, "999.00", TransactionType.TRANSFER, TransactionStatus.FAILED, LocalDateTime.now());
        // Gives the other customer's account its label, as an earlier tool call in the question would
        transactions(today, today, "SAVINGS", null, 1);

        assertThat(transactionTools.getPayeeTotals("payee 1", today, today, context)).isEqualTo(
                "From Payee 1: money in INR 45000.00 (25 transactions) | to Payee 1: money out INR 250.00 (1 transaction)");
        assertThat(transactionTools.findTransactions(null, null, null, "Payee 1", context))
                .contains("Only the newest 10 of 27 are shown.");
    }

    @Test
    void payeeTotalsCheckTheirParameters() {
        transactions(today, today, null, null, null);

        assertThat(transactionTools.getPayeeTotals("Payee 7", today, today, context))
                .startsWith("There is no such payee in this question.");
        assertThat(transactionTools.getPayeeTotals("Bob", today, today, context)).startsWith("payee must be a label");
        assertThat(transactionTools.getPayeeTotals(null, today, today, context)).isEqualTo("payee is required, like Payee 1.");
        assertThat(transactionTools.getPayeeTotals("Payee 1", null, today, context))
                .isEqualTo("Give both fromDate and toDate, or neither.");
        assertThat(transactionTools.getPayeeTotals("Payee 1", "2025-01-01", "2026-01-03", context))
                .contains("at most 366 days");
        assertThat(transactionTools.getPayeeTotals("Payee 1", "2025-01-01", "2026-01-02", context))
                .startsWith("From Payee 1:");
    }

    @Test
    void leavingOutBothDatesMeansThisMonth() {
        String firstOfMonth = LocalDate.now().withDayOfMonth(1).toString();

        assertThat(spendingTools.getSpendingSummary(null, null, "SAVINGS", context))
                .startsWith("From " + firstOfMonth + " to " + today + ":\n")
                .contains("money out INR 290.00");
        assertThat(transactions(null, null, "SAVINGS", null, null)).contains("money out INR 250.00");
        transactions(today, today, null, null, null);
        assertThat(transactionTools.getPayeeTotals("Payee 1", null, null, context))
                .contains("money out INR 250.00 (1 transaction)");
        // Only one of them is still a mistake
        assertThat(spendingTools.getSpendingSummary(null, today, null, context))
                .isEqualTo("Give both fromDate and toDate, or neither.");
    }

    @Test
    void failedTransactionIsExplained() {
        save(savings, null, "33.00", TransactionType.WITHDRAW, TransactionStatus.FAILED, LocalDateTime.now());

        assertThat(transactionTools.findTransactions(null, "33", null, null, context))
                .contains("| FAILED", "FAILED means the transaction did not complete.").doesNotContain("250.00");
        assertThat(transactionTools.findTransactions(null, "34", null, null, context))
                .isEqualTo("No matching transactions.");
    }

    @Test
    void spendingSummaryAndLimitsAreReported() {
        assertThat(spendingTools.getSpendingSummary(today, today, "SAVINGS", context))
                .contains("Savings account: money in INR 0.00", "money out INR 290.00", "{TRANSFER=2}",
                        // The 40.00 to the Salary account is part of the 290.00, and shown on its own line
                        "\nSavings account, of which between your own accounts: money in INR 0.00, "
                                + "money out INR 40.00");
        assertThat(spendingTools.getSpendingSummary(today, today, "SALARY", context))
                .contains("Salary account, of which between your own accounts: money in INR 40.00, money out INR 0.00");
        assertThat(limitTools.getTransferLimits(context)).contains(
                "Savings account: daily transfer limit INR 50000.00, transferred today INR 290.00, "
                        + "remaining today INR 49710.00, no cooling period");
    }

    @Test
    void comparesTwoMonthsPerAccountAndInTotal() {
        YearMonth previous = YearMonth.now().minusMonths(1);
        save(null, savings, "100.00", TransactionType.DEPOSIT, TransactionStatus.SUCCESS, previous.atDay(10).atTime(9, 0));

        String savingsLine = "Savings account: " + previous + " money in INR 100.00, money out INR 0.00; "
                + thisMonth + " money in INR 0.00, money out INR 290.00; change in -INR 100.00, change out +INR 290.00";

        assertThat(spendingTools.compareMonths(previous.toString(), thisMonth, null, context))
                .contains(savingsLine, "Salary account: ", "All accounts: ");
        // Leaving out both months means last month and this month
        assertThat(spendingTools.compareMonths(null, null, null, context)).contains(savingsLine);
        // One account only
        assertThat(spendingTools.compareMonths(null, null, "savings", context))
                .contains(savingsLine).doesNotContain("Salary account");
        assertThat(spendingTools.compareMonths(null, null, "CURRENT", context))
                .isEqualTo("You don't have a current account");
        assertThat(spendingTools.compareMonths("November", thisMonth, null, context))
                .isEqualTo("month1 must be a month like 2026-01.");
    }

    @Test
    void securityActivityShowsTypesAndDatesOnly() {
        LocalDateTime now = LocalDateTime.now();
        auditLogRepository.save(new CustomerAuditLog(owner, AuditAction.PHONE_CHANGED,
                "9876543210", "9876543299", now.minusDays(3)));
        auditLogRepository.save(new CustomerAuditLog(owner, AuditAction.EMAIL_CHANGED,
                "old@example.com", "owner@example.com", now.minusMonths(13)));
        contactChangeRepository.save(new ContactChangeRequest(owner, ContactType.EMAIL,
                "owner@example.com", "new@example.com", "stored-otp-hash", now, now.plusMinutes(10)));
        contactChangeRepository.save(new ContactChangeRequest(owner, ContactType.PHONE,
                "9876543210", "9876500000", "stored-otp-hash", now.minusHours(1), now.minusMinutes(50)));
        owner.setContactChangedAt(now.minusDays(3));
        owner = customerRepository.save(owner);

        assertThat(securityActivityTools.getSecurityActivity(context))
                .contains("PHONE_CHANGED on " + LocalDate.now().minusDays(3), "Waiting to be confirmed: EMAIL change",
                        "No cooling period is active.")
                // Older than 12 months, and an expired request
                .doesNotContain("EMAIL_CHANGED", "PHONE change")
                .doesNotContain("9876543299", "example.com");
    }

    @Test
    void securityActivityReportsAnActiveCoolingPeriod() {
        owner.setContactChangedAt(LocalDateTime.now().minusHours(1));
        owner = customerRepository.save(owner);

        assertThat(securityActivityTools.getSecurityActivity(context))
                .contains("No email or phone number changes", "No change is waiting", "A cooling period is active until");
    }

    @Test
    void badParametersGetAShortErrorInsteadOfFailing() {
        assertThat(transactions("yesterday", today, null, null, null)).startsWith("fromDate must be a date");
        assertThat(transactions(null, today, null, null, null)).isEqualTo("Give both fromDate and toDate, or neither.");
        assertThat(transactions("2026-02-01", "2026-01-01", null, null, null))
                .isEqualTo("fromDate must not be after toDate.");
        assertThat(transactions("2026-01-01", "2026-04-03", null, null, null)).startsWith("No ");
        assertThat(transactions("2026-01-01", "2026-04-04", null, null, null)).contains("at most 92 days");
        assertThat(spendingTools.getSpendingSummary("2025-01-01", "2026-01-03", null, context))
                .contains("at most 366 days");
        assertThat(transactions(today, today, "CHECKING", null, null)).startsWith("accountType must be");
        assertThat(transactions(today, today, "7391", null, null)).startsWith("accountType must be");
        assertThat(transactions(today, today, null, "REFUND", null)).startsWith("type must be");
        assertThat(transactions(today, today, null, null, 51)).startsWith("limit must be");
        assertThat(transactions(today, today, null, null, 0)).startsWith("limit must be");
        assertThat(transactionTools.findTransactions(null, "1e999999999", null, null, context))
                .startsWith("amount must be");
    }
}
