package io.github.erkutoguz.ledgercore.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank
        @Email
        @Size(max = 255)
        String email,

        @NotBlank
        @Size(min = 8)
        String password
) {
    public RegisterRequest {
        email = email == null ? null : email.trim();
    }
}
