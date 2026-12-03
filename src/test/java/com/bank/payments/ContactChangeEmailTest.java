package com.bank.payments;

import com.bank.payments.model.Customer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Changing the email follows the same allowed-domain rule as registration
class ContactChangeEmailTest extends IntegrationTest {

    private static final String PASSWORD = "Sathya@123";

    private Customer customer;
    private final MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void logIn() throws Exception {
        // Saved directly, so an older domain like this one is still allowed for an existing customer
        customer = createCustomer("sathya@example.com", "9876543210", PASSWORD);
        mockMvc.perform(post("/api/auth/login")
                        .param("email", "sathya@example.com")
                        .param("password", PASSWORD)
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk());
    }

    private ResultActions changeEmailTo(String newEmail) throws Exception {
        return mockMvc.perform(post("/api/customers/" + customer.getCustomerId() + "/contact-change")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"contactType\": \"EMAIL\", \"newValue\": \"" + newEmail + "\"}")
                .session(session)
                .with(csrf()));
    }

    @Test
    void changeToAllowedDomainIsAccepted() throws Exception {
        changeEmailTo("sathya@outlook.com").andExpect(status().isAccepted());
    }

    @Test
    void changeToOtherDomainIsRejected() throws Exception {
        changeEmailTo("sathya@ssh.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Email domain not accepted. Please use an address ending in @gmail.com, @yahoo.com, @outlook.com."));
    }
}
