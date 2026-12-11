package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.TransactionView;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecurringTransfersTest {

    private static TransactionView transfer(String to, String amount, String date) {
        return transfer(to, amount, date, "DEBIT", "SUCCESS");
    }

    private static TransactionView transfer(String to, String amount, String date, String direction, String status) {
        return new TransactionView(LocalDate.parse(date).atTime(10, 0), "SAVINGS", "TRANSFER", direction,
                new BigDecimal(amount), to, status);
    }

    @Test
    void similarTransfersInThreeMonthsAreRecurring() {
        List<RecurringTransfers.Recurring> found = RecurringTransfers.find(List.of(
                transfer("Payee 1", "1000.00", "2026-09-01"),
                transfer("Payee 1", "1050.00", "2026-10-01"),
                transfer("Payee 1", "980.00", "2026-11-02")));

        assertThat(found).containsExactly(new RecurringTransfers.Recurring(
                "Payee 1", new BigDecimal("1000.00"), 3, LocalDate.parse("2026-11-02")));
    }

    @Test
    void twoMonthsAreNotEnough() {
        assertThat(RecurringTransfers.find(List.of(
                transfer("Payee 1", "1000.00", "2026-10-01"),
                transfer("Payee 1", "1000.00", "2026-10-15"),
                transfer("Payee 1", "1000.00", "2026-11-01")))).isEmpty();
    }

    @Test
    void differentAmountsAreNotRecurring() {
        assertThat(RecurringTransfers.find(List.of(
                transfer("Payee 1", "1000.00", "2026-09-01"),
                transfer("Payee 1", "200.00", "2026-10-01"),
                transfer("Payee 1", "5000.00", "2026-11-01")))).isEmpty();
    }

    @Test
    void onlySuccessfulOutgoingTransfersCount() {
        assertThat(RecurringTransfers.find(List.of(
                transfer("Payee 1", "1000.00", "2026-09-01"),
                transfer("Payee 1", "1000.00", "2026-10-01", "CREDIT", "SUCCESS"),
                transfer("Payee 1", "1000.00", "2026-11-01", "DEBIT", "FAILED")))).isEmpty();
    }

    @Test
    void eachPayeeIsCheckedSeparately() {
        assertThat(RecurringTransfers.find(List.of(
                transfer("Payee 1", "1000.00", "2026-09-01"),
                transfer("Payee 2", "1000.00", "2026-10-01"),
                transfer("your Current account", "1000.00", "2026-11-01")))).isEmpty();
    }
}
