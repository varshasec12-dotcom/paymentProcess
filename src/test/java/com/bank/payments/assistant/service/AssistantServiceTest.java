package com.bank.payments.assistant.service;

import com.bank.payments.assistant.data.AssistantDataService;
import com.bank.payments.assistant.exception.AssistantUnavailableException;
import com.bank.payments.assistant.help.HelpSearch;
import com.bank.payments.assistant.tools.AccountTools;
import com.bank.payments.assistant.tools.HelpTools;
import com.bank.payments.assistant.tools.LimitTools;
import com.bank.payments.assistant.tools.SecurityActivityTools;
import com.bank.payments.assistant.tools.SpendingTools;
import com.bank.payments.assistant.tools.TransactionTools;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssistantServiceTest {

    private final ChatModel chatModel = mock(ChatModel.class);
    private AssistantService service;

    @BeforeEach
    void setUp() {
        when(chatModel.getDefaultOptions()).thenReturn(ToolCallingChatOptions.builder().build());
        AssistantDataService data = mock(AssistantDataService.class);
        // No accounts here, so the question goes to the model unchanged
        when(data.removeAccountDigits(any(), any(), any())).thenAnswer(call -> call.getArgument(1));
        service = new AssistantService(ChatClient.create(chatModel), mock(AssistantRateLimiter.class),
                new AccountTools(data), new TransactionTools(data), new SpendingTools(data), new LimitTools(data),
                new SecurityActivityTools(data), new HelpTools(mock(HelpSearch.class)));
    }

    private void modelAnswers(String text) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void offersTheReadOnlyToolsAndKeepsTheCustomerIdOutOfTheirParameters() {
        modelAnswers("Hello");

        assertThat(service.ask(987654L, "What is my balance?")).isEqualTo("Hello");

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getValue().getOptions();
        assertThat(options.getToolCallbacks()).extracting(tool -> tool.getToolDefinition().name())
                .containsExactlyInAnyOrder("getAccountsOverview", "getTransactions", "findTransactions",
                        "getSpendingSummary", "compareMonths", "getRecurringTransfers", "getTransferLimits",
                        "getSecurityActivity", "searchHelp");
        assertThat(options.getToolCallbacks()).allSatisfy(tool ->
                assertThat(tool.getToolDefinition().inputSchema()).doesNotContainIgnoringCase("customerId"));
        assertThat(options.getToolContext()).containsEntry("customerId", 987654L);
        assertThat(prompt.getValue().getContents()).doesNotContain("987654");
    }

    @Test
    void curlyBracesInAQuestionAreJustText() {
        modelAnswers("Hello");

        assertThat(service.ask(1L, "What is {balance}?")).isEqualTo("Hello");
    }

    @Test
    void emptyAnswerCountsAsUnavailable() {
        modelAnswers("");

        assertThatThrownBy(() -> service.ask(1L, "Hi")).isInstanceOf(AssistantUnavailableException.class);
    }
}
