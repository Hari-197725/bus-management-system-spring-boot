package com.project.bus_reservation.auth.firebase;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Internal: Firebase Auth REST settings: the Web API key and the base URLs.
 * When {@code FIREBASE_AUTH_EMULATOR_HOST} is set (the same variable the Admin SDK honours),
 * the URLs point at the local Auth emulator.
 */
@Component
class FirebaseAuthApiConfig {

    private static final String IDENTITY_TOOLKIT_PATH = "identitytoolkit.googleapis.com/v1";
    private static final String SECURE_TOKEN_PATH = "securetoken.googleapis.com/v1";

    private final String webApiKey;
    private final String identityToolkitUrl;
    private final String secureTokenUrl;

    FirebaseAuthApiConfig(@Value("${firebase.web-api-key:}") String webApiKey) {
        this.webApiKey = webApiKey;
        String emulatorHost = System.getenv("FIREBASE_AUTH_EMULATOR_HOST");
        String base = StringUtils.hasText(emulatorHost) ? "http://" + emulatorHost + "/" : "https://";
        this.identityToolkitUrl = base + IDENTITY_TOOLKIT_PATH;
        this.secureTokenUrl = base + SECURE_TOKEN_PATH;
    }

    /** The Web API key; fails fast with a clear message if it was not configured. */
    String requireWebApiKey() {
        if (!StringUtils.hasText(webApiKey)) {
            throw new IllegalStateException("firebase.web-api-key is not configured");
        }
        return webApiKey;
    }

    String identityToolkitUrl() {
        return identityToolkitUrl;
    }

    String secureTokenUrl() {
        return secureTokenUrl;
    }
}
