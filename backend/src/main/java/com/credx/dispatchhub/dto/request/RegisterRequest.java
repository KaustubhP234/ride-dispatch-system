package com.credx.dispatchhub.dto.request;

import com.credx.dispatchhub.enums.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(

        @NotBlank(message = "Email is required")
        @Email(message = "Email must be a valid address")
        String email,

        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 100, message = "Password must be between 8 and 100 characters")
        String password,

        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 100, message = "Full name must be between 2 and 100 characters")
        String fullName,

        // Accepts common human-typed formats (optional leading '+', spaces,
        // dashes, parentheses/dots as separators) - this is a loose "does it
        // look like a phone number" sanity check only. AuthService normalizes
        // whatever passes this into strict E.164 before it's persisted, and
        // rejects anything that can't be normalized into a valid number.
        @NotBlank(message = "Phone number is required")
        @Pattern(regexp = "^\\+?[0-9()\\-.\\s]{7,20}$", message = "Phone number must contain only digits and common separators")
        String phoneNumber,

        @NotNull(message = "Role is required")
        UserRole role
) {
}
