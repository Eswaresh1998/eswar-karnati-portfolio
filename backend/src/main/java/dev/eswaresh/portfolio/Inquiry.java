package dev.eswaresh.portfolio;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record Inquiry(
        @NotBlank @Pattern(regexp = "freelance|mentorship")
        String type,

        @NotBlank @Size(max = 100) @Pattern(regexp = "[^\\p{Cntrl}]*")
        String name,

        @NotBlank @Size(max = 254) @Email @Pattern(regexp = "[^@\\s]+@[^@\\s]+\\.[^@\\s.]+")
        String email,

        @NotBlank @Size(max = 3000) @Pattern(regexp = "[^\\x00]{10,}")
        String message
) {
    Inquiry {
        name = name == null ? null : name.strip();
        email = email == null ? null : email.strip();
        message = message == null ? null : message.strip();
    }
}
