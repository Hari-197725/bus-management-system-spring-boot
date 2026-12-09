package com.project.bus_reservation.auth.controller;

import com.project.bus_reservation.auth.dto.request.CustomTokenLoginRequest;
import com.project.bus_reservation.auth.dto.request.ForgotPasswordRequest;
import com.project.bus_reservation.auth.dto.request.LoginRequest;
import com.project.bus_reservation.auth.dto.request.RefreshTokenRequest;
import com.project.bus_reservation.auth.dto.request.SignUpRequest;
import com.project.bus_reservation.auth.dto.response.AuthStatusResponse;
import com.project.bus_reservation.auth.dto.response.AuthTokenResponse;
import com.project.bus_reservation.auth.dto.response.CurrentUserResponse;
import com.project.bus_reservation.auth.dto.response.CustomTokenResponse;
import com.project.bus_reservation.auth.dto.response.ForgotPasswordResponse;
import com.project.bus_reservation.auth.dto.response.RevokeTokensResponse;
import com.project.bus_reservation.auth.dto.response.VerificationEmailResponse;
import com.project.bus_reservation.config.security.CurrentUser;
import com.project.bus_reservation.config.security.FirebaseAuthFilter;
import com.project.bus_reservation.config.security.FirebaseUserDetails;
import com.project.bus_reservation.exception.response.ErrorResponse;
import com.project.bus_reservation.auth.firebase.FBUserManagement;
import com.project.bus_reservation.auth.firebase.FBUserManagement.SignUpResult;
import com.project.bus_reservation.auth.firebase.FirebaseSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Server-side Firebase authentication endpoints.
 *
 * <p>Mobile and web apps should normally sign in with the Firebase client SDK and send the ID token
 * as {@code Authorization: Bearer <idToken>}. These endpoints are for Swagger/Postman testing and
 * thin clients. Firebase rate-limits sign-in per IP address, and every call here comes from this
 * server's IP, so heavy use (or a brute-force attempt) can produce TOO_MANY_REQUESTS for all users.
 */
