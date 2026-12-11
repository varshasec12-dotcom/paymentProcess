package com.bank.payments.assistant.data;

import java.time.LocalDate;

// A contact change: what kind and when. Never the old or new email or phone number.
public record SecurityEventView(String action, LocalDate date) {
}
