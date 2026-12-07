package com.project.bus_reservation.exception.custom;

import com.project.bus_reservation.exception.enums.ErrorCode;
import lombok.Getter;

@Getter
public class UnauthorizedException extends RuntimeException {
    private final ErrorCode code;

    public UnauthorizedException(ErrorCode errorCode, String message) {
        super(message);
        this.code = errorCode;
    }
}
