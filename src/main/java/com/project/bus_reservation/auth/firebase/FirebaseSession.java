package com.project.bus_reservation.auth.firebase;

/**
 * Tokens returned by a Firebase sign-in or token refresh.
 * {@code idToken} goes in {@code Authorization: Bearer <idToken>}.
 */
public record FirebaseSession(String uid, String email, String idToken, String refreshToken, long expiresInSeconds) {

    @Override
    public String toString() {
        // Keep tokens out of logs and exception messages.
        return "FirebaseSession[uid=" + uid + ", email=" + email + ", expiresInSeconds=" + expiresInSeconds + "]";
    }
}
