package com.bank.payments.assistant.data;

import com.bank.payments.dto.TransactionResponse;
import com.bank.payments.dto.TransactionResponse.Direction;
import com.bank.payments.dto.TransferLimits;
import com.bank.payments.model.Account;
import com.bank.payments.model.Transaction.TransactionStatus;
import com.bank.payments.service.AccountService;
import com.bank.payments.service.TransactionService;
import com.bank.payments.util.MaskingUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// The only assistant class that reads banking data. Everything it returns may be sent to the AI
// service, so it returns only view records: no names, contact details, ids or full account numbers.
// customerId must be the logged-in customer's; only their own accounts are ever read.
@Service
@Transactional(readOnly = true)
public class AssistantDataService {

    private final AccountService accountService;
    private final TransactionService transactionService;

    public AssistantDataService(AccountService accountService, TransactionService transactionService) {
        this.accountService = accountService;
        this.transactionService = transactionService;
    }

    public List<AccountView> getAccounts(Long customerId) {
        return accountService.getAccountsByCustomer(customerId).stream()
                .map(account -> new AccountView(account.getAccountType(), masked(account), account.getBalance()))
                .toList();
    }

    public boolean isOwnAccount(Long customerId, String accountNumber) {
        return accountService.getAccountsByCustomer(customerId).stream()
                .anyMatch(account -> account.getAccountNumber().equals(accountNumber));
    }

    // Newest first. A transfer between two of the customer's own accounts appears once for each.
    public List<TransactionView> getTransactions(Long customerId, TransactionFilter filter) {
        return ownAccounts(customerId, filter.accountLast4()).stream()
                .flatMap(account -> transactions(account, filter))
                .sorted(Comparator.comparing(TransactionView::time).reversed())
                .toList();
    }

    public List<SpendingSummaryView> getSpendingSummary(Long customerId, String accountLast4,
                                                        LocalDate fromDate, LocalDate toDate) {
        TransactionFilter filter = new TransactionFilter(accountLast4, fromDate, toDate, null, null);
        return ownAccounts(customerId, accountLast4).stream()
                .map(account -> summarize(account, transactions(account, filter)
                        .filter(t -> TransactionStatus.SUCCESS.name().equals(t.status()))
                        .toList()))
                .toList();
    }

    public List<LimitsView> getTransferLimits(Long customerId) {
        return accountService.getAccountsByCustomer(customerId).stream()
                .map(account -> {
                    TransferLimits limits = accountService.getTransferLimits(account);
                    return new LimitsView(account.getAccountType(), masked(account), limits.dailyLimit(),
                            limits.sentToday(), limits.remainingToday(), limits.coolingPeriodUntil(),
                            limits.coolingPeriodLimit());
                })
                .toList();
    }

    private List<Account> ownAccounts(Long customerId, String accountLast4) {
        List<Account> accounts = accountService.getAccountsByCustomer(customerId);
        if (accountLast4 == null) {
            return accounts;
        }
        List<Account> matches = accounts.stream()
                .filter(account -> account.getAccountNumber().endsWith(accountLast4))
                .toList();
        if (matches.isEmpty()) {
            throw new UnknownAccountException(accountLast4);
        }
        return matches;
    }

    private Stream<TransactionView> transactions(Account account, TransactionFilter filter) {
        return transactionService.getTransactionsByAccount(account.getAccountNumber()).stream()
                .filter(t -> t.getTransactionTime() != null)
                .map(t -> view(account, TransactionResponse.from(t, account.getAccountNumber(), false)))
                .filter(t -> matches(t, filter));
    }

    private static TransactionView view(Account account, TransactionResponse t) {
        return new TransactionView(t.transactionTime(), masked(account), t.type().name(), t.direction().name(),
                t.amount(), t.counterpartyAccount(), t.status().name());
    }

    private static boolean matches(TransactionView t, TransactionFilter filter) {
        LocalDate date = t.time().toLocalDate();
        return (filter.fromDate() == null || !date.isBefore(filter.fromDate()))
                && (filter.toDate() == null || !date.isAfter(filter.toDate()))
                && (filter.type() == null || filter.type().equals(t.type()))
                // compareTo, because equals treats 250 and 250.00 as different
                && (filter.amount() == null || filter.amount().compareTo(t.amount()) == 0);
    }

    private static SpendingSummaryView summarize(Account account, List<TransactionView> transactions) {
        return new SpendingSummaryView(account.getAccountType(), masked(account),
                total(transactions, Direction.CREDIT),
                total(transactions, Direction.DEBIT),
                transactions.stream().collect(
                        Collectors.groupingBy(TransactionView::type, TreeMap::new, Collectors.counting())),
                transactions.stream().max(Comparator.comparing(TransactionView::amount)).orElse(null));
    }

    private static BigDecimal total(List<TransactionView> transactions, Direction direction) {
        return transactions.stream()
                .filter(t -> direction.name().equals(t.direction()))
                .map(TransactionView::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String masked(Account account) {
        return MaskingUtil.maskAccountNumber(account.getAccountNumber());
    }
}
