package com.bank.payments.assistant.data;

import com.bank.payments.dto.TransferLimits;
import com.bank.payments.model.Account;
import com.bank.payments.model.ContactChangeRequest.ContactType;
import com.bank.payments.model.ContactChangeRequest.RequestStatus;
import com.bank.payments.model.CustomerAuditLog.AuditAction;
import com.bank.payments.model.Transaction;
import com.bank.payments.model.Transaction.TransactionStatus;
import com.bank.payments.repository.ContactChangeRequestRepository;
import com.bank.payments.repository.CustomerAuditLogRepository;
import com.bank.payments.service.AccountService;
import com.bank.payments.service.CustomerService;
import com.bank.payments.service.TransactionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// The only assistant class that reads banking data. Everything it returns may be sent to the AI
// service, so it returns only view records: no names, contact details or ids, and no digit of any
// account number. The customer's own accounts are named by type (at most one per type); other parties
// get per-question labels from PayeeLabels. customerId must be the logged-in customer's.
@Service
@Transactional(readOnly = true)
public class AssistantDataService {

    private static final Set<AuditAction> CONTACT_CHANGES = EnumSet.of(AuditAction.EMAIL_CHANGED, AuditAction.PHONE_CHANGED);
    // Account numbers are 12 digits (AccountService.generateAccountNumber)
    private static final Pattern FULL_NUMBER = Pattern.compile("(?<!\\d)\\d{12}(?!\\d)");
    // A group of exactly 4 digits that isn't part of an amount (7788.00, 7,788), a date or a time
    private static final Pattern FOUR_DIGITS = Pattern.compile("(?<![\\d.,/:-])\\d{4}(?![\\d.,/:-])");

    private final AccountService accountService;
    private final TransactionService transactionService;
    private final CustomerService customerService;
    private final CustomerAuditLogRepository auditLogRepository;
    private final ContactChangeRequestRepository contactChangeRepository;

    public AssistantDataService(AccountService accountService, TransactionService transactionService,
                                CustomerService customerService, CustomerAuditLogRepository auditLogRepository,
                                ContactChangeRequestRepository contactChangeRepository) {
        this.accountService = accountService;
        this.transactionService = transactionService;
        this.customerService = customerService;
        this.auditLogRepository = auditLogRepository;
        this.contactChangeRepository = contactChangeRepository;
    }

    // ---------- Accounts ----------

    public List<AccountView> getAccounts(Long customerId) {
        return accountService.getAccountsByCustomer(customerId).stream()
                .map(account -> new AccountView(account.getAccountType(), account.getBalance()))
                .toList();
    }

    public boolean hasAccountType(Long customerId, String accountType) {
        return accountService.getAccountsByCustomer(customerId).stream()
                .anyMatch(account -> account.getAccountType().equals(accountType));
    }

    // For the older endpoint, which receives a full account number: its type, if it is the customer's own
    public Optional<String> getOwnAccountType(Long customerId, String accountNumber) {
        return accountService.getAccountsByCustomer(customerId).stream()
                .filter(account -> account.getAccountNumber().equals(accountNumber))
                .map(Account::getAccountType)
                .findFirst();
    }

    // ---------- Transactions ----------

    // Newest first. A transfer between two of the customer's own accounts appears once for each.
    public List<TransactionView> getTransactions(Long customerId, TransactionFilter filter, PayeeLabels labels) {
        List<Account> own = accountService.getAccountsByCustomer(customerId);
        String payeeAccount = filter.payee() == null ? null
                : labels.accountNumberFor(filter.payee()).orElseThrow(UnknownPayeeException::new);
        return rows(own, filter)
                .filter(row -> payeeAccount == null || row.counterparty() != null
                        && row.counterparty().getAccountNumber().equals(payeeAccount))
                .sorted(Comparator.comparing(Row::time).reversed())
                // Labels are given out here, in the order the customer will see the rows
                .map(row -> view(row, own, labels))
                .toList();
    }

    public List<SpendingSummaryView> getSpendingSummary(Long customerId, String accountType,
                                                        LocalDate fromDate, LocalDate toDate, PayeeLabels labels) {
        List<Account> own = accountService.getAccountsByCustomer(customerId);
        TransactionFilter filter = new TransactionFilter(accountType, fromDate, toDate, null, null, null);
        return ownAccounts(own, accountType).stream()
                .map(account -> summarize(account, rows(List.of(account), filter)
                        .filter(row -> TransactionStatus.SUCCESS.name().equals(row.status()))
                        .sorted(Comparator.comparing(Row::time).reversed())
                        .map(row -> view(row, own, labels))
                        .toList()))
                .toList();
    }

    // ---------- Limits and security ----------

    public List<LimitsView> getTransferLimits(Long customerId) {
        return accountService.getAccountsByCustomer(customerId).stream()
                .map(account -> {
                    TransferLimits limits = accountService.getTransferLimits(account);
                    return new LimitsView(account.getAccountType(), limits.dailyLimit(), limits.sentToday(),
                            limits.remainingToday(), limits.coolingPeriodUntil(), limits.coolingPeriodLimit());
                })
                .toList();
    }

