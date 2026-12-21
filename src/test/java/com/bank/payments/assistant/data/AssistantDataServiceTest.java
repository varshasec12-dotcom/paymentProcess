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
import java.util.Set;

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

    // The question as the model would get it, with fresh labels and no Yes / No answers
    private String clean(String question) {
        return data.removeAccountDigits(ownerId, question, new PayeeLabels(), Set.of(), Set.of());
    }

    private LimitsView savingsLimits() {
        return data.getTransferLimits(ownerId).stream()
                .filter(l -> l.accountType().equals("SAVINGS")).findFirst().orElseThrow();
    }

    @Test
    void viewRecordsHaveNoSensitiveFields() {
        List<Class<?>> views = List.of(AccountView.class, TransactionView.class, SpendingSummaryView.class,
                PayeeTotalsView.class,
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

        String question = data.removeAccountDigits(ownerId, "Did I pay account ending 5173?", labels, Set.of(), Set.of());

        // The account words go together with the digits
        assertThat(question).isEqualTo("Did I pay Payee 1?");
        assertThat(labels.detokenize("Yes, you paid Payee 1.")).isEqualTo("Yes, you paid account ••5173.");
    }

    @Test
    void ownAccountDigitsBecomeTheAccountType() {
        assertThat(clean("How much is in 7391 and 100000008462?")).isEqualTo("How much is in your Savings account and your Salary account?");
    }

    @Test
    void fullNumbersAreAlwaysRemoved() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());

        assertThat(clean("Did I pay 100000005173 or 100000009999?")).isEqualTo("Did I pay Payee 1 or an account you have no transactions with?");
    }

    @Test
    void payeeTotalsAreCompleteAndSuccessfulOnly() {
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 25; i++) {
            transfer(payeeA, savings, "1800.00", now.minusMinutes(i));
        }
        transfer(salary, payeeA, "250.00", now);
        transaction(savings, payeeA, "999.00", TransactionType.TRANSFER, TransactionStatus.FAILED, now);
        transfer(savings, payeeB, "70.00", now);
        PayeeLabels labels = new PayeeLabels();
        String label = labels.labelFor(payeeA.getAccountNumber());

        PayeeTotalsView totals = data.getPayeeTotals(ownerId, label, null, null, labels);

        assertThat(totals.moneyIn()).isEqualByComparingTo("45000.00");
        assertThat(totals.countIn()).isEqualTo(25);
        // Across both own accounts; the failed transfer and the other payee are left out
        assertThat(totals.moneyOut()).isEqualByComparingTo("250.00");
        assertThat(totals.countOut()).isEqualTo(1);
        assertThatThrownBy(() -> data.getPayeeTotals(ownerId, "Payee 9", null, null, labels))
                .isInstanceOf(UnknownPayeeException.class);
        assertThatThrownBy(() -> data.getPayeeTotals(ownerId, label, null, null, new PayeeLabels()))
                .isInstanceOf(UnknownPayeeException.class);
    }

    @Test
    void transferBetweenOwnAccountsIsMoneyInForTheReceivingAccount() {
        Account current = accountRepository.save(new Account(owner, "100000006417", "CURRENT", BigDecimal.ZERO));
        transfer(savings, current, "300.00", LocalDateTime.now());

        SpendingSummaryView summary = data.getSpendingSummary(ownerId, "CURRENT", null, null, new PayeeLabels()).get(0);

        assertThat(summary.moneyIn()).isEqualByComparingTo("300.00");
        assertThat(summary.moneyOut()).isZero();
        assertThat(summary.largest().counterpartyLabel()).isEqualTo("your Savings account");
        // ...and is reported separately, so it can be left out of "money received"
        assertThat(summary.ownTransfersIn()).isEqualByComparingTo("300.00");
        assertThat(summary.ownTransfersOut()).isZero();
    }

    @Test
    void ownTransfersArePartOfTheTotalsButCountedSeparately() {
        transfer(savings, salary, "40.00", LocalDateTime.now());
        transfer(savings, payeeA, "250.00", LocalDateTime.now());
        transfer(payeeA, savings, "90.00", LocalDateTime.now());

        SpendingSummaryView summary = data.getSpendingSummary(ownerId, "SAVINGS", null, null, new PayeeLabels()).get(0);

        assertThat(summary.moneyOut()).isEqualByComparingTo("290.00");
        assertThat(summary.ownTransfersOut()).isEqualByComparingTo("40.00");
        assertThat(summary.moneyIn()).isEqualByComparingTo("90.00");
        assertThat(summary.ownTransfersIn()).isZero();
    }

    // ---------- Digits typed in the question: context ----------

    @Test
    void payeeDigitsAfterAnAccountWordBecomeItsLabel() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());

        assertThat(clean("Did I get money from account 5173?")).isEqualTo("Did I get money from Payee 1?");
        assertThat(clean("Payments to a/c no. 5173 and acct #5173")).isEqualTo("Payments to Payee 1 and Payee 1");
        assertThat(clean("Did I pay the one ending in 5173.")).isEqualTo("Did I pay the one Payee 1.");
        // "from" and "to" stay in the question
        assertThat(clean("Money sent to 5173")).isEqualTo("Money sent to Payee 1");
    }

    @Test
    void payeeDigitsWithoutAnAccountWordAreLeftAsTyped() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());

        assertThat(clean("What about 5173?")).isEqualTo("What about 5173?");
    }

    @Test
    void accountWordWithDigitsThatMatchNothingBecomesAnUnknownAccount() {
        assertThat(clean("Did I get money from account 9999?")).isEqualTo("Did I get money from an account you have no transactions with?");
        // payee B exists but this customer never used it
        assertThat(clean("Did I pay account ending 2958?")).isEqualTo("Did I pay an account you have no transactions with?");
    }

    @Test
    void fromOrToWithDigitsThatMatchNothingAreLeftAsTyped() {
        String question = "Transfers up to 5000 from 2025 to 2026, and from 9999?";

        assertThat(clean(question)).isEqualTo(question);
    }

    @Test
    void ownLastFourDigitsAreReplacedWithOrWithoutAnAccountWord() {
        assertThat(clean("Balance of 7391 and account ending 8462?"))
                .isEqualTo("Balance of your Savings account and your Salary account?");
        assertThat(clean("Move it from 7391")).isEqualTo("Move it from your Savings account");
    }

    @Test
    void wrongLengthNumbersAreFoundByContextAndLength() {
        // After an account word, or 9 or more digits (such as a phone number) anywhere
        assertThat(List.of("Did I get money from 12345?", "Show transfers from 1234567890123",
                "Is account no. 1234567 mine?", "a/c #98765.", "My phone is 9876543210"))
                .allMatch(data::hasWrongLengthAccountNumber);
        // Amounts, dates, times, currency and 4 or 12 digits are fine
        assertThat(List.of("Did I send 2500.50 on 2026-12-01?", "Did I send 25000 or 1,25,000?",
                "Transfers to Rs 123456789 or 50000 rupees", "From ₹150000 on 01/12/2026 at 10:30",
                "from 7391 or account 100000007391")).noneMatch(data::hasWrongLengthAccountNumber);
    }

    // ---------- Digits typed in the question: asking the customer ----------

    @Test
    void digitsThatMatchAnAccountButHaveNoContextAreAskedAbout() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());

        // A payee and an own account, each once, in order
        assertThat(data.findUnclearAccountDigits(ownerId, "What about 5173, 7391 and 5173?", Set.of()))
                .containsExactly("5173", "7391");
        // Already answered
        assertThat(data.findUnclearAccountDigits(ownerId, "What about 5173 and 7391?", Set.of("5173", "7391")))
                .isEmpty();
    }

    @Test
    void digitsWithContextOrNoMatchAreNotAskedAbout() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());
        Account current = accountRepository.save(new Account(owner, "100000002026", "CURRENT", BigDecimal.ZERO));
        transfer(current, payeeA, "10.00", LocalDateTime.now());

        assertThat(data.findUnclearAccountDigits(ownerId, "Did I pay account ending 5173 or a/c 7391?", Set.of()))
                .isEmpty();
        assertThat(data.findUnclearAccountDigits(ownerId, "Money sent to 5173 from 7391", Set.of())).isEmpty();
        assertThat(data.findUnclearAccountDigits(ownerId, "Did I send Rs 5173 or 7391 rupees in 2026?", Set.of()))
                .isEmpty();
        // 4321 matches nothing, 2958 is someone this customer never used, 100000005173 is a full number
        assertThat(data.findUnclearAccountDigits(ownerId, "What about 4321, 2958 or 100000005173?", Set.of()))
                .isEmpty();
    }

    @Test
    void yesTreatsTheDigitsAsAnAccountAndNoLeavesThemAsTyped() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());
        String question = "What about 5173 and 7391?";

        assertThat(data.removeAccountDigits(ownerId, question, new PayeeLabels(), Set.of("5173", "7391"), Set.of()))
                .isEqualTo("What about Payee 1 and your Savings account?");
        assertThat(data.removeAccountDigits(ownerId, question, new PayeeLabels(), Set.of(), Set.of("5173", "7391")))
                .isEqualTo(question);
        // No applies only where nothing else says it's an account
        assertThat(data.removeAccountDigits(ownerId, "Is 5173 the same as account 5173?", new PayeeLabels(),
                Set.of(), Set.of("5173"))).isEqualTo("Is 5173 the same as Payee 1?");
    }

    @Test
    void yearsAndAmountsAreLeftAsTypedEvenWhenAnAccountEndsInThoseDigits() {
        accountRepository.save(new Account(owner, "100000002026", "CURRENT", BigDecimal.ZERO));
        Customer other = createCustomer("payee@example.com", "9876543213", null);
        Account payeeC = accountRepository.save(new Account(other, "100000005000", "SAVINGS", BigDecimal.ZERO));
        transfer(savings, payeeC, "30.00", LocalDateTime.now());
        String question = "How much was received in 2026, in December 2026 and in the year 2026? "
                + "Did I send Rs 5000, Rs.5000, INR 5000, ₹5000 or 5000 rupees to them?";

        assertThat(clean(question)).isEqualTo(question);
        // With an account word they are accounts again
        assertThat(clean("Money into account ending in 2026 from payee 5000"))
                .isEqualTo("Money into your Current account from Payee 1");
    }

    @Test
    void amountsDatesAndOtherDigitsAreLeftAsTyped() {
        transfer(savings, payeeA, "30.00", LocalDateTime.now());
        String question = "Did I send 5173.00 or 5,173 on 2026-05-17 at 10:30, or pay 4321 or 2958?";

        // 2958 belongs to an account this customer never used, so it means nothing here
        assertThat(clean(question)).isEqualTo(question);
    }

    @Test
    void anotherCustomersPayeesAreNotLabelled() {
        Customer stranger = createCustomer("stranger@example.com", "9876543212", null);
        Account strangers = accountRepository.save(new Account(stranger, "100000004417", "SAVINGS", BigDecimal.TEN));
        transfer(strangers, payeeB, "30.00", LocalDateTime.now());

        assertThat(clean("Did I pay 2958?")).isEqualTo("Did I pay 2958?");
    }
}
