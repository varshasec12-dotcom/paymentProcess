package com.bank.payments;

import com.bank.payments.model.Account;
import com.bank.payments.model.Customer;
import com.bank.payments.model.Transaction.TransactionType;
import com.bank.payments.repository.AccountRepository;
import com.bank.payments.service.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// The chat model is mocked, so these tests never call the real AI provider
class TransactionAskTest extends IntegrationTest {

    private static final String PASSWORD = "Sathya@123";

    @MockitoBean
    private ChatModel chatModel;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransactionService transactionService;

    private Account ownAccount;
    private Account otherAccount;
    private MockHttpSession session;

    @BeforeEach
    void setUp() throws Exception {
        Customer owner = createCustomer("owner@example.com", "9876543210", PASSWORD);
        Customer other = createCustomer("other@example.com", "9876543211", PASSWORD);
        ownAccount = accountRepository.save(
                new Account(owner, "100000000001", "SAVINGS", new BigDecimal("1000.00")));
        otherAccount = accountRepository.save(
                new Account(other, "100000000002", "SAVINGS", new BigDecimal("1000.00")));
        transactionService.recordTransaction(ownAccount, otherAccount, new BigDecimal("250.00"),
                TransactionType.TRANSFER);

        when(chatModel.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage("You sent 250.00 INR.")))));

        session = new MockHttpSession();
        mockMvc.perform(post("/api/auth/login")
                        .param("email", "owner@example.com")
                        .param("password", PASSWORD)
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk());
    }

    private ResultActions ask(String accountNumber, String question) throws Exception {
        return mockMvc.perform(post("/api/transactions/ask")
                .session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"accountNumber\": \"" + accountNumber + "\", \"question\": \"" + question + "\"}"));
    }

    @Test
    void answersAboutOwnAccountWithoutSendingItsFullNumber() throws Exception {
        ask(ownAccount.getAccountNumber(), "How much did I send this month?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("You sent 250.00 INR."));

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        String sent = prompt.getValue().getContents();
        assertThat(sent).contains("About my Savings account: How much did I send this month?");
        assertThat(sent).doesNotContain(ownAccount.getAccountNumber(), otherAccount.getAccountNumber(), "0001", "0002");
    }

    @Test
    void cannotAskAboutSomeoneElsesAccount() throws Exception {
        ask(otherAccount.getAccountNumber(), "How much came in?")
                .andExpect(status().isNotFound());
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void blankQuestionIsRejected() throws Exception {
        ask(ownAccount.getAccountNumber(), " ")
                .andExpect(status().isBadRequest());
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void providerFailureReturns503() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("provider down"));
        ask(ownAccount.getAccountNumber(), "How much did I send?")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").exists());
    }
}
