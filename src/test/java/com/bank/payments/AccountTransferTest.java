package com.bank.payments;

import com.bank.payments.model.Account;
import com.bank.payments.model.Customer;
import com.bank.payments.model.Customer.CustomerStatus;
import com.bank.payments.repository.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccountTransferTest extends IntegrationTest {

    private static final String PASSWORD = "Sathya@123";
    // payments.transfer.daily-limit in application.properties
    private static final BigDecimal DAILY_LIMIT = new BigDecimal("50000");
    // payments.contact-change.cooling-period-limit and cooling-period-hours in application.properties
    private static final BigDecimal COOLING_LIMIT = new BigDecimal("10000");
    private static final String COOLING_LIMIT_PLUS_ONE_PAISA = "10000.01";
    private static final int COOLING_PERIOD_HOURS = 24;
    private static final String UNKNOWN_ACCOUNT = "999999999999";

    @Autowired
    private AccountRepository accountRepository;

    private Customer sender;
    private Customer recipient;
    private Account senderAccount;
    private Account recipientAccount;
    private MockHttpSession session;

    @BeforeEach
    void setUp() throws Exception {
        sender = createCustomer("sender@example.com", "9876543210", PASSWORD);
        recipient = createCustomer("recipient@example.com", "9876543211", PASSWORD);
        // The test database has no account number sequence, so accounts are created directly
        senderAccount = accountRepository.save(
                new Account(sender, "100000000001", "SAVINGS", new BigDecimal("100000.00")));
        recipientAccount = accountRepository.save(
                new Account(recipient, "100000000002", "SAVINGS", new BigDecimal("500.00")));

        session = new MockHttpSession();
        mockMvc.perform(post("/api/auth/login")
                        .param("email", "sender@example.com")
                        .param("password", PASSWORD)
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk());
    }

    private ResultActions transfer(String from, String to, String amount) throws Exception {
        return mockMvc.perform(post("/api/accounts/transfer")
                .session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromAccountNumber\": \"" + from + "\", \"toAccountNumber\": \"" + to
                        + "\", \"amount\": " + amount + "}"));
    }

    private ResultActions withdraw(String accountNumber, String amount) throws Exception {
        return mockMvc.perform(post("/api/accounts/" + accountNumber + "/withdraw")
                .session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": " + amount + "}"));
    }

    private BigDecimal balanceOf(Account account) {
        return accountRepository.findById(account.getAccountNumber()).orElseThrow().getBalance();
    }

    // ---- No personal data in responses ----

    @Test
    void accountListDoesNotIncludeOwnerProfile() throws Exception {
        mockMvc.perform(get("/api/me/accounts").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].accountNumber").value("100000000001"))
                .andExpect(jsonPath("$[0].balance").value(100000.00))
                .andExpect(jsonPath("$[0].customer").doesNotExist());
    }

    @Test
    void depositResponseDoesNotIncludeOwnerProfile() throws Exception {
        mockMvc.perform(post("/api/accounts/100000000001/deposit")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(100100.00))
                .andExpect(jsonPath("$.customer").doesNotExist());
    }

    @Test
    void historyShowsMaskedCounterpartyAndNoPersonalData() throws Exception {
        transfer("100000000001", "100000000002", "250").andExpect(status().isOk());

        mockMvc.perform(get("/api/transactions/account/100000000001").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("TRANSFER"))
                .andExpect(jsonPath("$[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$[0].amount").value(250))
                .andExpect(jsonPath("$[0].counterpartyAccount").value("********0002"))
                .andExpect(jsonPath("$[0].fromAccount").doesNotExist())
                .andExpect(jsonPath("$[0].toAccount").doesNotExist())
                .andExpect(jsonPath("$..email").isEmpty())
                .andExpect(jsonPath("$..phoneNumber").isEmpty())
                .andExpect(jsonPath("$..firstName").isEmpty());
    }

    // ---- Transfer rules ----

    @Test
    void transferMovesMoney() throws Exception {
        transfer("100000000001", "100000000002", "250").andExpect(status().isOk());

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("99750.00");
        assertThat(balanceOf(recipientAccount)).isEqualByComparingTo("750.00");
    }

    @Test
    void transferToTheSameAccountIsRejected() throws Exception {
        transfer("100000000001", "100000000001", "250")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Cannot transfer to the same account."));

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
    }

    @Test
    void transferToDeactivatedCustomerIsRejected() throws Exception {
        recipient.setStatus(CustomerStatus.INACTIVE);
        customerRepository.save(recipient);

        transfer("100000000001", "100000000002", "250")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Account not found."));

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
        assertThat(balanceOf(recipientAccount)).isEqualByComparingTo("500.00");
    }

    @Test
    void transferUpToTheDailyLimitIsAllowed() throws Exception {
        transfer("100000000001", "100000000002", DAILY_LIMIT.toPlainString()).andExpect(status().isOk());
    }

    @Test
    void transfersAboveTheDailyLimitAreRejected() throws Exception {
        transfer("100000000001", "100000000002", "40000").andExpect(status().isOk());

        transfer("100000000001", "100000000002", "10000.01")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(startsWith("Daily transfer limit of 50000 exceeded.")));

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("60000.00");
    }

    @Test
    void transferAboveTheBalanceIsRejected() throws Exception {
        // Recipient sends from their own account, so the daily limit is not reached first
        logInAs("recipient@example.com");

        transfer("100000000002", "100000000001", "500.01")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Insufficient balance."));

        assertThat(balanceOf(recipientAccount)).isEqualByComparingTo("500.00");
        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
    }

    @Test
    void transferFromAnotherCustomersAccountIsRejected() throws Exception {
        transfer("100000000002", "100000000001", "100")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Account not found."));

        assertThat(balanceOf(recipientAccount)).isEqualByComparingTo("500.00");
        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
    }

    // ---- Withdraw ----

    @Test
    void withdrawReducesTheBalance() throws Exception {
        withdraw("100000000001", "1000")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(99000.00));

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("99000.00");
    }

    @Test
    void withdrawAboveTheBalanceIsRejected() throws Exception {
        withdraw("100000000001", "100000.01")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Insufficient balance."));

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
    }

    @Test
    void withdrawOfTheWholeBalanceIsAllowed() throws Exception {
        withdraw("100000000001", "100000.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0));

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("0.00");
    }

    // ---- Other customers' accounts ----

    @Test
    void depositToAnotherCustomersAccountIsRejected() throws Exception {
        deposit("100000000002", "100")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Account not found."));

        assertThat(balanceOf(recipientAccount)).isEqualByComparingTo("500.00");
    }

    @Test
    void withdrawFromAnotherCustomersAccountIsRejected() throws Exception {
        withdraw("100000000002", "100")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Account not found."));

        assertThat(balanceOf(recipientAccount)).isEqualByComparingTo("500.00");
    }

    // ---- Zero or negative amounts ----

    @ParameterizedTest
    @ValueSource(strings = {"0", "-100"})
    void depositOfZeroOrNegativeAmountIsRejected(String amount) throws Exception {
        deposit("100000000001", amount).andExpect(status().isBadRequest());

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-100"})
    void withdrawOfZeroOrNegativeAmountIsRejected(String amount) throws Exception {
        withdraw("100000000001", amount).andExpect(status().isBadRequest());

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-100"})
    void transferOfZeroOrNegativeAmountIsRejected(String amount) throws Exception {
        transfer("100000000001", "100000000002", amount).andExpect(status().isBadRequest());

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
        assertThat(balanceOf(recipientAccount)).isEqualByComparingTo("500.00");
    }

    // ---- Accounts that do not exist ----

    @Test
    void depositToUnknownAccountIsRejected() throws Exception {
        deposit(UNKNOWN_ACCOUNT, "100")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Account not found."));
    }

    @Test
    void withdrawFromUnknownAccountIsRejected() throws Exception {
        withdraw(UNKNOWN_ACCOUNT, "100")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Account not found."));
    }

    @Test
    void transferToUnknownAccountIsRejected() throws Exception {
        transfer("100000000001", UNKNOWN_ACCOUNT, "100")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Account not found."));

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
    }

    // ---- Cooling period after a contact change (payments.contact-change.*) ----

    @Test
    void largeWithdrawRightAfterContactChangeIsBlocked() throws Exception {
        contactChangedHoursAgo(1);

        withdraw("100000000001", COOLING_LIMIT_PLUS_ONE_PAISA)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(startsWith("Contact details were changed recently.")));

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
    }

    @Test
    void largeTransferRightAfterContactChangeIsBlocked() throws Exception {
        contactChangedHoursAgo(1);

        transfer("100000000001", "100000000002", COOLING_LIMIT_PLUS_ONE_PAISA)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(startsWith("Contact details were changed recently.")));

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("100000.00");
        assertThat(balanceOf(recipientAccount)).isEqualByComparingTo("500.00");
    }

    @Test
    void paymentUpToTheCoolingLimitIsAllowedRightAfterContactChange() throws Exception {
        contactChangedHoursAgo(1);

        withdraw("100000000001", COOLING_LIMIT.toPlainString()).andExpect(status().isOk());
        transfer("100000000001", "100000000002", COOLING_LIMIT.toPlainString()).andExpect(status().isOk());

        assertThat(balanceOf(senderAccount)).isEqualByComparingTo("80000.00");
    }

    @Test
    void largePaymentIsAllowedOnceTheCoolingPeriodHasPassed() throws Exception {
        contactChangedHoursAgo(COOLING_PERIOD_HOURS + 1);

        withdraw("100000000001", COOLING_LIMIT_PLUS_ONE_PAISA).andExpect(status().isOk());
    }

    // ---- Transaction records ----

    @Test
    void depositAndWithdrawAreRecordedInHistory() throws Exception {
        deposit("100000000001", "700").andExpect(status().isOk());
        withdraw("100000000001", "300").andExpect(status().isOk());

        mockMvc.perform(get("/api/transactions/account/100000000001").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.type == 'DEPOSIT' && @.direction == 'CREDIT' && @.amount == 700)]",
                        hasSize(1)))
                .andExpect(jsonPath("$[?(@.type == 'WITHDRAW' && @.direction == 'DEBIT' && @.amount == 300)]",
                        hasSize(1)));
    }

    private ResultActions deposit(String accountNumber, String amount) throws Exception {
        return mockMvc.perform(post("/api/accounts/" + accountNumber + "/deposit")
                .session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": " + amount + "}"));
    }

    private void contactChangedHoursAgo(int hours) {
        sender.setContactChangedAt(LocalDateTime.now().minusHours(hours));
        customerRepository.save(sender);
    }

    private void logInAs(String email) throws Exception {
        session = new MockHttpSession();
        mockMvc.perform(post("/api/auth/login")
                        .param("email", email)
                        .param("password", PASSWORD)
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk());
    }
}
