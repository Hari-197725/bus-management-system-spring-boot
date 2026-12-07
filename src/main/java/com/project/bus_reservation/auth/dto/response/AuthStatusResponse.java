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
@Schema(description = "Whether the request carried a valid Firebase ID token")
public class AuthStatusResponse {

    private boolean loggedIn;

    @Schema(description = "Firebase user ID when logged in, otherwise null")
    private String uid;
}
