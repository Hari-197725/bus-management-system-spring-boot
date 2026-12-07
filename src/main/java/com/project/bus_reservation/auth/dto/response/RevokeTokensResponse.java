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
@Schema(description = "Result of revoking a user's refresh tokens")
public class RevokeTokensResponse {

    private String uid;

    @Schema(description = "Epoch millis; refresh tokens issued before this time no longer work")
    private long tokensValidAfter;
}
