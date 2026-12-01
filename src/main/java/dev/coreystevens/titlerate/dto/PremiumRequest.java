package dev.coreystevens.titlerate.dto;

import dev.coreystevens.titlerate.model.PolicyType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;

// Every message names its own field, because the handler returns them to the
// caller verbatim and the bean defaults ("must not be null") do not say which
// field they are about.
public record PremiumRequest(
    @NotBlank(message = "state is required")
    @Pattern(regexp = "PA|NJ", message = "state must be PA or NJ")
    String state,

    @NotNull(message = "policyType is required, OWNER or LENDER")
    PolicyType policyType,

    @NotNull(message = "amount is required")
    @DecimalMin(value = "1.00", message = "amount must be at least $1")
    BigDecimal amount,

    boolean simultaneousIssue
) {}
