package com.bank.payments;

import com.bank.payments.model.ContactChangeRequest.ContactType;
import com.bank.payments.model.Customer;
import com.bank.payments.service.NotificationService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Changing email or phone: request an OTP (sent to the new contact), then verify it.
// The OTP is random and only stored hashed, so the tests read it from the notification call.
class ContactChangeTest extends IntegrationTest {

    private static final String PASSWORD = "Sathya@123";
    private static final String EMAIL = "sathya@gmail.com";
    private static final String PHONE = "9876543210";

    @SpyBean
    private NotificationService notificationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Customer customer;
    private final MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void logIn() throws Exception {
        customer = createCustomer(EMAIL, PHONE, PASSWORD);
        mockMvc.perform(post("/api/auth/login")
                        .param("email", EMAIL)
                        .param("password", PASSWORD)
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk());
    }

    private ResultActions requestChange(Long customerId, String contactType, String newValue) throws Exception {
        return mockMvc.perform(post("/api/customers/" + customerId + "/contact-change")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"contactType\": \"" + contactType + "\", \"newValue\": \"" + newValue + "\"}")
                .session(session)
                .with(csrf()));
    }

    private ResultActions verifyChange(Long requestId, String otp) throws Exception {
        return mockMvc.perform(post("/api/customers/" + customer.getCustomerId()
                        + "/contact-change/" + requestId + "/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"otp\": \"" + otp + "\"}")
                .session(session)
                .with(csrf()));
    }

    // Starts a change and returns its request id
    private long startChange(String contactType, String newValue) throws Exception {
        String body = requestChange(customer.getCustomerId(), contactType, newValue)
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.requestId")).longValue();
    }

    // The OTP from the most recent notification of this type
    private String lastOtp(ContactType contactType) {
        ArgumentCaptor<String> otp = ArgumentCaptor.forClass(String.class);
        verify(notificationService, atLeastOnce())
                .sendOtp(eq(contactType), anyString(), otp.capture(), anyLong());
        return otp.getValue();
    }

    private String wrongOtp(String otp) {
        return otp.equals("000000") ? "111111" : "000000";
    }

    private String requestStatus(long requestId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM contact_change_requests WHERE request_id = ?", String.class, requestId);
    }

    // ---- Successful changes ----

    @Test
    void correctOtpChangesTheEmail() throws Exception {
        long requestId = startChange("EMAIL", "sathya.new@yahoo.com");

        verifyChange(requestId, lastOtp(ContactType.EMAIL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("sathya.new@yahoo.com"));

        Customer updated = reload(customer);
        assertThat(updated.getEmail()).isEqualTo("sathya.new@yahoo.com");
        assertThat(updated.getContactChangedAt()).isNotNull();
        assertThat(requestStatus(requestId)).isEqualTo("VERIFIED");
        // The OLD address is alerted, so the real owner notices an unauthorised change
        verify(notificationService).sendContactChangedAlert(ContactType.EMAIL, EMAIL, "sathya.new@yahoo.com");
    }

    @Test
    void correctOtpChangesThePhoneNumber() throws Exception {
        // Formatting characters are removed before the number is stored
        long requestId = startChange("PHONE", "98765 43299");

        verifyChange(requestId, lastOtp(ContactType.PHONE)).andExpect(status().isOk());

        assertThat(reload(customer).getPhoneNumber()).isEqualTo("9876543299");
        verify(notificationService).sendContactChangedAlert(ContactType.PHONE, PHONE, "9876543299");
    }

    @Test
    void otpIsSentToTheNewContactAndTheResponseMasksIt() throws Exception {
        requestChange(customer.getCustomerId(), "EMAIL", "sathya.new@yahoo.com")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.otpSentTo").value(not("sathya.new@yahoo.com")));

        verify(notificationService).sendOtp(eq(ContactType.EMAIL), eq("sathya.new@yahoo.com"), anyString(), anyLong());
    }

    @Test
    void successfulChangesAreInTheAuditLog() throws Exception {
        long emailRequest = startChange("EMAIL", "sathya.new@yahoo.com");
        verifyChange(emailRequest, lastOtp(ContactType.EMAIL)).andExpect(status().isOk());
        long phoneRequest = startChange("PHONE", "9876543299");
        verifyChange(phoneRequest, lastOtp(ContactType.PHONE)).andExpect(status().isOk());

        mockMvc.perform(get("/api/customers/" + customer.getCustomerId() + "/audit-log").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.action == 'EMAIL_CHANGED' && @.oldValue == '" + EMAIL
                        + "' && @.newValue == 'sathya.new@yahoo.com')]", hasSize(1)))
                .andExpect(jsonPath("$[?(@.action == 'PHONE_CHANGED' && @.oldValue == '" + PHONE
                        + "' && @.newValue == '9876543299')]", hasSize(1)));
    }

    // ---- Wrong, expired and reused OTPs ----

    @Test
    void wrongOtpIsRejectedAndCountsAnAttempt() throws Exception {
        long requestId = startChange("EMAIL", "sathya.new@yahoo.com");

        verifyChange(requestId, wrongOtp(lastOtp(ContactType.EMAIL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Incorrect OTP. 2 attempt(s) left."));

        assertThat(reload(customer).getEmail()).isEqualTo(EMAIL);
        assertThat(requestStatus(requestId)).isEqualTo("PENDING");
    }

    @Test
    void thirdWrongOtpBlocksTheRequestEvenForTheCorrectOtp() throws Exception {
        long requestId = startChange("EMAIL", "sathya.new@yahoo.com");
        String otp = lastOtp(ContactType.EMAIL);

        verifyChange(requestId, wrongOtp(otp)).andExpect(status().isBadRequest());
        verifyChange(requestId, wrongOtp(otp)).andExpect(status().isBadRequest());
        verifyChange(requestId, wrongOtp(otp))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Too many incorrect attempts. Please start a new request."));

        verifyChange(requestId, otp)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "This request is no longer pending (status: FAILED). Please start a new request."));
        assertThat(reload(customer).getEmail()).isEqualTo(EMAIL);
    }

    @Test
    void expiredOtpIsRejected() throws Exception {
        long requestId = startChange("EMAIL", "sathya.new@yahoo.com");
        jdbcTemplate.update("UPDATE contact_change_requests SET expires_at = now() - interval '1 minute' "
                + "WHERE request_id = ?", requestId);

        verifyChange(requestId, lastOtp(ContactType.EMAIL))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("OTP has expired. Please start a new request."));

        assertThat(requestStatus(requestId)).isEqualTo("EXPIRED");
        assertThat(reload(customer).getEmail()).isEqualTo(EMAIL);
    }

    @Test
    void usedOtpCannotBeUsedAgain() throws Exception {
        long requestId = startChange("EMAIL", "sathya.new@yahoo.com");
        String otp = lastOtp(ContactType.EMAIL);
        verifyChange(requestId, otp).andExpect(status().isOk());

        verifyChange(requestId, otp)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "This request is no longer pending (status: VERIFIED). Please start a new request."));
    }

    @Test
    void newRequestCancelsTheEarlierOne() throws Exception {
        long firstRequest = startChange("EMAIL", "sathya.first@yahoo.com");
        String firstOtp = lastOtp(ContactType.EMAIL);
        startChange("EMAIL", "sathya.second@yahoo.com");

        verifyChange(firstRequest, firstOtp)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "This request is no longer pending (status: CANCELLED). Please start a new request."));
        assertThat(reload(customer).getEmail()).isEqualTo(EMAIL);
    }

    @Test
    void otpMustBeSixDigits() throws Exception {
        long requestId = startChange("EMAIL", "sathya.new@yahoo.com");

        verifyChange(requestId, "12ab")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("OTP must be 6 digits"));
    }

    @Test
    void unknownRequestIsNotFound() throws Exception {
        verifyChange(999999L, "123456")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Contact change request not found: 999999"));
    }

    // ---- Invalid new values ----

    @Test
    void sameEmailAsNowIsRejected() throws Exception {
        requestChange(customer.getCustomerId(), "EMAIL", "SATHYA@gmail.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("New value is the same as the current one."));

        verify(notificationService, never()).sendOtp(any(), anyString(), anyString(), anyLong());
    }

    @Test
    void invalidPhoneNumberIsRejected() throws Exception {
        requestChange(customer.getCustomerId(), "PHONE", "12345")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid phone number: 12345"));
    }

    @Test
    void emailOfAnotherCustomerIsRejected() throws Exception {
        createCustomer("taken@gmail.com", "9876500000", PASSWORD);

        requestChange(customer.getCustomerId(), "EMAIL", "taken@gmail.com")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email address is already registered to another customer."));
    }

    @Test
    void phoneOfAnotherCustomerIsRejected() throws Exception {
        createCustomer("other@gmail.com", "9876500000", PASSWORD);

        requestChange(customer.getCustomerId(), "PHONE", "9876500000")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Phone number is already registered to another customer."));
    }

    @Test
    void emailTakenWhileTheRequestWasPendingIsRejected() throws Exception {
        long requestId = startChange("EMAIL", "sathya.new@yahoo.com");
        createCustomer("sathya.new@yahoo.com", "9876500000", PASSWORD);

        verifyChange(requestId, lastOtp(ContactType.EMAIL))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email address is already registered to another customer."));
        assertThat(reload(customer).getEmail()).isEqualTo(EMAIL);
    }

    // ---- Only the customer themselves ----

    @Test
    void cannotChangeAnotherCustomersContact() throws Exception {
        Customer other = createCustomer("other@gmail.com", "9876500000", PASSWORD);

        requestChange(other.getCustomerId(), "EMAIL", "stolen@gmail.com")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied."));

        assertThat(reload(other).getEmail()).isEqualTo("other@gmail.com");
    }
}
