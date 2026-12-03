package com.bank.payments.dto;

import com.bank.payments.model.Account;
import com.bank.payments.model.Transaction;
import com.bank.payments.model.Transaction.TransactionStatus;
import com.bank.payments.model.Transaction.TransactionType;
import com.bank.payments.util.MaskingUtil;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// One line of an account's statement, seen from that account's side. The other party is shown
// only as an account number (masked for customers), never with their name or contact details.
public record TransactionResponse(
        Long transactionId,
        TransactionType type,
        Direction direction,
        BigDecimal amount,
        String counterpartyAccount,
        LocalDateTime transactionTime,
        TransactionStatus status
) {

    public enum Direction {
        DEBIT,
        CREDIT
    }

    public static TransactionResponse from(Transaction transaction, String viewedAccountNumber, boolean admin) {
        Account from = transaction.getFromAccount();
        Account to = transaction.getToAccount();
        boolean debit = from != null && from.getAccountNumber().equals(viewedAccountNumber);
        Account counterparty = debit ? to : from;

        String counterpartyAccount = null;
        if (counterparty != null) {
            counterpartyAccount = admin
                    ? counterparty.getAccountNumber()
                    : MaskingUtil.maskAccountNumber(counterparty.getAccountNumber());
        }

        return new TransactionResponse(
                transaction.getTransactionId(),
                transaction.getTransactionType(),
                debit ? Direction.DEBIT : Direction.CREDIT,
                transaction.getAmount(),
                counterpartyAccount,
                transaction.getTransactionTime(),
                transaction.getStatus());
    }
}
