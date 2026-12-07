package com.project.bus_reservation.auth.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Email and password sign-in request")
public class LoginRequest {

    @NotBlank
    @Pattern(regexp = "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$", message = "Invalid email format. Example: user@example.com")
    @Schema(example = "user@example.com")
    private String email;

    @NotBlank
    @Schema(description = "Account password", accessMode = Schema.AccessMode.WRITE_ONLY)
    private String password;
}
