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

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssistantServiceTest {

    private final ChatModel chatModel = mock(ChatModel.class);
    private final AssistantRateLimiter rateLimiter = mock(AssistantRateLimiter.class);
    private final AssistantDataService data = mock(AssistantDataService.class);
    private AssistantService service;

    @BeforeEach
    void setUp() {
        when(chatModel.getDefaultOptions()).thenReturn(ToolCallingChatOptions.builder().build());
        // No accounts here, so the question goes to the model unchanged and no digits are unclear
        when(data.removeAccountDigits(any(), any(), any(), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(data.findUnclearAccountDigits(any(), any(), any())).thenReturn(List.of());
        service = new AssistantService(ChatClient.create(chatModel), rateLimiter,
                new AccountTools(data), new TransactionTools(data), new SpendingTools(data), new LimitTools(data),
                new SecurityActivityTools(data), new HelpTools(mock(HelpSearch.class)));
    }

    private AssistantAnswer ask(Long customerId, String question) {
        return service.ask(customerId, question, null, Set.of(), Set.of());
    }

    private String text(Long customerId, String question) {
        return ask(customerId, question).text();
    }

    @Test
    void unclearDigitsAreAskedAboutWithoutTheModelOrTheRateLimit() {
        when(data.findUnclearAccountDigits(eq(1L), eq("What about 5173 and 2958?"), eq(Set.of())))
                .thenReturn(List.of("5173", "2958"));

        AssistantAnswer answer = ask(1L, "What about 5173 and 2958?");

        assertThat(answer.text()).isEqualTo("Do you mean the accounts ending ••5173 and ••2958?");
        assertThat(answer.confirmAccountDigits()).containsExactly("5173", "2958");
        verify(chatModel, never()).call(any(Prompt.class));
        verify(rateLimiter, never()).acquire(any());
    }

    @Test
    void theCustomersAnswerIsPassedOnAndTheModelIsAsked() {
        modelAnswers("Hello");

        AssistantAnswer answer = service.ask(1L, "What about 5173 and 2958?", null, Set.of("5173"), Set.of("2958"));

        assertThat(answer.text()).isEqualTo("Hello");
        assertThat(answer.confirmAccountDigits()).isEmpty();
        verify(data).findUnclearAccountDigits(1L, "What about 5173 and 2958?", Set.of("5173", "2958"));
        verify(data).removeAccountDigits(eq(1L), eq("What about 5173 and 2958?"), any(),
                eq(Set.of("5173")), eq(Set.of("2958")));
        verify(rateLimiter).acquire(1L);
    }

    @Test
    void promptGivesTheModelReadyMadeDates() {
        String prompt = SystemPrompt.forDay(LocalDate.of(2026, 3, 5), null);

        assertThat(prompt).contains(
                "Today: 2026-03-05",
                "This month: fromDate=2026-03-01, toDate=2026-03-05",
                "Last month: fromDate=2026-02-01, toDate=2026-02-28",
                "Last 7 days: fromDate=2026-02-27, toDate=2026-03-05",
                "This year: fromDate=2026-01-01, toDate=2026-03-05",
                "never ask the customer for dates");
        assertThat(SystemPrompt.forDay(LocalDate.of(2026, 3, 5), "SAVINGS"))
                .contains("chose their savings account", "accountType=SAVINGS");
    }

    @Test
    void oneUnclearGroupIsAskedAboutInTheSingular() {
        assertThat(AssistantAnswer.confirm(List.of("5173")).text()).isEqualTo("Do you mean the account ending ••5173?");
        assertThat(AssistantAnswer.confirm(List.of("1111", "2222", "3333")).text())
                .isEqualTo("Do you mean the accounts ending ••1111, ••2222 and ••3333?");
    }

    private void modelAnswers(String text) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void offersTheReadOnlyToolsAndKeepsTheCustomerIdOutOfTheirParameters() {
        modelAnswers("Hello");

        assertThat(text(987654L, "What is my balance?")).isEqualTo("Hello");

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getValue().getOptions();
        assertThat(options.getToolCallbacks()).extracting(tool -> tool.getToolDefinition().name())
                .containsExactlyInAnyOrder("getAccountsOverview", "getTransactions", "findTransactions",
                        "getPayeeTotals", "getSpendingSummary", "compareMonths", "getRecurringTransfers", "getTransferLimits",
                        "getSecurityActivity", "searchHelp");
        assertThat(options.getToolCallbacks()).allSatisfy(tool ->
                assertThat(tool.getToolDefinition().inputSchema()).doesNotContainIgnoringCase("customerId"));
        assertThat(options.getToolContext()).containsEntry("customerId", 987654L);
        assertThat(prompt.getValue().getContents()).doesNotContain("987654");
    }

    // Which numbers count is tested in AssistantDataServiceTest
    @Test
    void wrongLengthAccountNumberIsAnsweredWithoutTheModelOrTheRateLimit() {
        when(data.hasWrongLengthAccountNumber("Did I get money from 12345?")).thenReturn(true);

        assertThat(text(1L, "Did I get money from 12345?")).isEqualTo(AssistantService.WRONG_LENGTH_ANSWER);
        verify(chatModel, never()).call(any(Prompt.class));
        verify(rateLimiter, never()).acquire(any());
    }

    @Test
    void aToolCallWrittenAsTextIsNotShownToTheCustomer() {
        modelAnswers("This month's spending summary:\n{\"name\": \"getSpendingSummary\", \"parameters\": "
                + "{\"fromDate\": \"2026-12-01\", \"toDate\": \"2026-12-21\"}}");

        assertThat(text(1L, "Compare this month with last month")).isEqualTo(AssistantService.NOT_ANSWERED);
    }

    @Test
    void curlyBracesInAQuestionAreJustText() {
        modelAnswers("Hello");

        assertThat(text(1L, "What is {balance}?")).isEqualTo("Hello");
    }

    @Test
    void emptyAnswerCountsAsUnavailable() {
        modelAnswers("");

        assertThatThrownBy(() -> ask(1L, "Hi")).isInstanceOf(AssistantUnavailableException.class);
    }
}
