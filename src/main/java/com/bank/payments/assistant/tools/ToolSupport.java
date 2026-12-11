package com.bank.payments.assistant.tools;

import com.bank.payments.assistant.data.UnknownAccountException;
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

    private ToolSupport() {
    }

    // The logged-in customer, put there by AssistantService. Never sent to the model.
    static Long customerId(ToolContext context) {
        return (Long) context.getContext().get(AccountTools.CUSTOMER_ID);
    }

    // Runs a tool. Problems become a short text the model can react to; the details of an unexpected
    // error stay in our log, because whatever a tool returns or throws is sent to the AI service.
    static String run(String tool, Supplier<String> body) {
        long start = System.nanoTime();
        try {
            return body.get();
        } catch (IllegalArgumentException | UnknownAccountException e) {
            return e.getMessage();
        } catch (RuntimeException e) {
            log.warn("Assistant tool {} failed", tool, e);
            return "This information is not available right now.";
        } finally {
            log.debug("Assistant tool {} took {} ms", tool, (System.nanoTime() - start) / 1_000_000);
        }
    }

    static String last4(String value) {
        if (isBlank(value)) {
            return null;
        }
        if (!value.trim().matches("[0-9]{4}")) {
            throw new IllegalArgumentException("accountLast4 must be exactly 4 digits.");
        }
        return value.trim();
    }

    static LocalDate date(String name, String value) {
        if (isBlank(value)) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(name + " must be a date like 2026-01-31.");
        }
    }

    static void checkRange(LocalDate from, LocalDate to, long maxDays) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("fromDate and toDate are required.");
        }
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("fromDate must not be after toDate.");
        }
        if (ChronoUnit.DAYS.between(from, to) > maxDays) {
            throw new IllegalArgumentException("The dates can be at most " + maxDays + " days apart.");
        }
    }

    static String type(String value) {
        if (isBlank(value)) {
            return null;
        }
        String type = value.trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(type)) {
            throw new IllegalArgumentException("type must be DEPOSIT, WITHDRAW or TRANSFER.");
        }
        return type;
    }

    static BigDecimal amount(String value) {
        if (isBlank(value)) {
            return null;
        }
        // Also keeps out values like 1e999999999, which are too slow to compare
        if (!value.trim().matches("[0-9]{1,17}(\\.[0-9]{1,2})?")) {
            throw new IllegalArgumentException("amount must be a number like 250 or 250.50.");
        }
        return new BigDecimal(value.trim());
    }

    static String money(BigDecimal amount) {
        return "INR " + amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