    // Contact changes in the last 12 months, open change requests and the cooling period.
    // Types and dates only: the old and new email or phone number are never read into a view.
    public SecurityActivityView getSecurityActivity(Long customerId) {
        LocalDateTime now = LocalDateTime.now();
        List<SecurityEventView> changes = auditLogRepository.findByCustomer_CustomerIdOrderByChangedAtDesc(customerId)
                .stream()
                .filter(entry -> CONTACT_CHANGES.contains(entry.getAction()))
                .filter(entry -> entry.getChangedAt() != null && entry.getChangedAt().isAfter(now.minusMonths(12)))
                .map(entry -> new SecurityEventView(entry.getAction().name(), entry.getChangedAt().toLocalDate()))
                .toList();
        List<PendingChangeView> pending = Arrays.stream(ContactType.values())
                .flatMap(type -> contactChangeRepository
                        .findByCustomer_CustomerIdAndContactTypeAndStatus(customerId, type, RequestStatus.PENDING)
                        .stream())
                .filter(request -> request.getExpiresAt().isAfter(now))
                .map(request -> new PendingChangeView(request.getContactType().name(), request.getExpiresAt()))
                .toList();
        LocalDateTime coolingUntil = accountService.getCoolingPeriodEnd(customerService.findCustomerById(customerId));
        return new SecurityActivityView(changes, pending, coolingUntil);
    }

    // ---------- The question itself ----------

    // Removes account digits the customer typed, before the question goes to the model:
    // - a full account number becomes "your Savings account", a payee label, or "an account number"
    // - 4 digits that end one of the customer's accounts become "your Savings account"
    // - 4 digits that end an account the customer has transacted with become its payee label
    // Other digits (amounts, dates, 4 digits that match nothing) are left as typed.
    public String removeAccountDigits(Long customerId, String question, PayeeLabels labels) {
        List<Account> own = accountService.getAccountsByCustomer(customerId);
        Set<String> counterparties = rows(own, new TransactionFilter(null, null, null, null, null, null))
                .map(Row::counterparty)
                .filter(account -> account != null && ownType(own, account.getAccountNumber()) == null)
                .map(Account::getAccountNumber)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        String result = replace(FULL_NUMBER, question, number -> {
            String type = ownType(own, number);
            if (type != null) {
                return "your " + typeName(type) + " account";
            }
            return counterparties.contains(number) ? labels.labelFor(number) : "an account number";
        });
        return replace(FOUR_DIGITS, result, digits -> {
            String type = own.stream().filter(a -> a.getAccountNumber().endsWith(digits))
                    .map(Account::getAccountType).findFirst().orElse(null);
            if (type != null) {
                return "your " + typeName(type) + " account";
            }
            List<String> matches = counterparties.stream().filter(number -> number.endsWith(digits))
                    .map(labels::labelFor).toList();
            return matches.isEmpty() ? digits : String.join(" or ", matches);
        });
    }

    // ---------- Building views ----------

    // A transaction seen from one of the customer's own accounts; counterparty is the full entity and
    // never leaves this class
    private record Row(LocalDateTime time, String accountType, String type, String direction,
                       BigDecimal amount, Account counterparty, String status) {
    }

    private Stream<Row> rows(List<Account> own, TransactionFilter filter) {
        return ownAccounts(own, filter.accountType()).stream()
                .flatMap(account -> transactionService.getTransactionsByAccount(account.getAccountNumber()).stream()
                        .filter(t -> t.getTransactionTime() != null)
                        .map(t -> row(account, t)))
                .filter(row -> matches(row, filter));
    }

    private static Row row(Account account, Transaction t) {
        boolean debit = t.getFromAccount() != null
                && t.getFromAccount().getAccountNumber().equals(account.getAccountNumber());
        return new Row(t.getTransactionTime(), account.getAccountType(), t.getTransactionType().name(),
                debit ? "DEBIT" : "CREDIT", t.getAmount(), debit ? t.getToAccount() : t.getFromAccount(),
                t.getStatus().name());
    }

    private static TransactionView view(Row row, List<Account> own, PayeeLabels labels) {
        String counterparty = null;
        if (row.counterparty() != null) {
            String number = row.counterparty().getAccountNumber();
            String type = ownType(own, number);
            counterparty = type != null ? "your " + typeName(type) + " account" : labels.labelFor(number);
        }
        return new TransactionView(row.time(), row.accountType(), row.type(), row.direction(), row.amount(),
                counterparty, row.status());
    }

    private static List<Account> ownAccounts(List<Account> own, String accountType) {
        if (accountType == null) {
            return own;
        }
        List<Account> matches = own.stream().filter(a -> a.getAccountType().equals(accountType)).toList();
        if (matches.isEmpty()) {
            throw new UnknownAccountException(accountType);
        }
        return matches;
    }

    private static boolean matches(Row row, TransactionFilter filter) {
        LocalDate date = row.time().toLocalDate();
        return (filter.fromDate() == null || !date.isBefore(filter.fromDate()))
                && (filter.toDate() == null || !date.isAfter(filter.toDate()))
                && (filter.type() == null || filter.type().equals(row.type()))
                // compareTo, because equals treats 250 and 250.00 as different
                && (filter.amount() == null || filter.amount().compareTo(row.amount()) == 0);
    }

    private static SpendingSummaryView summarize(Account account, List<TransactionView> transactions) {
        return new SpendingSummaryView(account.getAccountType(),
                total(transactions, "CREDIT"),
                total(transactions, "DEBIT"),
                transactions.stream().collect(
                        Collectors.groupingBy(TransactionView::type, TreeMap::new, Collectors.counting())),
                transactions.stream().max(Comparator.comparing(TransactionView::amount)).orElse(null));
    }

    private static BigDecimal total(List<TransactionView> transactions, String direction) {
        return transactions.stream()
                .filter(t -> direction.equals(t.direction()))
                .map(TransactionView::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String ownType(List<Account> own, String accountNumber) {
        return own.stream().filter(a -> a.getAccountNumber().equals(accountNumber))
                .map(Account::getAccountType).findFirst().orElse(null);
    }

    // "SAVINGS" -> "Savings"
    static String typeName(String accountType) {
        String lower = accountType.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String replace(Pattern pattern, String text, java.util.function.Function<String, String> with) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(result, Matcher.quoteReplacement(with.apply(matcher.group())));
        }
        return matcher.appendTail(result).toString();
    }
}
