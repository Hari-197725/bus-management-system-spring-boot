package com.project.bus_reservation.exception.handler;

import com.project.bus_reservation.exception.custom.UnauthorizedException;
import com.project.bus_reservation.exception.response.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

public class UnauthorizedExceptionHandler implements ExceptionHandlerStrategy {

    @Override
    public ResponseEntity<ErrorResponse> handle(Exception exception) {
        UnauthorizedException unauthorizedException = (UnauthorizedException) exception;
        ErrorResponse errorResponse = new ErrorResponse(
                unauthorizedException.getCode().name(),
                unauthorizedException.getMessage()
        );
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorResponse);
    }
}
