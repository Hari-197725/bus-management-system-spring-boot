package com.project.bus_reservation.exception.builder;

import com.project.bus_reservation.exception.custom.BadRequestException;
import com.project.bus_reservation.exception.custom.ConflictException;
import com.project.bus_reservation.exception.custom.ForbiddenException;
import com.project.bus_reservation.exception.response.ErrorResponse;
import com.project.bus_reservation.exception.custom.NotFoundException;
import com.project.bus_reservation.exception.custom.UnauthorizedException;
import com.project.bus_reservation.exception.handler.UnauthorizedExceptionHandler;
import com.project.bus_reservation.exception.handler.BadRequestExceptionHandler;
import com.project.bus_reservation.exception.handler.ConflictExceptionHandler;
import com.project.bus_reservation.exception.handler.ExceptionHandlerStrategy;
import com.project.bus_reservation.exception.handler.ForbiddenExceptionHandler;
import com.project.bus_reservation.exception.handler.MethodArgumentNotValidExceptionHandler;
import com.project.bus_reservation.exception.handler.NotFoundExceptionHandler;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.util.HashMap;
import java.util.Map;

public class ExceptionResponseBuilder {
    private static final Map<Class<? extends Exception>, ExceptionHandlerStrategy> strategies = new HashMap<>();

    static {
        strategies.put(NotFoundException.class, new NotFoundExceptionHandler());
        strategies.put(BadRequestException.class, new BadRequestExceptionHandler());
        strategies.put(ConflictException.class, new ConflictExceptionHandler());
        strategies.put(ForbiddenException.class, new ForbiddenExceptionHandler());
        strategies.put(UnauthorizedException.class, new UnauthorizedExceptionHandler());
        strategies.put(MethodArgumentNotValidException.class, new MethodArgumentNotValidExceptionHandler());
    }

    public static ResponseEntity<ErrorResponse> build(Exception exception) {
        ExceptionHandlerStrategy handlerStrategy = strategies.get(exception.getClass());
        if (handlerStrategy != null) {
            return handlerStrategy.handle(exception);
        }

        exception.printStackTrace();
        ErrorResponse errorResponse = new ErrorResponse(
                "INTERNAL_SERVER_ERROR", exception.getMessage() != null ? exception.getMessage() : "An unexpected error occurred"
        );

        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
    }
}
