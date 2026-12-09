package com.project.bus_reservation.auth.firebase;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuthException;
import com.project.bus_reservation.exception.custom.BadRequestException;
import com.project.bus_reservation.exception.custom.ConflictException;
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

    /**
     * Maps an accounts:signUp error. Unlike sign-in, sign-up reports specific problems (taken email,
     * weak password) because the user has to fix them; anything else falls back to {@link #fromRestError}.
     */
    RuntimeException fromSignUpError(RestClientResponseException e) {
        FirebaseError error = parse(e.getResponseBodyAsString());
        return switch (error.code()) {
            case "EMAIL_EXISTS" -> new ConflictException(ErrorCode.EMAIL_ALREADY_EXISTS,
                    "An account with this email already exists");
            case "WEAK_PASSWORD", "PASSWORD_DOES_NOT_MEET_REQUIREMENTS" -> new BadRequestException(
                    ErrorCode.WEAK_PASSWORD,
                    error.detail() != null ? error.detail() : "Password does not meet the password policy");
            case "INVALID_EMAIL", "MISSING_EMAIL" -> new BadRequestException(ErrorCode.INVALID_REQUEST,
                    "Email address is invalid");
            case "MISSING_PASSWORD" -> new BadRequestException(ErrorCode.INVALID_REQUEST, "Password is required");
            case "ADMIN_ONLY_OPERATION" -> new ForbiddenException(ErrorCode.ACCESS_DENIED,
                    "Self sign-up is disabled for this project");
            default -> fromRestError(e);
        };
    }

    /** Maps an accounts:sendOobCode (VERIFY_EMAIL) error. */
    RuntimeException fromSendEmailVerificationError(RestClientResponseException e) {
        return switch (parse(e.getResponseBodyAsString()).code()) {
            case "INVALID_ID_TOKEN", "TOKEN_EXPIRED", "USER_NOT_FOUND", "CREDENTIAL_TOO_OLD_LOGIN_AGAIN" ->
                    new UnauthorizedException(ErrorCode.UNAUTHORIZED,
                            "Your session is invalid or expired. Please sign in again");
            default -> fromRestError(e);
        };
    }

    /**
     * Maps an accounts:sendOobCode (PASSWORD_RESET) error. Unknown and disabled accounts become a
     * {@link NotFoundException}, which the caller hides, so the API never reveals which emails exist.
     */
    RuntimeException fromSendPasswordResetError(RestClientResponseException e) {
        return switch (parse(e.getResponseBodyAsString()).code()) {
            case "EMAIL_NOT_FOUND", "USER_NOT_FOUND", "USER_DISABLED" ->
                    new NotFoundException(ErrorCode.USER_NOT_FOUND, "No active account for this email");
            case "INVALID_EMAIL", "MISSING_EMAIL" -> new BadRequestException(ErrorCode.INVALID_REQUEST,
                    "Email address is invalid");
            case "RESET_PASSWORD_EXCEED_LIMIT" -> new BadRequestException(ErrorCode.TOO_MANY_REQUESTS,
                    "Too many password reset requests. Please try again later");
            default -> fromRestError(e);
        };
    }

    /** Maps a REST error body ({"error":{"message":"CODE : detail"}}) to an application exception. */
    RuntimeException fromRestError(RestClientResponseException e) {
        String code = parse(e.getResponseBodyAsString()).code();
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

    /** Splits "CODE : detail" (e.g. "WEAK_PASSWORD : Password should be at least 6 characters"). */
    private FirebaseError parse(String body) {
        try {
            ErrorBody parsed = objectMapper.readValue(body, ErrorBody.class);
            if (parsed != null && parsed.error() != null && parsed.error().message() != null) {
                String[] parts = parsed.error().message().split(":", 2);
                String detail = parts.length > 1 && !parts[1].isBlank() ? parts[1].trim() : null;
                return new FirebaseError(parts[0].trim(), detail);
            }
        } catch (RuntimeException ignored) {
            // Non-JSON body; fall through.
        }
        return new FirebaseError("UNKNOWN", null);
    }

    // ---- Firebase REST error payload (private to this translator) ------------------------------

    private record FirebaseError(String code, String detail) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ErrorBody(ErrorDetail error) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ErrorDetail(int code, String message) {
    }
}
