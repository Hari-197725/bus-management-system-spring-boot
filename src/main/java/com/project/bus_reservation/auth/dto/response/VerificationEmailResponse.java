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
@Schema(description = "Result of requesting a verification email")
public class VerificationEmailResponse {

    @Schema(description = "Address the verification email was sent to", example = "user@example.com")
    private String email;

    @Schema(example = "Verification email sent. Refresh your token after clicking the link.")
    private String message;
}
