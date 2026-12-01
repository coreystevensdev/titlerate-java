package dev.coreystevens.titlerate.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    // a well-formed request naming an unseeded state/policy combo is a missing resource, not a server fault
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(IllegalArgumentException ex) {
        return body(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    // PremiumRequest carries a sentence for every constraint and Spring's default
    // 400 body carries status, error and path with no reason, so a caller sending
    // amount=0 read "Bad Request" while the record already said "amount must be
    // at least $1". Messages are sorted so a request failing two constraints
    // returns them in a stable order.
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleInvalid(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
            .map(FieldError::getDefaultMessage)
            .filter(Objects::nonNull)
            .sorted()
            .collect(Collectors.joining(" "));
        return body(HttpStatus.BAD_REQUEST, message.isBlank() ? "The request was not valid." : message);
    }

    // A policyType outside the enum, or an amount sent as a string, fails in
    // Jackson before validation runs, so it never reaches the handler above.
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadable() {
        return body(HttpStatus.BAD_REQUEST,
            "The request body could not be read. state is PA or NJ, policyType is OWNER or LENDER, amount is a number.");
    }

    private static ResponseEntity<Map<String, Object>> body(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of(
            "status", status.value(),
            "error", status.getReasonPhrase(),
            "message", message,
            "timestamp", Instant.now().toString()
        ));
    }
}
