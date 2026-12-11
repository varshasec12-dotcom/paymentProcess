package com.bank.payments.assistant.data;

import java.time.LocalDateTime;

// A contact change waiting for its OTP: EMAIL or PHONE, and when it expires
public record PendingChangeView(String contactType, LocalDateTime expiresAt) {
}
