package com.project.bus_reservation.auth.firebase;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.function.Function;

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

    /** Creates an email/password account; Firebase also signs the new user in and returns tokens. */
    FirebaseSession signUp(String email, String password, String displayName) {
        SignInResponse response = postJson("/accounts:signUp",
                new SignUpRequest(email, password, displayName, true),
                errorTranslator::fromSignUpError);
        log.debug("Firebase sign-up succeeded for uid {}", response.localId());
        return response.toSession();
    }

    FirebaseSession signInWithPassword(String email, String password) {
        SignInResponse response = postJson("/accounts:signInWithPassword",
                new PasswordSignInRequest(email, password, true),
                errorTranslator::fromRestError);
        log.debug("Firebase password sign-in succeeded for uid {}", response.localId());
        return response.toSession();
    }

    FirebaseSession signInWithCustomToken(String customToken) {
        SignInResponse response = postJson("/accounts:signInWithCustomToken",
                new CustomTokenSignInRequest(customToken, true),
                errorTranslator::fromRestError);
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

    /**
     * Asks Firebase to email the user a verification link, using the project's email template.
     *
     * @param idToken the user's current Firebase ID token
     * @return the address the email was sent to
     */
    String sendEmailVerification(String idToken) {
        OobCodeResponse response = postJson("/accounts:sendOobCode",
                new SendOobCodeRequest("VERIFY_EMAIL", idToken),
                OobCodeResponse.class,
                errorTranslator::fromSendEmailVerificationError);
        log.debug("Firebase verification email requested");
        return response.email();
    }

    /**
     * Asks Firebase to email a password reset link, using the project's email template. The link
     * opens Firebase's hosted page (or the project's custom action URL), where the new password is set.
     */
    void sendPasswordResetEmail(String email) {
        postJson("/accounts:sendOobCode",
                new PasswordResetOobCodeRequest("PASSWORD_RESET", email),
                OobCodeResponse.class,
                errorTranslator::fromSendPasswordResetError);
        log.debug("Firebase password reset email requested");
    }

    private SignInResponse postJson(String path, Object body,
                                    Function<RestClientResponseException, RuntimeException> errorMapper) {
        return postJson(path, body, SignInResponse.class, errorMapper);
    }

    private <T> T postJson(String path, Object body, Class<T> responseType,
                           Function<RestClientResponseException, RuntimeException> errorMapper) {
        String apiKey = config.requireWebApiKey();
        try {
            T response = restClient.post()
                    .uri(config.identityToolkitUrl() + path + "?key={key}", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(responseType);
            if (response == null) {
                throw new IllegalStateException("Firebase auth request returned an empty response");
            }
            return response;
        } catch (RestClientResponseException e) {
            throw errorMapper.apply(e);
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

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record SignUpRequest(String email, String password, String displayName, boolean returnSecureToken) {
    }

    private record PasswordSignInRequest(String email, String password, boolean returnSecureToken) {
    }

    private record CustomTokenSignInRequest(String token, boolean returnSecureToken) {
    }

    private record SendOobCodeRequest(String requestType, String idToken) {
    }

    private record PasswordResetOobCodeRequest(String requestType, String email) {
    }

    /** accounts:sendOobCode response. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record OobCodeResponse(String email) {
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
