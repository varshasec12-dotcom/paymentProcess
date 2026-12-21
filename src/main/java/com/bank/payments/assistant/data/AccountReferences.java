package com.bank.payments.assistant.data;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// The account digits a customer typed in a question, handled before it goes to the model. No database
// access: AssistantDataService passes in the customer's own accounts and the accounts they have
// transacted with.
//
// Full 12-digit numbers are always replaced. A group of 4 digits is replaced when it:
// - ends one of the customer's own accounts, unless it looks like a year or an amount, or
// - follows an account word (account, a/c, acct, ending, ending in, payee) and ends a counterparty;
//   with no match it becomes "an account you have no transactions with", or
// - follows "from" or "to" and ends a counterparty (with no match it is left as typed, because
//   "up to 5000" or "from 2025" are rarely account numbers).
// Account words are replaced together with the digits ("account ending 5173" -> "Payee 1");
// "from" and "to" stay ("from Payee 1"). When unclear, the digits are left as typed.
//
// Before that, unclearDigits finds 4-digit groups that match an account but have no context, so the
// customer can be asked "Do you mean the account ending ••5173?". Their answer comes back as
// confirmed (treated as if an account word came first) or denied (left as typed). And
// hasWrongLengthNumber finds numbers that look like a mistyped account number.
final class AccountReferences {

    static final String UNKNOWN = "an account you have no transactions with";

    // Account numbers are 12 digits (AccountService.generateAccountNumber)
    private static final Pattern FULL_NUMBER = Pattern.compile("(?<!\\d)\\d{12}(?!\\d)");
    // A whole run of digits that isn't part of an amount (7788.00, 7,788), a date (2026-05-17, 17/05/2026) or
    // a time (10:30). A full stop or comma next to it is fine when no digit is on its other side, as in
    // "no.7391" or "account 7391."
    private static final Pattern DIGIT_RUN = Pattern.compile("(?<!\\d[.,])(?<![\\d/:-])\\d+(?![\\d/:-]|[.,]\\d)");

    // Words naming an account, right before the digits. Replaced together with them.
    private static final Pattern ACCOUNT_WORDS = Pattern.compile(
            "(?i)(?:(?:\\b(?:account|acct|payee)|\\ba/c)(?:\\s*(?:number|no\\.?|#))?(?:\\s+ending(?:\\s+in)?)?"
                    + "|\\bending(?:\\s+in)?)\\s*$");
    // Weaker: often about amounts or dates too. Kept in the question.
    private static final Pattern FROM_OR_TO = Pattern.compile("(?i)\\b(?:from|to)\\s*$");
    // Before a mistyped account number: the account words and "from" / "to"
    private static final Pattern WRONG_LENGTH_WORDS = Pattern.compile(
            "(?i)(?:\\b(?:account|acct|payee|from|to)|\\ba/c|\\bending(?:\\s+in)?)(?:\\s*(?:number|no\\.?|#))?\\s*$");

    // ₹ is the rupee sign
    private static final Pattern CURRENCY_BEFORE = Pattern.compile("(?i)(?:\\binr|\\brs\\.?|₹|\\brupees?)\\s*$");
    private static final Pattern CURRENCY_AFTER = Pattern.compile("(?i)^\\s*(?:rupees?\\b|inr\\b|rs\\b|₹)");
    private static final Pattern YEAR_WORD_BEFORE = Pattern.compile("(?i)\\b(?:in|of|year|" + months() + ")\\s*$");
    private static final Pattern YEAR_WORD_AFTER = Pattern.compile("(?i)^\\s*(?:year\\b|(?:" + months() + ")\\b)");

    private AccountReferences() {
    }

    // ownTypeByNumber: the customer's own accounts (number -> type); counterparties: other accounts the
    // customer has transacted with, in the order labels should be given out.
    // confirmed / denied: 4-digit groups the customer said are / are not an account, after
    // unclearDigits asked about them.
    static String replace(String question, Map<String, String> ownTypeByNumber, Set<String> counterparties,
                          PayeeLabels labels, Set<String> confirmed, Set<String> denied) {
        String result = replace(FULL_NUMBER, question, (number, context) -> {
            String type = ownTypeByNumber.get(number);
            return type != null ? own(type) : counterparties.contains(number) ? labels.labelFor(number) : UNKNOWN;
        });
        return replace(DIGIT_RUN, result, (digits, context) -> {
            Kind kind = kind(digits, context);
            if (kind == Kind.OTHER || kind == Kind.NO_CONTEXT && denied.contains(digits)) {
                return null;
            }
            List<String> ownTypes = ownTypeByNumber.entrySet().stream()
                    .filter(e -> e.getKey().endsWith(digits)).map(e -> own(e.getValue())).toList();
            if (!ownTypes.isEmpty()) {
                // One account per type, and own numbers share a prefix, so this is normally one type
                return String.join(" or ", ownTypes);
            }
            boolean accountWords = kind == Kind.ACCOUNT_WORDS || confirmed.contains(digits);
            if (!accountWords && kind != Kind.FROM_OR_TO) {
                return null;
            }
            List<String> matches = counterparties.stream().filter(n -> n.endsWith(digits))
                    .map(labels::labelFor).toList();
            return !matches.isEmpty() ? String.join(" or ", matches) : accountWords ? UNKNOWN : null;
        });
    }

