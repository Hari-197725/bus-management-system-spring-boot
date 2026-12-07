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
@Schema(description = "The authenticated Firebase user")
public class CurrentUserResponse {

    private String uid;
    private String email;
    private String name;
    private String picture;
    private boolean emailVerified;
}
