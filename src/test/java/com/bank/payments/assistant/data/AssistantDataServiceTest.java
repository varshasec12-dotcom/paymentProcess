package com.bank.payments.assistant.data;

import com.bank.payments.IntegrationTest;
import com.bank.payments.model.Account;
import com.bank.payments.model.Customer;
import com.bank.payments.model.Transaction;
import com.bank.payments.model.Transaction.TransactionStatus;
import com.bank.payments.model.Transaction.TransactionType;
import com.bank.payments.repository.AccountRepository;
import com.bank.payments.repository.TransactionRepository;
import com.bank.payments.service.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssistantDataServiceTest extends IntegrationTest {

    private static final TransactionFilter ANY = new TransactionFilter(null, null, null, null, null);

    @Autowired
    private AssistantDataService data;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TransactionService transactionService;

    private Customer owner;
    private Long ownerId;
    private Account savings;
    private Account salary;
    private Account othersAccount;

    @BeforeEach
    void createAccounts() {
        owner = createCustomer("owner@example.com", "9876543210", null);
        ownerId = owner.getCustomerId();
        Customer other = createCustomer("other@example.com", "9876543211", null);
        savings = accountRepository.save(
                new Account(owner, "100000000001", "SAVINGS", new BigDecimal("1000.00")));
        salary = accountRepository.save(
                new Account(owner, "100000000003", "SALARY", new BigDecimal("500.00")));
        othersAccount = accountRepository.save(
                new Account(other, "100000000002", "SAVINGS", new BigDecimal("7777.77")));
    }

    private void transfer(String amount) {
        transactionService.recordTransaction(savings, othersAccount, new BigDecimal(amount), TransactionType.TRANSFER);
    }

    private void deposit(String amount, TransactionStatus status, LocalDateTime time) {
        Transaction transaction = new Transaction();
        transaction.setToAccount(savings);
        transaction.setAmount(new BigDecimal(amount));
        transaction.setTransactionType(TransactionType.DEPOSIT);
        transaction.setStatus(status);
        transaction.setTransactionTime(time);
        transactionRepository.save(transaction);
    }

    private LimitsView savingsLimits() {
        return data.getTransferLimits(ownerId).get(0);
    }

    @Test
    void accountsAreMaskedAndOnlyTheCustomersOwn() {
        assertThat(data.getAccounts(ownerId)).containsExactly(
                new AccountView("SAVINGS", "********0001", new BigDecimal("1000.00")),
                new AccountView("SALARY", "********0003", new BigDecimal("500.00")));
    }

    @Test
    void transactionsAreSeenFromTheCustomersSideWithBothAccountsMasked() {
        transfer("250.00");

        List<TransactionView> transactions = data.getTransactions(ownerId, ANY);

        assertThat(transactions).hasSize(1);
        TransactionView t = transactions.get(0);
        assertThat(t.maskedAccount()).isEqualTo("********0001");
        assertThat(t.maskedCounterparty()).isEqualTo("********0002");
        assertThat(t.type()).isEqualTo("TRANSFER");
        assertThat(t.direction()).isEqualTo("DEBIT");
        assertThat(t.status()).isEqualTo("SUCCESS");
    }

    @Test
    void anotherCustomersAccountLooksTheSameAsOneThatDoesNotExist() {
        assertThatThrownBy(() -> data.getSpendingSummary(ownerId, "0002", null, null))
                .isInstanceOf(UnknownAccountException.class).hasMessage("No account ending in 0002");
        assertThatThrownBy(() -> data.getSpendingSummary(ownerId, "9999", null, null))
                .isInstanceOf(UnknownAccountException.class).hasMessage("No account ending in 9999");
    }

    @Test
    void transactionsCanBeFiltered() {
        LocalDate today = LocalDate.now();
        transfer("250.00");
        deposit("90.00", TransactionStatus.SUCCESS, today.minusDays(40).atTime(12, 0));

        assertThat(data.getTransactions(ownerId, ANY)).extracting(TransactionView::type)
                .containsExactly("TRANSFER", "DEPOSIT");
        assertThat(data.getTransactions(ownerId, new TransactionFilter("0001", today.minusDays(40),
                today.minusDays(40), null, null))).extracting(TransactionView::type).containsExactly("DEPOSIT");
        assertThat(data.getTransactions(ownerId, new TransactionFilter(null, null, null, "TRANSFER", null)))
                .hasSize(1);
        assertThat(data.getTransactions(ownerId, new TransactionFilter(null, null, null, null,
                new BigDecimal("250")))).hasSize(1);
        assertThat(data.getTransactions(ownerId, new TransactionFilter("0003", null, null, null, null))).isEmpty();
    }

    @Test
    void spendingSummaryCountsOnlySuccessfulTransactions() {
        transfer("250.00");
        transfer("100.50");
        deposit("90.00", TransactionStatus.SUCCESS, LocalDateTime.now());
        deposit("5000.00", TransactionStatus.FAILED, LocalDateTime.now());

        SpendingSummaryView summary = data.getSpendingSummary(ownerId, "0001", null, null).get(0);

        assertThat(summary.moneyOut()).isEqualByComparingTo("350.50");
        assertThat(summary.moneyIn()).isEqualByComparingTo("90.00");
        assertThat(summary.countByType()).containsEntry("TRANSFER", 2L).containsEntry("DEPOSIT", 1L);
        assertThat(summary.largest().amount()).isEqualByComparingTo("250.00");
    }

    @Test
    void spendingSummaryOfAnUnusedAccountIsZero() {
        SpendingSummaryView summary = data.getSpendingSummary(ownerId, "0003", null, null).get(0);

        assertThat(summary.moneyIn()).isZero();
        assertThat(summary.moneyOut()).isZero();
        assertThat(summary.largest()).isNull();
    }

    @Test
    void remainingTransferLimitReachesZeroAtTheDailyLimit() {
        transfer("49999.99");
        assertThat(savingsLimits().remainingToday()).isEqualByComparingTo("0.01");

        transfer("0.01");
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
}
