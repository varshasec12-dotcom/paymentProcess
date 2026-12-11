package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.TransactionView;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

// Finds transfers that repeat: to the same payee, with similar amounts, in at least MIN_MONTHS different months
final class RecurringTransfers {

    static final int MIN_MONTHS = 3;
    // "Similar" = within 10% of the usual (median) amount
    private static final BigDecimal TOLERANCE = new BigDecimal("0.10");

    // payee: "Payee 1" or "your Current account"
    record Recurring(String payee, BigDecimal usualAmount, int months, LocalDate lastDate) {
    }

    private RecurringTransfers() {
    }

    static List<Recurring> find(List<TransactionView> transactions) {
        Map<String, List<TransactionView>> byCounterparty = transactions.stream()
                .filter(t -> "TRANSFER".equals(t.type()) && "DEBIT".equals(t.direction())
                        && "SUCCESS".equals(t.status()) && t.counterpartyLabel() != null)
                .collect(Collectors.groupingBy(TransactionView::counterpartyLabel));
        return byCounterparty.entrySet().stream()
                .map(entry -> recurring(entry.getKey(), entry.getValue()))
                .filter(r -> r != null)
                .sorted(Comparator.comparing(Recurring::lastDate).reversed())
                .toList();
    }

    private static Recurring recurring(String counterparty, List<TransactionView> transfers) {
        BigDecimal usual = median(transfers);
        BigDecimal allowed = usual.multiply(TOLERANCE);
        List<TransactionView> similar = transfers.stream()
                .filter(t -> t.amount().subtract(usual).abs().compareTo(allowed) <= 0)
                .toList();
        int months = (int) similar.stream().map(t -> YearMonth.from(t.time())).distinct().count();
        if (months < MIN_MONTHS) {
            return null;
        }
        LocalDate last = similar.stream().map(t -> t.time().toLocalDate()).max(LocalDate::compareTo).orElseThrow();
        return new Recurring(counterparty, usual.setScale(2, RoundingMode.HALF_UP), months, last);
    }

    private static BigDecimal median(List<TransactionView> transfers) {
        List<BigDecimal> amounts = transfers.stream().map(TransactionView::amount).sorted().toList();
        int middle = amounts.size() / 2;
        return amounts.size() % 2 == 1
                ? amounts.get(middle)
                : amounts.get(middle - 1).add(amounts.get(middle)).divide(BigDecimal.TWO, 2, RoundingMode.HALF_UP);
    }
}
