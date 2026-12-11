package com.bank.payments.assistant.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

// questionsPerHour is per customer; questionsPerDay is for the whole app, to cap the cost
@ConfigurationProperties("payments.assistant")
public record AssistantProperties(int questionsPerHour, int questionsPerDay) {
}
