package com.project.bus_reservation.auth.firebase;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Internal: Firebase Admin SDK operations (custom tokens, refresh-token revocation). */
@Slf4j
@Component
class FirebaseAdminAuthClient {

    private final FirebaseAuth firebaseAuth;
    private final FirebaseAuthErrorTranslator errorTranslator;

    FirebaseAdminAuthClient(FirebaseAuth firebaseAuth, FirebaseAuthErrorTranslator errorTranslator) {
        this.firebaseAuth = firebaseAuth;
        this.errorTranslator = errorTranslator;
    }

    /**
     * Mints a custom token for an existing user. Firebase would mint one for any uid, and signing in
     * with it creates that user, so the uid is looked up first (USER_NOT_FOUND becomes a 404).
     */
    String createCustomToken(String uid, Map<String, Object> claims) {
        try {
            firebaseAuth.getUser(uid);
            String token = claims == null || claims.isEmpty()
                    ? firebaseAuth.createCustomToken(uid)
                    : firebaseAuth.createCustomToken(uid, claims);
            log.info("Minted custom token for uid {}", uid);
            return token;
        } catch (FirebaseAuthException e) {
            throw errorTranslator.fromAdminError(e, uid);
        }
    }

    /** Revokes all refresh tokens for {@code uid} and returns the new tokens-valid-after time (epoch ms). */
    long revokeRefreshTokens(String uid) {
        try {
            firebaseAuth.revokeRefreshTokens(uid);
            long validAfter = firebaseAuth.getUser(uid).getTokensValidAfterTimestamp();
            log.debug("Revoked refresh tokens for uid {}", uid);
            return validAfter;
        } catch (FirebaseAuthException e) {
            throw errorTranslator.fromAdminError(e, uid);
        }
    }
}
