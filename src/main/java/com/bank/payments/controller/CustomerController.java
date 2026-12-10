package com.bank.payments.controller;

import com.bank.payments.dto.ContactChangeResponse;
import com.bank.payments.dto.CreateCustomerRequest;
import com.bank.payments.dto.StartContactChangeRequest;
import com.bank.payments.dto.VerifyOtpRequest;
import com.bank.payments.model.Customer;
import com.bank.payments.model.CustomerAuditLog;
import com.bank.payments.security.CustomerPrincipal;
import com.bank.payments.service.ContactChangeService;
import com.bank.payments.service.CustomerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "Customers", description = "Customer records, contact changes with OTP, and audit log")
@RequestMapping("/api/customers")
public class CustomerController {

    private final CustomerService customerService;
    private final ContactChangeService contactChangeService;

    public CustomerController(CustomerService customerService, ContactChangeService contactChangeService) {
        this.customerService = customerService;
        this.contactChangeService = contactChangeService;
    }

    // ADMIN only (see SecurityConfig)
    @Operation(summary = "Create a customer", description = "Bank staff (ADMIN) only. The customer then registers online to set a password.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Customer addCustomer(@Valid @RequestBody CreateCustomerRequest request) {
        Customer customer = new Customer(request.firstName(), request.lastName(),
                request.email(), request.phoneNumber());
        return customerService.addCustomer(customer);
    }

    // ADMIN only (see SecurityConfig)
    @Operation(summary = "List all customers", description = "Bank staff (ADMIN) only.")
    @GetMapping
    public List<Customer> getAllCustomers() {
        return customerService.getAllCustomers();
    }

    @Operation(summary = "Get a customer", description = "Customers can only see themselves; bank staff can see anyone.")
    @GetMapping("/{customerId}")
    public Customer getCustomer(@AuthenticationPrincipal CustomerPrincipal principal,
                                @PathVariable Long customerId) {
        requireAccess(principal, customerId);
        return customerService.findCustomerById(customerId);
    }

    // ADMIN only (see SecurityConfig)
    @Operation(summary = "Delete a customer", description = "Bank staff (ADMIN) only.")
    @DeleteMapping("/{customerId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCustomer(@PathVariable Long customerId) {
        customerService.deleteCustomer(customerId);
    }

    // Only the customer themselves can change their email or phone, not even bank staff
    @Operation(summary = "Start an email or phone change", description = "Only the customer themselves. Sends a one-time password (OTP) to confirm the change.")
    @PostMapping("/{customerId}/contact-change")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ContactChangeResponse requestContactChange(@AuthenticationPrincipal CustomerPrincipal principal,
                                                      @PathVariable Long customerId,
                                                      @Valid @RequestBody StartContactChangeRequest request) {
        requireSelf(principal, customerId);
        return contactChangeService.requestChange(customerId, request.contactType(), request.newValue());
    }

    @Operation(summary = "Confirm a contact change with the OTP", description = "Starts a cooling period during which large transfers are blocked.")
    @PostMapping("/{customerId}/contact-change/{requestId}/verify")
    public Customer verifyContactChange(@AuthenticationPrincipal CustomerPrincipal principal,
                                        @PathVariable Long customerId, @PathVariable Long requestId,
                                        @Valid @RequestBody VerifyOtpRequest request) {
        requireSelf(principal, customerId);
        return contactChangeService.verifyChange(customerId, requestId, request.otp());
    }

    @Operation(summary = "Get a customer's audit log", description = "Changes made to the customer record, newest first.")
    @GetMapping("/{customerId}/audit-log")
    public List<CustomerAuditLog> getAuditLog(@AuthenticationPrincipal CustomerPrincipal principal,
                                              @PathVariable Long customerId) {
        requireAccess(principal, customerId);
        return customerService.getAuditLog(customerId);
    }

    // AccessDeniedException is turned into the 403 JSON response by SecurityConfig
    private void requireAccess(CustomerPrincipal principal, Long customerId) {
        if (!principal.canAccessCustomer(customerId)) {
            throw new AccessDeniedException("Access denied.");
        }
    }

    private void requireSelf(CustomerPrincipal principal, Long customerId) {
        if (!principal.getCustomerId().equals(customerId)) {
            throw new AccessDeniedException("Access denied.");
        }
    }
}
