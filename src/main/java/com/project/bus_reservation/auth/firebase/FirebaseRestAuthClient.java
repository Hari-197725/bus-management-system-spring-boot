package com.project.bus_reservation.auth.firebase;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Internal: calls Firebase's Identity Toolkit and Secure Token REST APIs.
 * Request and response payloads are private to this class. Passwords and tokens are never logged.
 */
@Slf4j
@Component
class FirebaseRestAuthClient {

    private final FirebaseAuthApiConfig config;
    private final FirebaseAuthErrorTranslator errorTranslator;
    private final RestClient restClient = RestClient.builder().build();

    FirebaseRestAuthClient(FirebaseAuthApiConfig config, FirebaseAuthErrorTranslator errorTranslator) {
        this.config = config;
        this.errorTranslator = errorTranslator;
    }

    FirebaseSession signInWithPassword(String email, String password) {
        SignInResponse response = postJson("/accounts:signInWithPassword",
                new PasswordSignInRequest(email, password, true));
        log.debug("Firebase password sign-in succeeded for uid {}", response.localId());
        return response.toSession();
    }

    FirebaseSession signInWithCustomToken(String customToken) {
        SignInResponse response = postJson("/accounts:signInWithCustomToken",
                new CustomTokenSignInRequest(customToken, true));
        log.debug("Firebase custom-token sign-in succeeded for uid {}", response.localId());
        return response.toSession();
    }

    FirebaseSession refreshIdToken(String refreshToken) {
        String apiKey = config.requireWebApiKey();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        try {
            RefreshResponse response = restClient.post()
                    .uri(config.secureTokenUrl() + "/token?key={key}", apiKey)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(RefreshResponse.class);
            if (response == null) {
                throw new IllegalStateException("Firebase token refresh returned an empty response");
            }
            log.debug("Firebase token refresh succeeded for uid {}", response.userId());
            return response.toSession();
        } catch (RestClientResponseException e) {
            throw errorTranslator.fromRestError(e);
        }
    }

    private SignInResponse postJson(String path, Object body) {
        String apiKey = config.requireWebApiKey();
        try {
            SignInResponse response = restClient.post()
                    .uri(config.identityToolkitUrl() + path + "?key={key}", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(SignInResponse.class);
            if (response == null) {
                throw new IllegalStateException("Firebase sign-in returned an empty response");
            }
            return response;
        } catch (RestClientResponseException e) {
            throw errorTranslator.fromRestError(e);
        }
    }

    private static long parseSeconds(String value) {
        try {
            return value != null ? Long.parseLong(value) : 0L;
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    // ---- REST payloads (private to this client) -------------------------------------------------

    private record PasswordSignInRequest(String email, String password, boolean returnSecureToken) {
    }

    private record CustomTokenSignInRequest(String token, boolean returnSecureToken) {
    }

    /** accounts:signInWithPassword and accounts:signInWithCustomToken response (camelCase). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record SignInResponse(String localId, String email, String idToken, String refreshToken,
                                  String expiresIn) {
        FirebaseSession toSession() {
            return new FirebaseSession(localId, email, idToken, refreshToken, parseSeconds(expiresIn));
        }
    }

    /** securetoken /token response (snake_case). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RefreshResponse(@JsonProperty("user_id") String userId,
                                   @JsonProperty("id_token") String idToken,
                                   @JsonProperty("refresh_token") String refreshToken,
                                   @JsonProperty("expires_in") String expiresIn) {
        FirebaseSession toSession() {
            return new FirebaseSession(userId, null, idToken, refreshToken, parseSeconds(expiresIn));
        }
    }
}