    // 4-digit groups worth asking the customer about, in order and without repeats: they end one of the
    // customer's own accounts or a counterparty, but nothing around them says whether they are an
    // account ("What about 5173?"). Groups in `answered` were already asked about.
    static List<String> unclearDigits(String question, Map<String, String> ownTypeByNumber,
                                      Set<String> counterparties, Set<String> answered) {
        Set<String> unclear = new LinkedHashSet<>();
        replace(DIGIT_RUN, question, (digits, context) -> {
            if (!answered.contains(digits) && kind(digits, context) == Kind.NO_CONTEXT
                    && (endsAny(ownTypeByNumber.keySet(), digits) || endsAny(counterparties, digits))) {
                unclear.add(digits);
            }
            return null;
        });
        return List.copyOf(unclear);
    }

    // A number that looks like a mistyped account number: 5 to 11, or 13 or more digits, after an account
    // word ("from 12345", "account no. 1234567"), or 9 or more digits anywhere (also catches phone numbers).
    // Never part of an amount, date or time, or next to INR, Rs, the rupee sign or "rupees", so
    // "Did I send 25000?" is fine.
    static boolean hasWrongLengthNumber(String question) {
        boolean[] found = {false};
        replace(DIGIT_RUN, question, (digits, context) -> {
            int length = digits.length();
            found[0] |= length >= 5 && length != 12 && !looksLikeAmount(context)
                    && (length >= 9 || WRONG_LENGTH_WORDS.matcher(context.before()).find());
            return null;
        });
        return found[0];
    }

    // ---------- Context checks ----------

    // What the words around a group of 4 digits say it is. OTHER: an amount, a year, or not 4 digits.
    private enum Kind { OTHER, ACCOUNT_WORDS, FROM_OR_TO, NO_CONTEXT }

    // "ending in 2026" is an account, not a year, so account words are checked before years
    private static Kind kind(String digits, Context context) {
        if (digits.length() != 4 || looksLikeAmount(context)) {
            return Kind.OTHER;
        }
        if (context.accountWordsStart() >= 0) {
            return Kind.ACCOUNT_WORDS;
        }
        if (looksLikeYear(digits, context)) {
            return Kind.OTHER;
        }
        return FROM_OR_TO.matcher(context.before()).find() ? Kind.FROM_OR_TO : Kind.NO_CONTEXT;
    }

    private static boolean looksLikeAmount(Context context) {
        return CURRENCY_BEFORE.matcher(context.before()).find() || CURRENCY_AFTER.matcher(context.after()).find();
    }

    // 1900 to 2100 next to a month name, "in", "year" or "of"
    private static boolean looksLikeYear(String digits, Context context) {
        int value = Integer.parseInt(digits);
        return value >= 1900 && value <= 2100 && (YEAR_WORD_BEFORE.matcher(context.before()).find()
                || YEAR_WORD_AFTER.matcher(context.after()).find());
    }

    private static boolean endsAny(Set<String> numbers, String digits) {
        return numbers.stream().anyMatch(n -> n.endsWith(digits));
    }

    private static String months() {
        return "january|february|march|april|may|june|july|august|september|october|november|december"
                + "|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec";
    }

    // How the customer's own account is named to the model, here and in the tool results
    static String own(String type) {
        return "your " + AssistantDataService.typeName(type) + " account";
    }

    // ---------- Replacing ----------

    // The text before one match (since the previous replacement), the text after it, and where account
    // words right before it start in `before` (-1 if there are none)
    private record Context(String before, String after, int accountWordsStart) {
    }

    // replacer returns the replacement, or null to leave the digits as typed. When a replacement is made,
    // account words right before the digits are replaced too.
    private static String replace(Pattern pattern, String text, BiFunction<String, Context, String> replacer) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder result = new StringBuilder();
        int cursor = 0;
        while (matcher.find()) {
            String before = text.substring(cursor, matcher.start());
            Matcher words = ACCOUNT_WORDS.matcher(before);
            int wordsStart = words.find() ? words.start() : -1;
            String replacement = replacer.apply(matcher.group(),
                    new Context(before, text.substring(matcher.end()), wordsStart));
            if (replacement != null) {
                result.append(before, 0, wordsStart >= 0 ? wordsStart : before.length()).append(replacement);
                cursor = matcher.end();
            }
        }
        return result.append(text.substring(cursor)).toString();
    }
}
