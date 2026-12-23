package io.github.erkutoguz.ledgercore.ledger.dto;

import jakarta.validation.constraints.Size;

public record ReverseRequest(
        @Size(max = 255, message = "description must be at most 255 characters") String description
) {
}