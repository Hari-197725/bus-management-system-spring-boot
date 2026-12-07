package com.project.bus_reservation.auth.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Refresh token exchange request")
public class RefreshTokenRequest {

    @NotBlank
    @Schema(description = "Firebase refresh token returned by login or a previous refresh")
    private String refreshToken;
}
