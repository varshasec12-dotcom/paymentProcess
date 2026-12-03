package com.bank.payments.security;

import com.bank.payments.IntegrationTest;
import com.bank.payments.model.Account;
import com.bank.payments.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RegistrationTest extends IntegrationTest {

    private static final String EMAIL = "priya@gmail.com";
    private static final String DOMAIN_NOT_ACCEPTED =
            "Email domain not accepted. Please use an address ending in @gmail.com, @yahoo.com, @outlook.com.";

    @Autowired
    private AccountRepository accountRepository;

    private ResultActions register(String accountTypeJson) throws Exception {
        return register(EMAIL, accountTypeJson);
    }

    // accountTypeJson is inserted as-is so a test can leave the field out entirely
    private ResultActions register(String email, String accountTypeJson) throws Exception {
        String accountType = accountTypeJson == null ? "" : ", \"accountType\": " + accountTypeJson;
        return mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"firstName": "Priya", "lastName": "Kumar", "email": "%s",
                         "phoneNumber": "9876543210", "password": "Priya@123",
                         "confirmPassword": "Priya@123"%s}
                        """.formatted(email, accountType))
                .with(csrf()));
    }

    private List<Account> accounts() {
        return customerRepository.findAll().stream()
                .flatMap(c -> accountRepository.findByCustomer_CustomerIdOrderByAccountNumber(c.getCustomerId()).stream())
                .toList();
    }

    @Test
    void registrationOpensTheChosenAccount() throws Exception {
        register("\"SAVINGS\"").andExpect(status().isCreated());

        List<Account> accounts = accounts();
        assertThat(accounts).hasSize(1);
        assertThat(accounts.get(0).getAccountType()).isEqualTo("SAVINGS");
        assertThat(accounts.get(0).getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void accountTypeIsNotCaseSensitive() throws Exception {
        register("\"salary\"").andExpect(status().isCreated());

        assertThat(accounts().get(0).getAccountType()).isEqualTo("SALARY");
    }

    @Test
    void accountTypeIsRequired() throws Exception {
        register(null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Account type is required"));

        assertThat(customerRepository.count()).isZero();
    }

    @Test
    void unknownAccountTypeIsRejected() throws Exception {
        register("\"FIXED_DEPOSIT\"")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Account type must be SAVINGS, CURRENT or SALARY"));

        assertThat(customerRepository.count()).isZero();
    }

    // ---- Email format ----

    @ParameterizedTest
    @ValueSource(strings = {"priya", "priya@", "@gmail.com", "priya@gmail", "priya @gmail.com", "priya@gmail.c"})
    void invalidEmailIsRejected(String email) throws Exception {
        register(email, "\"SAVINGS\"")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid email address: " + email));

        assertThat(customerRepository.count()).isZero();
        assertThat(accounts()).isEmpty();
    }

    @Test
    void emailIsStoredWithoutSurroundingSpaces() throws Exception {
        register("  priya@gmail.com ", "\"SAVINGS\"").andExpect(status().isCreated());

        assertThat(customerRepository.findAll().get(0).getEmail()).isEqualTo("priya@gmail.com");
    }

    // ---- Allowed domains (payments.customer.allowed-email-domains) ----

    @ParameterizedTest
    @ValueSource(strings = {"priya@gmail.com", "priya@yahoo.com", "priya@outlook.com", "Priya@GMAIL.COM"})
    void allowedDomainIsAccepted(String email) throws Exception {
        register(email, "\"SAVINGS\"").andExpect(status().isCreated());
    }

    // Look-alikes must not get through: subdomains, extra endings, or the domain inside the name part
    @ParameterizedTest
    @ValueSource(strings = {"sherin@ssh.com", "priya@hotmail.com", "priya@mail.gmail.com", "priya@gmail.com.in",
            "priya@gmail.co", "gmail.com@example.com"})
    void otherDomainIsRejected(String email) throws Exception {
        register(email, "\"SAVINGS\"")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(DOMAIN_NOT_ACCEPTED));

        assertThat(customerRepository.count()).isZero();
        assertThat(accounts()).isEmpty();
    }
}
