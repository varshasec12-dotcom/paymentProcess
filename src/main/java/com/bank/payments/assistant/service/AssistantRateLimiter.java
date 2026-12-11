package com.bank.payments.assistant.service;

import com.bank.payments.assistant.config.AssistantProperties;
import com.bank.payments.assistant.exception.AssistantRateLimitException;
import com.bank.payments.assistant.exception.AssistantUnavailableException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

// Counts are kept in memory, so they start again when the app restarts
@Component
public class AssistantRateLimiter {

    private static final Duration WINDOW = Duration.ofHours(1);

    private final AssistantProperties properties;
    private final Clock clock;
    private final Map<Long, Deque<Instant>> askedByCustomer = new HashMap<>();
    private LocalDate day;
    private int askedToday;

    @Autowired
    public AssistantRateLimiter(AssistantProperties properties) {
        this(properties, Clock.systemDefaultZone());
    }

    AssistantRateLimiter(AssistantProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    // Counts one question, or throws if a limit is reached. A refused question is not counted.
    public synchronized void acquire(Long customerId) {
        Instant now = clock.instant();
        Deque<Instant> asked = askedByCustomer.computeIfAbsent(customerId, id -> new ArrayDeque<>());
        while (!asked.isEmpty() && !asked.peekFirst().isAfter(now.minus(WINDOW))) {
            asked.removeFirst();
        }
        if (asked.size() >= properties.questionsPerHour()) {
            throw new AssistantRateLimitException("You have asked " + properties.questionsPerHour()
                    + " questions in the last hour. Please try again later.");
        }

        LocalDate today = LocalDate.now(clock);
        if (!today.equals(day)) {
            day = today;
            askedToday = 0;
        }
        if (askedToday >= properties.questionsPerDay()) {
            throw new AssistantUnavailableException("The assistant is busy, please try again later.");
        }

        asked.addLast(now);
        askedToday++;
    }
}
