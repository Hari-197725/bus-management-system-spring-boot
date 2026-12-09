package com.project.bus_reservation.auth.firebase;

import com.project.bus_reservation.config.security.FirebaseUserDetails;
import com.project.bus_reservation.exception.custom.BadRequestException;
import com.project.bus_reservation.exception.custom.ConflictException;
import com.project.bus_reservation.exception.custom.NotFoundException;
import com.project.bus_reservation.exception.custom.UnauthorizedException;
import com.project.bus_reservation.exception.enums.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;

/**
 * Public entry point for Firebase Authentication user and session operations.
 *
 * <p>This class only orchestrates. The work is done by package-private collaborators:
 * <ul>
 *   <li>{@link CurrentFirebaseUser}: the user authenticated for the current request</li>
 *   <li>{@link FirebaseRestAuthClient}: Identity Toolkit / Secure Token REST calls (sign-in, refresh)</li>
 *   <li>{@link FirebaseAdminAuthClient}: Admin SDK calls (custom tokens, revocation)</li>
 * </ul>
 *
 * <p>A backend cannot hold a Firebase client session. Sign-in calls Firebase's REST API on the
 * user's behalf, and sign-out revokes refresh tokens server-side. ID tokens that were already issued
 * stay valid until they expire (up to 1 hour) unless verified with {@code verifyIdToken(token, true)}.
 * Mobile and web apps should normally sign in with the Firebase client SDK instead.
 */
@Slf4j
@Service
public class FBUserManagement {

    private final CurrentFirebaseUser currentFirebaseUser;
    private final FirebaseRestAuthClient restAuthClient;
    private final FirebaseAdminAuthClient adminAuthClient;

    FBUserManagement(CurrentFirebaseUser currentFirebaseUser,
                           FirebaseRestAuthClient restAuthClient,
                           FirebaseAdminAuthClient adminAuthClient) {
        this.currentFirebaseUser = currentFirebaseUser;
        this.restAuthClient = restAuthClient;
        this.adminAuthClient = adminAuthClient;
    }

    /** The Firebase user authenticated for the current request, or empty if there is none. */
    public Optional<FirebaseUserDetails> currentUser() {
        return currentFirebaseUser.get();
    }

    /** True if the current request carried a valid Firebase ID token. */
    public boolean isUserLoggedIn() {
        return currentFirebaseUser.isLoggedIn();
    }

    /**
     * Creates a Firebase email/password account, signs the new user in, and emails them a
     * verification link. This creates the Firebase identity only; the app's user profile is still
     * created via {@code POST /api/v1/user} using the returned ID token.
     *
     * <p>If the verification email cannot be sent (for example the daily email quota is used up),
     * sign-up still succeeds because the account already exists; {@link SignUpResult#verificationEmailSent()}
     * is then false and the client can retry with {@link #sendEmailVerification}.
     *
     * @param displayName optional; may be null
     */
    public SignUpResult signUp(String email, String password, String displayName) {
        FirebaseSession session = restAuthClient.signUp(email, password, displayName);
        boolean emailSent;
        try {
            restAuthClient.sendEmailVerification(session.idToken());
            emailSent = true;
        } catch (RuntimeException e) {
            log.warn("Sign-up succeeded but the verification email failed for uid {}: {}",
                    session.uid(), e.getMessage());
            emailSent = false;
        }
        return new SignUpResult(session, emailSent);
    }

    /** Result of {@link #signUp}: the new user's tokens and whether the verification email went out. */
    public record SignUpResult(FirebaseSession session, boolean verificationEmailSent) {
    }

    /**
     * Emails the current user a verification link (Firebase sends it using the console template).
     * After the user clicks it, {@code email_verified} becomes true in the next ID token issued,
     * so the client should refresh its token.
     *
     * @param idToken the caller's current Firebase ID token (from the Authorization header)
     * @return the address the email was sent to
     */
    public String sendEmailVerification(String idToken) {
        FirebaseUserDetails user = currentFirebaseUser.get().orElseThrow(() ->
                new UnauthorizedException(ErrorCode.UNAUTHORIZED, "No user is signed in"));
        if (user.getEmail() == null || user.getEmail().isBlank()) {
            throw new BadRequestException(ErrorCode.INVALID_REQUEST, "This account has no email address to verify");
        }
        if (user.isEmailVerified()) {
            throw new ConflictException(ErrorCode.EMAIL_ALREADY_VERIFIED, "Email address is already verified");
        }
        return restAuthClient.sendEmailVerification(idToken);
    }

    /** Signs in with email and password and returns an ID token plus a refresh token. */
    public FirebaseSession signIn(String email, String password) {
        return restAuthClient.signInWithPassword(email, password);
    }

    /**
     * Emails a password reset link to {@code email}. Completes normally even when no active account
     * uses that address, so callers cannot tell which emails are registered.
     */
    public void sendPasswordResetEmail(String email) {
        try {
            restAuthClient.sendPasswordResetEmail(email);
        } catch (NotFoundException e) {
            log.debug("Password reset requested for an unknown or disabled account");
        }
    }

    /** Exchanges a custom token (see {@link #generateCustomToken}) for an ID token and refresh token. */
    public FirebaseSession signInWithCustomToken(String customToken) {
        return restAuthClient.signInWithCustomToken(customToken);
    }

    /**
     * Exchanges a refresh token for a fresh 1-hour ID token. Firebase may also rotate the refresh
     * token, so clients should store the one in the result.
     */
    public FirebaseSession generateAccessToken(String refreshToken) {
        return restAuthClient.refreshIdToken(refreshToken);
    }

    /**
     * Mints a Firebase custom token for {@code uid}. This is NOT an ID token and the backend cannot
     * verify it; the client exchanges it within 1 hour via {@code signInWithCustomToken}.
     */
    public String generateCustomToken(String uid) {
        return adminAuthClient.createCustomToken(uid, Map.of());
    }

    /** Mints a custom token carrying extra claims (reserved names such as sub/iss/aud are rejected). */
    public String generateCustomToken(String uid, Map<String, Object> claims) {
        return adminAuthClient.createCustomToken(uid, claims);
    }

    /**
     * Revokes every refresh token for {@code uid}, signing the user out on all devices.
     *
     * @return the time (epoch millis) before which tokens for this user are no longer valid
     */
    public long revokeRefreshToken(String uid) {
        return adminAuthClient.revokeRefreshTokens(uid);
    }

    /**
     * Signs out the current user everywhere by revoking their refresh tokens, then clears this
     * request's security context.
     */
    public void signOut() {
        FirebaseUserDetails user = currentFirebaseUser.get().orElseThrow(() ->
                new UnauthorizedException(ErrorCode.UNAUTHORIZED, "No user is signed in"));
        adminAuthClient.revokeRefreshTokens(user.getUid());
        currentFirebaseUser.clear();
    }
}
