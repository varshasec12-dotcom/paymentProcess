package com.bank.payments.assistant.data;

import com.bank.payments.IntegrationTest;
import com.bank.payments.model.Account;
import com.bank.payments.model.Customer;
import com.bank.payments.model.Transaction;
import com.bank.payments.model.Transaction.TransactionStatus;
import com.bank.payments.model.Transaction.TransactionType;
import com.bank.payments.repository.AccountRepository;
import com.bank.payments.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Test accounts end in digits (7391, 8462, 5173, 2958) that can't appear in the amounts or dates used here
class AssistantDataServiceTest extends IntegrationTest {

    private static final TransactionFilter ANY = new TransactionFilter(null, null, null, null, null, null);

    @Autowired
    private AssistantDataService data;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private TransactionRepository transactionRepository;

    private Customer owner;
    private Long ownerId;
    private Account savings;
    private Account salary;
    private Account payeeA;
    private Account payeeB;

    @BeforeEach
    void createAccounts() {
        owner = createCustomer("owner@example.com", "9876543210", null);
        ownerId = owner.getCustomerId();
        Customer other = createCustomer("other@example.com", "9876543211", null);
        savings = accountRepository.save(new Account(owner, "100000007391", "SAVINGS", new BigDecimal("1000.00")));
        salary = accountRepository.save(new Account(owner, "100000008462", "SALARY", new BigDecimal("500.00")));
        payeeA = accountRepository.save(new Account(other, "100000005173", "SAVINGS", new BigDecimal("77.77")));
        payeeB = accountRepository.save(new Account(other, "100000002958", "CURRENT", new BigDecimal("66.66")));
    }

    private void transaction(Account from, Account to, String amount, TransactionType type,
                             TransactionStatus status, LocalDateTime time) {
        Transaction t = new Transaction();
        t.setFromAccount(from);
        t.setToAccount(to);
        t.setAmount(new BigDecimal(amount));
        t.setTransactionType(type);
        t.setStatus(status);
        t.setTransactionTime(time);
        transactionRepository.save(t);
    }

    private void transfer(Account from, Account to, String amount, LocalDateTime time) {
        transaction(from, to, amount, TransactionType.TRANSFER, TransactionStatus.SUCCESS, time);
    }

    private LimitsView savingsLimits() {
        return data.getTransferLimits(ownerId).stream()
                .filter(l -> l.accountType().equals("SAVINGS")).findFirst().orElseThrow();
    }

    @Test
    void viewRecordsHaveNoSensitiveFields() {
        List<Class<?>> views = List.of(AccountView.class, TransactionView.class, SpendingSummaryView.class,
                LimitsView.class, SecurityEventView.class, PendingChangeView.class, SecurityActivityView.class,
                TransactionFilter.class);

        assertThat(views).allSatisfy(view -> assertThat(Arrays.stream(view.getRecordComponents())
                .map(RecordComponent::getName))
                .noneMatch(name -> name.matches("(?i).*(number|masked|last4|digit|email|phone|name|password|hash"
                        + "|otp|token|customer|old|new|ip|lock).*")));
    }

    @Test
    void accountsAreNamedByTypeOnly() {
        assertThat(data.getAccounts(ownerId)).containsExactly(
                new AccountView("SAVINGS", new BigDecimal("1000.00")),
                new AccountView("SALARY", new BigDecimal("500.00")));
    }

    @Test
    void ownAccountsAreNamedByTypeAndOthersGetLabelsInOrderOfAppearance() {
        LocalDateTime now = LocalDateTime.now();
        transfer(savings, payeeA, "30.00", now.minusDays(3));
        transfer(savings, payeeB, "20.00", now.minusDays(2));
        transfer(savings, salary, "10.00", now.minusDays(1));
        PayeeLabels labels = new PayeeLabels();

        List<TransactionView> rows = data.getTransactions(ownerId,
                new TransactionFilter("SAVINGS", null, null, null, null, null), labels);

        // Newest first, so payee B is seen first
        assertThat(rows).extracting(TransactionView::counterpartyLabel)
                .containsExactly("your Salary account", "Payee 1", "Payee 2");
        assertThat(rows).extracting(TransactionView::accountType).containsOnly("SAVINGS");
        assertThat(data.getTransactions(ownerId, new TransactionFilter("SALARY", null, null, null, null, null), labels))
                .extracting(TransactionView::counterpartyLabel).containsExactly("your Savings account");
        assertThat(labels.accountNumberFor("Payee 1")).contains("100000002958");
    }

    @Test
    void payeeFilterUsesThisQuestionsLabelsOnly() {
        LocalDateTime now = LocalDateTime.now();
        transfer(savings, payeeA, "30.00", now.minusDays(3));
        transfer(savings, payeeB, "20.00", now.minusDays(2));
        PayeeLabels labels = new PayeeLabels();
        data.getTransactions(ownerId, ANY, labels);

        assertThat(data.getTransactions(ownerId, new TransactionFilter(null, null, null, null, null, "Payee 2"), labels))
                .extracting(TransactionView::amount).containsExactly(new BigDecimal("30.00"));
        assertThatThrownBy(() -> data.getTransactions(ownerId,
                new TransactionFilter(null, null, null, null, null, "Payee 2"), new PayeeLabels()))
                .isInstanceOf(UnknownPayeeException.class);
    }

    @Test
    void accountTypeTheCustomerDoesNotHaveIsUnknownEvenIfSomeoneElseHasIt() {
        assertThatThrownBy(() -> data.getSpendingSummary(ownerId, "CURRENT", null, null, new PayeeLabels()))
                .isInstanceOf(UnknownAccountException.class).hasMessage("You don't have a current account");
        assertThat(data.hasAccountType(ownerId, "CURRENT")).isFalse();
        assertThat(data.hasAccountType(ownerId, "SALARY")).isTrue();
    }

