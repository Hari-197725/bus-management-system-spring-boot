package com.project.bus_reservation.auth.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Firebase tokens. Send idToken as 'Authorization: Bearer <idToken>'; use refreshToken to get a new idToken when it expires.")
public class AuthTokenResponse {

    @Schema(description = "Firebase ID token (JWT), valid for about 1 hour")
    private String idToken;

    @Schema(description = "Long-lived refresh token; store securely")
    private String refreshToken;

    @Schema(description = "Seconds until idToken expires", example = "3600")
    private long expiresIn;

    @Schema(example = "Bearer")
    private String tokenType;

    @Schema(description = "Firebase user ID")
    private String uid;

    @Schema(description = "User email (absent on refresh responses)")
    private String email;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Sign-up only: whether the verification email was sent. If false, call POST /api/v1/auth/verify-email to retry.")
    private Boolean verificationEmailSent;
}
