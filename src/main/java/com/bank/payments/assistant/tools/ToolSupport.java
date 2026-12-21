package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.PayeeLabels;
import com.bank.payments.assistant.data.UnknownAccountException;
import com.bank.payments.assistant.data.UnknownPayeeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

// Shared by the tool classes: who is asking, parameter checks, formatting and error handling
final class ToolSupport {

    private static final Logger log = LoggerFactory.getLogger(ToolSupport.class);

    private static final Set<String> TYPES = Set.of("DEPOSIT", "WITHDRAW", "TRANSFER");
    private static final Set<String> ACCOUNT_TYPES = Set.of("SAVINGS", "CURRENT", "SALARY");

    private ToolSupport() {
    }

    // A parameter the model got wrong. Its message is written here, so it is safe to send to the model.
    static final class BadParameterException extends RuntimeException {
        BadParameterException(String message) {
            super(message);
        }
    }

    // The logged-in customer, put there by AssistantService. Never sent to the model.
    static Long customerId(ToolContext context) {
        return (Long) context.getContext().get(AccountTools.CUSTOMER_ID);
    }

    // This question's payee labels, put there by AssistantService. Never sent to the model.
    static PayeeLabels payeeLabels(ToolContext context) {
        return (PayeeLabels) context.getContext().get(AccountTools.PAYEE_LABELS);
    }

    // Runs a tool. Whatever a tool returns is sent to the AI service, so only messages written by the
    // assistant code go back; the details of anything unexpected stay in our log.
    static String run(String tool, Supplier<String> body) {
        long start = System.nanoTime();
        try {
            return body.get();
        } catch (BadParameterException | UnknownAccountException | UnknownPayeeException e) {
            return e.getMessage();
        } catch (RuntimeException e) {
            log.warn("Assistant tool {} failed", tool, e);
            return "This information is not available right now.";
        } finally {
            log.debug("Assistant tool {} took {} ms", tool, (System.nanoTime() - start) / 1_000_000);
        }
    }

    static String accountType(String value) {
        if (isBlank(value)) {
            return null;
        }
        String type = value.trim().toUpperCase(Locale.ROOT);
        if (!ACCOUNT_TYPES.contains(type)) {
            throw new BadParameterException("accountType must be SAVINGS, CURRENT or SALARY.");
        }
        return type;
    }

    // Returns the label as the model knows it: "payee 01" -> "Payee 1"
    static String payee(String value) {
        if (isBlank(value)) {
            return null;
        }
        require(value.trim().matches("(?i)payee\\s*[0-9]{1,4}"),
                "payee must be a label from an earlier tool result, like Payee 1.");
        return "Payee " + Integer.parseInt(value.replaceAll("\\D", ""));
    }

    static LocalDate date(String name, String value) {
        if (isBlank(value)) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new BadParameterException(name + " must be a date like 2026-01-31.");
        }
    }

    // A checked date range. With both dates left out it is this month up to today, the period customers
    // ask about most, so a model that skips the dates still gets an answer.
    record Period(LocalDate from, LocalDate to) {
    }

    static Period period(String fromDate, String toDate, long maxDays) {
        LocalDate from = date("fromDate", fromDate);
        LocalDate to = date("toDate", toDate);
        if (from == null && to == null) {
            LocalDate today = LocalDate.now();
            return new Period(today.withDayOfMonth(1), today);
        }
        require(from != null && to != null, "Give both fromDate and toDate, or neither.");
        require(!from.isAfter(to), "fromDate must not be after toDate.");
        require(ChronoUnit.DAYS.between(from, to) <= maxDays, "The dates can be at most " + maxDays + " days apart.");
        return new Period(from, to);
    }

    static String type(String value) {
        if (isBlank(value)) {
            return null;
        }
        String type = value.trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(type)) {
            throw new BadParameterException("type must be DEPOSIT, WITHDRAW or TRANSFER.");
        }
        return type;
    }

    static BigDecimal amount(String value) {
        if (isBlank(value)) {
            return null;
        }
        // Also keeps out values like 1e999999999, which are too slow to compare
        if (!value.trim().matches("[0-9]{1,17}(\\.[0-9]{1,2})?")) {
            throw new BadParameterException("amount must be a number like 250 or 250.50.");
        }
        return new BigDecimal(value.trim());
    }

    static String money(BigDecimal amount) {
        return "INR " + amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    // "SAVINGS" -> "Savings account"
    static String account(String accountType) {
        String lower = accountType.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1) + " account";
    }

    static void require(boolean condition, String message) {
        if (!condition) {
            throw new BadParameterException(message);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