    @Test
    void transactionsCanBeFiltered() {
        LocalDate today = LocalDate.now();
        transfer(savings, payeeA, "250.00", LocalDateTime.now());
        transaction(null, savings, "90.00", TransactionType.DEPOSIT, TransactionStatus.SUCCESS,
                today.minusDays(40).atTime(12, 0));

        assertThat(data.getTransactions(ownerId, ANY, new PayeeLabels())).extracting(TransactionView::type)
                .containsExactly("TRANSFER", "DEPOSIT");
        assertThat(data.getTransactions(ownerId, new TransactionFilter("SAVINGS", today.minusDays(40),
                today.minusDays(40), null, null, null), new PayeeLabels()))
                .extracting(TransactionView::type).containsExactly("DEPOSIT");
        assertThat(data.getTransactions(ownerId, new TransactionFilter(null, null, null, "TRANSFER", null, null),
                new PayeeLabels())).hasSize(1);
        assertThat(data.getTransactions(ownerId, new TransactionFilter(null, null, null, null,
                new BigDecimal("250"), null), new PayeeLabels())).hasSize(1);
        assertThat(data.getTransactions(ownerId, new TransactionFilter("SALARY", null, null, null, null, null),
                new PayeeLabels())).isEmpty();
    }

    @Test
    void spendingSummaryCountsOnlySuccessfulTransactions() {
        LocalDateTime now = LocalDateTime.now();
        transfer(savings, payeeA, "250.00", now);
        transfer(savings, payeeA, "100.50", now);
        transaction(null, savings, "90.00", TransactionType.DEPOSIT, TransactionStatus.SUCCESS, now);
        transaction(null, savings, "5000.00", TransactionType.DEPOSIT, TransactionStatus.FAILED, now);

        SpendingSummaryView summary = data.getSpendingSummary(ownerId, "SAVINGS", null, null, new PayeeLabels()).get(0);

        assertThat(summary.accountType()).isEqualTo("SAVINGS");
        assertThat(summary.moneyOut()).isEqualByComparingTo("350.50");
        assertThat(summary.moneyIn()).isEqualByComparingTo("90.00");
        assertThat(summary.countByType()).containsEntry("TRANSFER", 2L).containsEntry("DEPOSIT", 1L);
        assertThat(summary.largest().amount()).isEqualByComparingTo("250.00");
        assertThat(summary.largest().counterpartyLabel()).isEqualTo("Payee 1");
    }

    @Test
    void remainingTransferLimitReachesZeroAtTheDailyLimit() {
        transfer(savings, payeeA, "49999.99", LocalDateTime.now());
        assertThat(savingsLimits().remainingToday()).isEqualByComparingTo("0.01");

        transfer(savings, payeeA, "0.01", LocalDateTime.now());
        assertThat(savingsLimits().remainingToday()).isZero();
        assertThat(savingsLimits().sentToday()).isEqualByComparingTo("50000.00");
    }

    @Test
    void coolingPeriodIsReportedOnlyWhileActive() {
        assertThat(savingsLimits().coolingPeriodUntil()).isNull();

        owner.setContactChangedAt(LocalDateTime.now().minusHours(1));
        customerRepository.save(owner);
        assertThat(savingsLimits().coolingPeriodUntil()).isAfter(LocalDateTime.now().plusHours(22));

        owner.setContactChangedAt(LocalDateTime.now().minusHours(25));
        customerRepository.save(owner);
        assertThat(savingsLimits().coolingPeriodUntil()).isNull();
    }

    // ---------- Digits typed in the question ----------

    @Test
    void lastFourDigitsOfAPayeeBecomeItsLabel() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());
        PayeeLabels labels = new PayeeLabels();

        String question = data.removeAccountDigits(ownerId, "Did I pay account ending 5173?", labels);

        assertThat(question).isEqualTo("Did I pay account ending Payee 1?");
        assertThat(labels.detokenize("Yes, you paid Payee 1.")).isEqualTo("Yes, you paid account ••5173.");
    }

    @Test
    void ownAccountDigitsBecomeTheAccountType() {
        assertThat(data.removeAccountDigits(ownerId, "How much is in 7391 and 100000008462?", new PayeeLabels()))
                .isEqualTo("How much is in your Savings account and your Salary account?");
    }

    @Test
    void fullNumbersAreAlwaysRemoved() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());

        assertThat(data.removeAccountDigits(ownerId, "Did I pay 100000005173 or 100000009999?", new PayeeLabels()))
                .isEqualTo("Did I pay Payee 1 or an account number?");
    }

    @Test
    void amountsDatesAndOtherDigitsAreLeftAsTyped() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());
        String question = "Did I send 5173.00 or 5,173 on 2026-05-17 at 10:30, or pay 4321 or 2958?";

        // 2958 belongs to an account this customer never used, so it means nothing here
        assertThat(data.removeAccountDigits(ownerId, question, new PayeeLabels())).isEqualTo(question);
    }

    @Test
    void anotherCustomersPayeesAreNotLabelled() {
        Customer stranger = createCustomer("stranger@example.com", "9876543212", null);
        Account strangers = accountRepository.save(new Account(stranger, "100000004417", "SAVINGS", BigDecimal.TEN));
        transfer(strangers, payeeB, "30.00", LocalDateTime.now());

        assertThat(data.removeAccountDigits(ownerId, "Did I pay 2958?", new PayeeLabels()))
                .isEqualTo("Did I pay 2958?");
    }
}
