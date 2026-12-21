package com.bank.payments.assistant.api;

import com.bank.payments.IntegrationTest;
import com.bank.payments.assistant.exception.AssistantRateLimitException;
import com.bank.payments.assistant.exception.AssistantUnavailableException;
import com.bank.payments.assistant.service.AssistantRateLimiter;
import com.bank.payments.model.Account;
import com.bank.payments.model.Customer;
import com.bank.payments.model.Transaction.TransactionType;
import com.bank.payments.repository.AccountRepository;
import com.bank.payments.service.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransactionService transactionService;

    private MockHttpSession session;
    private Customer owner;

    @BeforeEach
    void logIn() throws Exception {
        owner = createCustomer("owner@example.com", "9876543210", PASSWORD);
        session = new MockHttpSession();
        mockMvc.perform(post("/api/auth/login").param("email", "owner@example.com").param("password", PASSWORD)
                        .session(session).with(csrf()))
                .andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder askJson(String json) {
        return post("/api/assistant/ask").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private MockHttpServletRequestBuilder ask(String question) {
        return askJson("{\"question\": \"" + question + "\"}");
    }

    @Test
    void answersTheQuestion() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage("You have no accounts.")))));

        mockMvc.perform(ask("What is my balance?").session(session).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("You have no accounts."));
    }

    private MockHttpServletRequestBuilder ask(String question, String accountType) {
        return askJson("{\"question\": \"" + question + "\", \"accountType\": \"" + accountType + "\"}");
    }

    private void modelAnswers(String text) {
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    private String sentToModel() {
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        return prompt.getValue().getContents();
    }

    @Test
    void chosenAccountIsPassedToTheModelByTypeOnly() throws Exception {
        accountRepository.save(new Account(owner, "100000007391", "SAVINGS", new BigDecimal("10.00")));
        modelAnswers("INR 10.00");

        mockMvc.perform(ask("What is my balance?", "savings").session(session).with(csrf()))
                .andExpect(status().isOk());

        assertThat(sentToModel()).contains("chose their savings account", "accountType=SAVINGS")
                .doesNotContain("100000007391", "7391");
    }

    @Test
    void accountTypeTheCustomerDoesNotHaveCannotBeChosen() throws Exception {
        Customer other = createCustomer("other@example.com", "9876543211", null);
        accountRepository.save(new Account(other, "100000003846", "CURRENT", new BigDecimal("10.00")));

        mockMvc.perform(ask("What is my balance?", "CURRENT").session(session).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("You don't have a current account."));
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void chosenAccountMustBeAnAccountType() throws Exception {
        mockMvc.perform(ask("Hi", "100000007391").session(session).with(csrf()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(ask("Hi", "CHECKING").session(session).with(csrf()))
                .andExpect(status().isBadRequest());
    }

    // The whole round trip: digits typed in the question never reach the model, and the payee label in
    // the model's answer comes back to the customer as the masked number they know
    @Test
    void noAccountDigitsReachTheModelAndPayeesComeBackMasked() throws Exception {
        Account savings = accountRepository.save(
                new Account(owner, "100000007391", "SAVINGS", new BigDecimal("1000.00")));
        Customer other = createCustomer("other@example.com", "9876543211", null);
        Account payee = accountRepository.save(new Account(other, "100000005173", "SAVINGS", BigDecimal.TEN));
        transactionService.recordTransaction(savings, payee, new BigDecimal("250.00"), TransactionType.TRANSFER);
        modelAnswers("Yes, you paid Payee 1. Payee 9 is unknown.");

        String response = mockMvc.perform(ask("Did I pay account ending 5173 from 7391 or 100000005173?")
                        .session(session).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(response).contains("\"answer\":\"Yes, you paid account ••5173. Payee 9 is unknown.\"");

        assertThat(sentToModel()).contains("Did I pay Payee 1 from your Savings account or Payee 1?")
                .doesNotContain("7391", "5173", "100000007391", "100000005173");
    }

    // Unclear digits: the customer is asked first, and the model only gets the question after they answer
    @Test
    void unclearDigitsAreAskedAboutBeforeTheModelSeesTheQuestion() throws Exception {
        Account savings = accountRepository.save(
                new Account(owner, "100000007391", "SAVINGS", new BigDecimal("1000.00")));
        Customer other = createCustomer("other@example.com", "9876543211", null);
        Account payee = accountRepository.save(new Account(other, "100000005173", "SAVINGS", BigDecimal.TEN));
        transactionService.recordTransaction(savings, payee, new BigDecimal("250.00"), TransactionType.TRANSFER);

        mockMvc.perform(ask("What about 5173?").session(session).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Do you mean the account ending ••5173?"))
                .andExpect(jsonPath("$.confirmAccountDigits[0]").value("5173"));
        verify(chatModel, never()).call(any(Prompt.class));
        verify(rateLimiter, never()).acquire(any());

        modelAnswers("Yes, you paid Payee 1.");
        mockMvc.perform(askJson("{\"question\": \"What about 5173?\", \"accountDigits\": [\"5173\"]}")
                        .session(session).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Yes, you paid account ••5173."))
                .andExpect(jsonPath("$.confirmAccountDigits").doesNotExist());
        assertThat(sentToModel()).contains("What about Payee 1?").doesNotContain("5173", "7391");
    }

    @Test
    void answeredDigitsMustBeFourDigits() throws Exception {
        for (String json : List.of("{\"question\": \"Hi\", \"accountDigits\": [\"12345\"]}",
                "{\"question\": \"Hi\", \"notAccountDigits\": [\"abcd\"]}")) {
            mockMvc.perform(askJson(json).session(session).with(csrf())).andExpect(status().isBadRequest());
        }
    }

    @Test
    void askPayFlowPageLoadsWithoutLoginButItsAnswersNeedOne() throws Exception {
        mockMvc.perform(get("/assistant.html")).andExpect(status().isOk());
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
