package com.bank.payments.assistant.api;

import com.bank.payments.IntegrationTest;
import com.bank.payments.assistant.exception.AssistantRateLimitException;
import com.bank.payments.assistant.exception.AssistantUnavailableException;
import com.bank.payments.assistant.service.AssistantRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// The chat model is mocked, so these tests need no API key and no network
class AssistantEndpointTest extends IntegrationTest {

    private static final String PASSWORD = "Sathya@123";

    @MockitoBean
    private ChatModel chatModel;

    @MockitoBean
    private AssistantRateLimiter rateLimiter;

    private MockHttpSession session;

    @BeforeEach
    void logIn() throws Exception {
        createCustomer("owner@example.com", "9876543210", PASSWORD);
        session = new MockHttpSession();
        mockMvc.perform(post("/api/auth/login").param("email", "owner@example.com").param("password", PASSWORD)
                        .session(session).with(csrf()))
                .andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder ask(String question) {
        return post("/api/assistant/ask").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"" + question + "\"}");
    }

    @Test
    void answersTheQuestion() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage("You have no accounts.")))));

        mockMvc.perform(ask("What is my balance?").session(session).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("You have no accounts."));
    }

    @Test
    void needsLogin() throws Exception {
        mockMvc.perform(ask("Hi").with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void needsCsrfToken() throws Exception {
        mockMvc.perform(ask("Hi").session(session)).andExpect(status().isForbidden());
    }

    @Test
    void rejectsBlankAndTooLongQuestions() throws Exception {
        mockMvc.perform(ask(" ").session(session).with(csrf())).andExpect(status().isBadRequest());
        mockMvc.perform(ask("x".repeat(501)).session(session).with(csrf())).andExpect(status().isBadRequest());
    }

    @Test
    void tooManyQuestionsReturns429() throws Exception {
        doThrow(new AssistantRateLimitException("Too many questions.")).when(rateLimiter).acquire(any());

        mockMvc.perform(ask("Hi").session(session).with(csrf()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("Too many questions."));
    }

    @Test
    void dailyCapReturns503() throws Exception {
        doThrow(new AssistantUnavailableException("The assistant is busy, please try again later."))
                .when(rateLimiter).acquire(any());

        mockMvc.perform(ask("Hi").session(session).with(csrf()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("The assistant is busy, please try again later."));
    }

    @Test
    void modelFailureReturns503WithoutDetails() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("invalid key sk-123"));

        mockMvc.perform(ask("Hi").session(session).with(csrf()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message")
                        .value("The assistant is not available right now. Please try again later."));
    }
}
