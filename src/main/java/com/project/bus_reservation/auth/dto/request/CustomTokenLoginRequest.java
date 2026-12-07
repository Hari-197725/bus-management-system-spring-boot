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
@Schema(description = "Custom token sign-in request")
public class CustomTokenLoginRequest {

    @NotBlank
    @Schema(description = "Firebase custom token minted by a trusted server (valid for 1 hour)")
    private String customToken;
}