@Tag(name = "Authentication", description = "Firebase sign-in, token refresh, sign-out and token revocation")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@ApiResponses(value = {
        @ApiResponse(responseCode = "400", description = "Bad Request - Invalid body, or too many attempts", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "401", description = "Unauthorized - Invalid credentials or token", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "403", description = "Forbidden - Account disabled or admin role required", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "500", description = "Internal Server Error - Unexpected server issue", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
})
public class AuthController {

    /** Firebase custom tokens always expire 1 hour after they are minted. */
    private static final long CUSTOM_TOKEN_TTL_SECONDS = 3600;

    private final FBUserManagement fbUserManagement;

    @Operation(summary = "Sign up with email and password",
            description = "Creates a Firebase account, signs the new user in and emails them a verification link. Use the returned idToken to create the app profile with POST /api/v1/user.")
    @ApiResponse(responseCode = "201", description = "Account created and signed in", content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthTokenResponse.class)))
    @ApiResponse(responseCode = "409", description = "Conflict - An account with this email already exists", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/signup")
    public ResponseEntity<AuthTokenResponse> signUp(@Valid @RequestBody SignUpRequest request) {
        SignUpResult result = fbUserManagement.signUp(request.getEmail(), request.getPassword(), request.getDisplayName());
        AuthTokenResponse response = toTokenResponse(result.session());
        response.setVerificationEmailSent(result.verificationEmailSent());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "Sign in with email and password",
            description = "Returns a Firebase ID token (about 1 hour) and a refresh token. Errors are deliberately generic to avoid revealing which emails are registered.")
    @ApiResponse(responseCode = "200", description = "Signed in", content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthTokenResponse.class)))
    @PostMapping("/login")
    public ResponseEntity<AuthTokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(toTokenResponse(
                fbUserManagement.signIn(request.getEmail(), request.getPassword())));
    }

    @Operation(summary = "Sign in with a Firebase custom token",
            description = "Exchanges a custom token minted by a trusted server for an ID token and refresh token.")
    @ApiResponse(responseCode = "200", description = "Signed in", content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthTokenResponse.class)))
    @PostMapping("/login/custom-token")
    public ResponseEntity<AuthTokenResponse> loginWithCustomToken(@Valid @RequestBody CustomTokenLoginRequest request) {
        return ResponseEntity.ok(toTokenResponse(
                fbUserManagement.signInWithCustomToken(request.getCustomToken())));
    }

    @Operation(summary = "Send a password reset email",
            description = "Public. Emails a password reset link using the Firebase email template; the link opens a page where the user sets a new password. "
                    + "The response is the same whether or not the email is registered, so it cannot be used to discover accounts. "
                    + "Existing sessions stay signed in until their tokens expire or are revoked.")
    @ApiResponse(responseCode = "202", description = "Request accepted", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ForgotPasswordResponse.class)))
    @PostMapping("/forgot-password")
    public ResponseEntity<ForgotPasswordResponse> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        fbUserManagement.sendPasswordResetEmail(request.getEmail());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(new ForgotPasswordResponse(
                "If an account exists for this email, a password reset link has been sent."));
    }

    @Operation(summary = "Refresh the ID token",
            description = "Exchanges a refresh token for a new ID token. Store the returned refresh token, since Firebase may rotate it.")
    @ApiResponse(responseCode = "200", description = "New tokens issued", content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthTokenResponse.class)))
    @PostMapping("/refresh")
    public ResponseEntity<AuthTokenResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(toTokenResponse(
                fbUserManagement.generateAccessToken(request.getRefreshToken())));
    }

    @Operation(summary = "Check whether the caller is signed in",
            description = "Public. Returns loggedIn=true when the request carries a valid Firebase ID token.")
    @ApiResponse(responseCode = "200", description = "Status returned", content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthStatusResponse.class)))
    @GetMapping("/status")
    public ResponseEntity<AuthStatusResponse> status() {
        boolean loggedIn = fbUserManagement.isUserLoggedIn();
        String uid = loggedIn
                ? fbUserManagement.currentUser().map(FirebaseUserDetails::getUid).orElse(null)
                : null;
        return ResponseEntity.ok(new AuthStatusResponse(loggedIn, uid));
    }

    @Operation(summary = "Get the signed-in user", description = "Returns the identity from the verified Firebase ID token.")
    @ApiResponse(responseCode = "200", description = "Current user", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CurrentUserResponse.class)))
    @GetMapping("/me")
    public ResponseEntity<CurrentUserResponse> me(@Parameter(hidden = true) @CurrentUser FirebaseUserDetails currentUser) {
        return ResponseEntity.ok(new CurrentUserResponse(
                currentUser.getUid(),
                currentUser.getEmail(),
                currentUser.getName(),
                currentUser.getPicture(),
                currentUser.isEmailVerified()));
    }

    @Operation(summary = "Send a verification email",
            description = "Emails the signed-in user a link to verify their address, using the Firebase email template. "
                    + "After clicking it, call /refresh (or getIdToken(true) in the app) so emailVerified becomes true.")
    @ApiResponse(responseCode = "202", description = "Verification email sent", content = @Content(mediaType = "application/json", schema = @Schema(implementation = VerificationEmailResponse.class)))
    @ApiResponse(responseCode = "409", description = "Conflict - Email is already verified", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/verify-email")
    public ResponseEntity<VerificationEmailResponse> sendVerificationEmail(
            @Parameter(hidden = true) @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        // The filter has already verified this token; Firebase needs it to identify the user.
        String idToken = authorization.substring(FirebaseAuthFilter.BEARER_PREFIX.length()).trim();
        String email = fbUserManagement.sendEmailVerification(idToken);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(new VerificationEmailResponse(email,
                "Verification email sent. Refresh your token after clicking the link."));
    }

    @Operation(summary = "Sign out everywhere",
            description = "Revokes all of the caller's refresh tokens, so no device can get a new ID token. ID tokens already issued stay valid until they expire (up to 1 hour). The client should also call signOut() in its Firebase SDK.")
    @ApiResponse(responseCode = "204", description = "Signed out")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        fbUserManagement.signOut();
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Revoke a user's refresh tokens", description = "Admin only. Signs the given user out on all devices.")
    @ApiResponse(responseCode = "200", description = "Tokens revoked", content = @Content(mediaType = "application/json", schema = @Schema(implementation = RevokeTokensResponse.class)))
    @ApiResponse(responseCode = "404", description = "Not Found - No Firebase user with this id", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/users/{uid}/revoke")
    public ResponseEntity<RevokeTokensResponse> revokeUserTokens(
            @Parameter(description = "Firebase user ID") @PathVariable String uid) {
        long validAfter = fbUserManagement.revokeRefreshToken(uid);
        return ResponseEntity.ok(new RevokeTokensResponse(uid, validAfter));
    }

    @Operation(summary = "Mint a custom token for a user",
            description = "Admin only. Returns a Firebase custom token for the given existing user, valid for 1 hour. "
                    + "Exchange it at POST /api/v1/auth/login/custom-token to get that user's ID token. "
                    + "Anyone holding the token can sign in as that user, so treat it like a password.")
    @ApiResponse(responseCode = "200", description = "Custom token minted", content = @Content(mediaType = "application/json", schema = @Schema(implementation = CustomTokenResponse.class)))
    @ApiResponse(responseCode = "404", description = "Not Found - No Firebase user with this id", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/users/{uid}/custom-token")
    public ResponseEntity<CustomTokenResponse> createCustomToken(
            @Parameter(description = "Firebase user ID") @PathVariable String uid) {
        String customToken = fbUserManagement.generateCustomToken(uid);
        return ResponseEntity.ok(new CustomTokenResponse(uid, customToken, CUSTOM_TOKEN_TTL_SECONDS));
    }

    private static AuthTokenResponse toTokenResponse(FirebaseSession session) {
        return new AuthTokenResponse(
                session.idToken(),
                session.refreshToken(),
                session.expiresInSeconds(),
                "Bearer",
                session.uid(),
                session.email(),
                null);
    }
}
