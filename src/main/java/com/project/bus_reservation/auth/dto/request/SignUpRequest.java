package com.project.bus_reservation.auth.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Email and password sign-up request")
public class SignUpRequest {

    @NotBlank
    @Pattern(regexp = "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$", message = "Invalid email format. Example: user@example.com")
    @Schema(example = "user@example.com")
    private String email;

    @NotBlank
    @Size(min = 6, max = 4096, message = "Password must be between 6 and 4096 characters")
    @Schema(description = "Account password. Firebase's password policy may add further rules.", accessMode = Schema.AccessMode.WRITE_ONLY)
    private String password;

    @Size(max = 100)
    @Schema(description = "Optional display name", example = "Hari")
    private String displayName;
}
