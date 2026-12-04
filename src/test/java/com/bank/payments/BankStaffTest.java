package com.bank.payments;

import com.bank.payments.model.Account;
import com.bank.payments.model.Customer;
import com.bank.payments.model.Customer.CustomerStatus;
import com.bank.payments.model.Customer.Role;
import com.bank.payments.repository.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Bank-staff (ADMIN) operations, and that ordinary customers cannot use them
class BankStaffTest extends IntegrationTest {

    private static final String PASSWORD = "Sathya@123";

    @Autowired
    private AccountRepository accountRepository;

    private Customer customer;
    private MockHttpSession adminSession;
    private MockHttpSession customerSession;

    @BeforeEach
    void setUp() throws Exception {
        Customer admin = createCustomer("staff@gmail.com", "9876500001", PASSWORD);
        admin.setRole(Role.ADMIN);
        customerRepository.save(admin);
        customer = createCustomer("sathya@gmail.com", "9876543210", PASSWORD);

        adminSession = logIn("staff@gmail.com");
        customerSession = logIn("sathya@gmail.com");
    }

    private MockHttpSession logIn(String email) throws Exception {
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(post("/api/auth/login")
                        .param("email", email)
                        .param("password", PASSWORD)
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk());
        return session;
    }

    private ResultActions addCustomer(MockHttpSession session, String email, String phone) throws Exception {
        return mockMvc.perform(post("/api/customers")
                .session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"firstName\": \"Priya\", \"lastName\": \"Kumar\", \"email\": \"" + email
                        + "\", \"phoneNumber\": \"" + phone + "\"}"));
    }

    // ---- Creating customers ----

    @Test
    void staffCanCreateACustomer() throws Exception {
        addCustomer(adminSession, "priya@gmail.com", "9876543299")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("priya@gmail.com"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void staffCannotCreateACustomerWithAnEmailInUse() throws Exception {
        addCustomer(adminSession, "SATHYA@gmail.com", "9876543299")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email address is already registered to another customer."));
    }

    @Test
    void staffCannotCreateACustomerWithAPhoneInUse() throws Exception {
        addCustomer(adminSession, "priya@gmail.com", "9876543210")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Phone number is already registered to another customer."));
    }

    @Test
    void createCustomerWithMissingFieldsIsRejected() throws Exception {
        mockMvc.perform(post("/api/customers")
                        .session(adminSession)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\": \"Priya\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void customerCannotCreateCustomers() throws Exception {
        addCustomer(customerSession, "priya@gmail.com", "9876543299")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied."));
    }

    // ---- Listing and viewing customers ----

    @Test
    void staffCanListActiveCustomers() throws Exception {
        Customer inactive = createCustomer("gone@gmail.com", "9876500009", PASSWORD);
        inactive.setStatus(CustomerStatus.INACTIVE);
        customerRepository.save(inactive);

        mockMvc.perform(get("/api/customers").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.email == 'gone@gmail.com')]", hasSize(0)));
    }

    @Test
    void customerCannotListCustomers() throws Exception {
        mockMvc.perform(get("/api/customers").session(customerSession))
                .andExpect(status().isForbidden());
    }

    @Test
    void staffCanViewAnyCustomer() throws Exception {
        mockMvc.perform(get("/api/customers/" + customer.getCustomerId()).session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("sathya@gmail.com"));
    }

    @Test
    void customerCanViewThemselvesButNotOthers() throws Exception {
        Customer other = createCustomer("other@gmail.com", "9876500002", PASSWORD);

        mockMvc.perform(get("/api/customers/" + customer.getCustomerId()).session(customerSession))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/customers/" + other.getCustomerId()).session(customerSession))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied."));
    }

    @Test
    void unknownCustomerIsNotFound() throws Exception {
        mockMvc.perform(get("/api/customers/999999").session(adminSession))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Customer not found: 999999"));
    }

    // ---- Deactivating customers ----

    @Test
    void staffCanDeactivateACustomerAndItIsAudited() throws Exception {
        mockMvc.perform(delete("/api/customers/" + customer.getCustomerId()).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(reload(customer).getStatus()).isEqualTo(CustomerStatus.INACTIVE);
        // The audit log still shows the deactivation, even though the customer is inactive
        mockMvc.perform(get("/api/customers/" + customer.getCustomerId() + "/audit-log").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].action").value("CUSTOMER_DEACTIVATED"))
                .andExpect(jsonPath("$[0].oldValue").value("ACTIVE"))
                .andExpect(jsonPath("$[0].newValue").value("INACTIVE"));
    }

    @Test
    void deactivatingAnUnknownCustomerIsNotFound() throws Exception {
        mockMvc.perform(delete("/api/customers/999999").session(adminSession).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void customerCannotDeactivateCustomers() throws Exception {
        mockMvc.perform(delete("/api/customers/" + customer.getCustomerId()).session(customerSession).with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(reload(customer).getStatus()).isEqualTo(CustomerStatus.ACTIVE);
    }

    @Test
    void auditLogOfUnknownCustomerIsNotFound() throws Exception {
        mockMvc.perform(get("/api/customers/999999/audit-log").session(adminSession))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Customer not found: 999999"));
    }

    @Test
    void customerCannotSeeAnotherCustomersAuditLog() throws Exception {
        Customer other = createCustomer("other@gmail.com", "9876500002", PASSWORD);

        mockMvc.perform(get("/api/customers/" + other.getCustomerId() + "/audit-log").session(customerSession))
                .andExpect(status().isForbidden());
    }

    // ---- Accounts and statements ----

    @Test
    void staffCanListAllAccountsButCustomersCannot() throws Exception {
        accountRepository.save(new Account(customer, "100000000001", "SAVINGS", new BigDecimal("500.00")));

        mockMvc.perform(get("/api/accounts").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].accountNumber").value("100000000001"));
        mockMvc.perform(get("/api/accounts").session(customerSession))
                .andExpect(status().isForbidden());
    }

    @Test
    void staffCanViewAnyAccountAndStatement() throws Exception {
        accountRepository.save(new Account(customer, "100000000001", "SAVINGS", new BigDecimal("500.00")));
        mockMvc.perform(post("/api/accounts/100000000001/deposit")
                        .session(customerSession)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 100}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/accounts/100000000001").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(600.00));
        mockMvc.perform(get("/api/transactions/account/100000000001/mini-statement").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].type").value("DEPOSIT"));
    }

    @Test
    void staffCannotMoveMoneyOutOfACustomersAccount() throws Exception {
        accountRepository.save(new Account(customer, "100000000001", "SAVINGS", new BigDecimal("500.00")));

        mockMvc.perform(post("/api/accounts/100000000001/withdraw")
                        .session(adminSession)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 100}"))
                .andExpect(status().isNotFound());

        assertThat(accountRepository.findById("100000000001").orElseThrow().getBalance())
                .isEqualByComparingTo("500.00");
    }

    @Test
    void customerCannotSeeAnotherCustomersStatement() throws Exception {
        Customer other = createCustomer("other@gmail.com", "9876500002", PASSWORD);
        accountRepository.save(new Account(other, "100000000002", "SAVINGS", new BigDecimal("500.00")));

        mockMvc.perform(get("/api/transactions/account/100000000002/mini-statement").session(customerSession))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/accounts/100000000002").session(customerSession))
                .andExpect(status().isNotFound());
    }
}
