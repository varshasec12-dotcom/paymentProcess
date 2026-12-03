package com.bank.payments;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Error responses that go through the real request handling: bad input, duplicates,
// missing login and missing CSRF token
class ErrorResponseTest extends IntegrationTest {

    private static final String PASSWORD = "Sathya@123";

    private final MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void logIn() throws Exception {
        createCustomer("sathya@gmail.com", "9876543210", PASSWORD);
        mockMvc.perform(post("/api/auth/login")
                        .param("email", "sathya@gmail.com")
                        .param("password", PASSWORD)
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk());
    }

    private ResultActions openAccount(String body) throws Exception {
        return mockMvc.perform(post("/api/accounts")
                .session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    // ---- Opening accounts ----

    @Test
    void accountTypeIsAcceptedInAnyCase() throws Exception {
        openAccount("{\"accountType\": \"salary\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountType").value("SALARY"))
                .andExpect(jsonPath("$.balance").value(0));
    }

    @Test
    void secondAccountOfTheSameTypeIsRejected() throws Exception {
        openAccount("{\"accountType\": \"SAVINGS\"}").andExpect(status().isCreated());

        openAccount("{\"accountType\": \"Savings\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("You already have a savings account."));
    }

    @Test
    void unknownAccountTypeIsRejected() throws Exception {
        openAccount("{\"accountType\": \"GOLD\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Account type must be SAVINGS, CURRENT or SALARY"));
    }

    @Test
    void missingAccountTypeIsRejected() throws Exception {
        openAccount("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Account type is required"));
    }

    // ---- Unreadable request bodies ----

    @Test
    void malformedJsonIsRejected() throws Exception {
        openAccount("{\"accountType\": ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed request body."));
    }

    @Test
    void amountThatIsNotANumberIsRejected() throws Exception {
        mockMvc.perform(post("/api/accounts/100000000001/deposit")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": \"lots\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed request body."));
    }

    // ---- Login and CSRF ----

    @Test
    void requestWithoutLoginIsRejected() throws Exception {
        mockMvc.perform(get("/api/me/accounts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Please log in."));
    }

    @Test
    void requestWithoutCsrfTokenIsRejected() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountType\": \"SAVINGS\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Invalid or missing CSRF token. Fetch one from /api/auth/csrf."));
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        mockMvc.perform(post("/api/auth/logout").session(session).with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/me/accounts").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutWithoutLoginStillSucceeds() throws Exception {
        mockMvc.perform(post("/api/auth/logout").with(csrf()))
                .andExpect(status().isOk());
    }
}
