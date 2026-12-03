package com.bank.payments.exception;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

// Errors that are hard to cause through a real request (a lock held by another payment, a database
// constraint the service checks normally catch first). Their internal details must not leak to the caller.
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void lockTimeoutBecomesAccountBusy() {
        ResponseEntity<ErrorResponse> response = handler.handleLockTimeout(
                new PessimisticLockingFailureException("could not obtain lock on row in relation \"accounts\""));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().message()).isEqualTo("Account is busy. Please try again.");
    }

    @Test
    void constraintViolationDoesNotExposeDatabaseDetails() {
        ResponseEntity<ErrorResponse> response = handler.handleDataIntegrity(
                new DataIntegrityViolationException("duplicate key value violates unique constraint \"uk_email\""));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().message()).isEqualTo("Request conflicts with existing data.");
    }
}
