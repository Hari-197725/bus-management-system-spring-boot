package com.project.bus_reservation.auth.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Result of requesting a password reset email")
public class ForgotPasswordResponse {

    @Schema(example = "If an account exists for this email, a password reset link has been sent.")
    private String message;
}
