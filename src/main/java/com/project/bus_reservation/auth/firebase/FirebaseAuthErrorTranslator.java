package com.project.bus_reservation.auth.firebase;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuthException;
import com.project.bus_reservation.exception.custom.BadRequestException;
import com.project.bus_reservation.exception.custom.ForbiddenException;
import com.project.bus_reservation.exception.custom.NotFoundException;
import com.project.bus_reservation.exception.custom.UnauthorizedException;
import com.project.bus_reservation.exception.enums.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

import java.util.Set;

/** Internal: maps Firebase REST and Admin SDK errors to the application's exceptions. */
@Slf4j
@Component
class FirebaseAuthErrorTranslator {

    private static final Set<String> INVALID_CREDENTIAL_CODES = Set.of(
            "INVALID_LOGIN_CREDENTIALS", "EMAIL_NOT_FOUND", "INVALID_PASSWORD", "INVALID_EMAIL", "MISSING_PASSWORD");
    private static final Set<String> INVALID_REFRESH_TOKEN_CODES = Set.of(
            "TOKEN_EXPIRED", "INVALID_REFRESH_TOKEN", "MISSING_REFRESH_TOKEN", "USER_NOT_FOUND", "INVALID_GRANT_TYPE");
    private static final Set<String> INVALID_CUSTOM_TOKEN_CODES = Set.of(
            "INVALID_CUSTOM_TOKEN", "CREDENTIAL_MISMATCH");

    private final ObjectMapper objectMapper;

    FirebaseAuthErrorTranslator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** Maps a REST error body ({"error":{"message":"CODE : detail"}}) to an application exception. */
    RuntimeException fromRestError(RestClientResponseException e) {
        String code = extractCode(e.getResponseBodyAsString());
        if (INVALID_CREDENTIAL_CODES.contains(code)) {
            // One generic message for all credential failures, so callers can't probe which emails exist.
            return new UnauthorizedException(ErrorCode.INVALID_CREDENTIALS, "Invalid email or password");
        }
        if (INVALID_REFRESH_TOKEN_CODES.contains(code)) {
            return new UnauthorizedException(ErrorCode.INVALID_REFRESH_TOKEN,
                    "Refresh token is invalid, expired or revoked. Please sign in again");
        }
        if (INVALID_CUSTOM_TOKEN_CODES.contains(code)) {
            return new UnauthorizedException(ErrorCode.INVALID_CUSTOM_TOKEN, "Custom token is invalid or expired");
        }
        if ("USER_DISABLED".equals(code)) {
            return new ForbiddenException(ErrorCode.USER_DISABLED, "This account has been disabled");
        }
        if ("TOO_MANY_ATTEMPTS_TRY_LATER".equals(code)) {
            return new BadRequestException(ErrorCode.TOO_MANY_REQUESTS, "Too many attempts. Please try again later");
        }
        log.warn("Firebase auth REST call failed with HTTP {} and code {}", e.getStatusCode().value(), code);
        return new IllegalStateException("Firebase auth request failed: " + code);
    }

    /** Maps an Admin SDK error to an application exception. */
    RuntimeException fromAdminError(FirebaseAuthException e, String uid) {
        if (e.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) {
            return new NotFoundException(ErrorCode.USER_NOT_FOUND, "No Firebase user found with id: " + uid);
        }
        Object code = e.getAuthErrorCode() != null ? e.getAuthErrorCode() : e.getErrorCode();
        log.warn("Firebase Admin auth call failed: {}", code);
        return new IllegalStateException("Firebase auth operation failed: " + code, e);
    }

    private String extractCode(String body) {
        try {
            ErrorBody parsed = objectMapper.readValue(body, ErrorBody.class);
            if (parsed != null && parsed.error() != null && parsed.error().message() != null) {
                // Messages may carry detail after the code, e.g. "TOO_MANY_ATTEMPTS_TRY_LATER : Access ..."
                return parsed.error().message().split(":")[0].trim();
            }
        } catch (RuntimeException ignored) {
            // Non-JSON body; fall through.
        }
        return "UNKNOWN";
    }

    // ---- Firebase REST error payload (private to this translator) ------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ErrorBody(ErrorDetail error) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ErrorDetail(int code, String message) {
    }
}
