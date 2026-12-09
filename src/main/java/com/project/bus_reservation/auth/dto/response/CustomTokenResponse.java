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
@Schema(description = "A Firebase custom token minted for a user")
public class CustomTokenResponse {

    @Schema(description = "Firebase user ID the token signs in as")
    private String uid;

    @Schema(description = "Custom token; exchange it at POST /api/v1/auth/login/custom-token. It is not an ID token and cannot be used as a Bearer token")
    private String customToken;

    @Schema(description = "Seconds until the custom token can no longer be exchanged", example = "3600")
    private long expiresInSeconds;
}
