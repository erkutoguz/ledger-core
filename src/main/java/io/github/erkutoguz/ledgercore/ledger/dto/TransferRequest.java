package io.github.erkutoguz.ledgercore.ledger.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record TransferRequest(
        @NotNull(message = "sourceAccountId cannot be null") UUID sourceAccountId,
        @NotNull(message = "targetAccountId cannot be null") UUID targetAccountId,
        @Positive(message = "amount must be greater than 0") long amount,
        @Size(max = 255, message = "description must be at most 255 characters") String description
) { }