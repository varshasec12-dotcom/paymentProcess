package com.bank.payments.assistant.service;

import com.bank.payments.assistant.config.AssistantProperties;
import com.bank.payments.assistant.exception.AssistantRateLimitException;
import com.bank.payments.assistant.exception.AssistantUnavailableException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssistantRateLimiterTest {

    private Instant now = Instant.parse("2026-01-15T10:00:00Z");

    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    private AssistantRateLimiter limiter(int perHour, int perDay) {
        return new AssistantRateLimiter(new AssistantProperties(perHour, perDay), clock);
    }

    private static void ask(AssistantRateLimiter limiter, long customerId, int times) {
        for (int i = 0; i < times; i++) {
            limiter.acquire(customerId);
        }
    }

    @Test
    void eleventhQuestionInAnHourIsRefusedForThatCustomerOnly() {
        AssistantRateLimiter limiter = limiter(10, 500);
        ask(limiter, 1, 10);

        assertThatThrownBy(() -> limiter.acquire(1L)).isInstanceOf(AssistantRateLimitException.class);
        assertThatCode(() -> limiter.acquire(2L)).doesNotThrowAnyException();
    }

    @Test
    void questionsAreAllowedAgainAfterAnHour() {
        AssistantRateLimiter limiter = limiter(10, 500);
        ask(limiter, 1, 10);

        now = now.plus(Duration.ofMinutes(59));
        assertThatThrownBy(() -> limiter.acquire(1L)).isInstanceOf(AssistantRateLimitException.class);

        now = now.plus(Duration.ofMinutes(1));
        assertThatCode(() -> limiter.acquire(1L)).doesNotThrowAnyException();
    }

    @Test
    void dailyCapIsSharedByAllCustomersAndResetsTheNextDay() {
        AssistantRateLimiter limiter = limiter(10, 3);
        ask(limiter, 1, 2);
        ask(limiter, 2, 1);

        assertThatThrownBy(() -> limiter.acquire(3L)).isInstanceOf(AssistantUnavailableException.class)
                .hasMessage("The assistant is busy, please try again later.");

        now = now.plus(Duration.ofDays(1));
        assertThatCode(() -> limiter.acquire(3L)).doesNotThrowAnyException();
    }
}
