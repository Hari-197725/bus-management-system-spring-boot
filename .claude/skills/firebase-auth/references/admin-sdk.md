# Firebase Admin SDK: server-side Auth

Java is the primary language here, with Node.js and Python equivalents given where useful. The current Java artifact in the docs is `com.google.firebase:firebase-admin:9.12.0` (Java 8+). Node needs Node 22+, and Python needs 3.10+ (3.11+ recommended).

## Contents
1. Initialization and credentials
2. Verifying ID tokens (+ manual JWT rules)
3. Spring Boot / Spring Security integration
4. Revocation
5. Custom claims (roles)
6. Session cookies
7. Custom tokens
8. User management (get/create/update/delete/list/bulk)
9. Email action links
10. Importing users
11. MFA user management (Node only)
12. Errors
13. Gotchas and doc inconsistencies

---

## 1. Initialization and credentials

Credential options, from most to least preferred:
- **ADC on Google infrastructure** (Cloud Run, App Engine, Cloud Functions, GKE, App Hosting). The docs "strongly recommend" this. Call `FirebaseApp.initializeApp()` with no args.
- **`GOOGLE_APPLICATION_CREDENTIALS=/path/key.json`** pointing at a service-account key, then plain ADC init. The docs prefer this over loading the path in code.
- Loading a key file in code (common in tutorials). It works, but the file must never be committed.

```java
// ADC (+ explicit project ID; needed when ADC can't infer it)
FirebaseOptions options = FirebaseOptions.builder()
    .setCredentials(GoogleCredentials.getApplicationDefault())
    .setProjectId("my-project-id")
    .build();
FirebaseApp app = FirebaseApp.initializeApp(options);
FirebaseAuth auth = FirebaseAuth.getInstance(app);

// Key file (outside Google infra). Load from a configurable path, not a hard-coded classpath name.
try (InputStream in = new FileInputStream(System.getenv("FIREBASE_CREDENTIALS"))) {
  FirebaseOptions opts = FirebaseOptions.builder()
      .setCredentials(GoogleCredentials.fromStream(in))
      .build();
  FirebaseApp.initializeApp(opts);
}
```
```js
// Node
import { initializeApp, applicationDefault } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
initializeApp({ credential: applicationDefault(), projectId: 'my-project-id' });
```
```python
import firebase_admin
from firebase_admin import auth
firebase_admin.initialize_app(options={'projectId': 'my-project-id'})
```

Notes:
- **A project ID is required for verification.** It is taken from the explicit `projectId`, then the service account's `project_id`, then the `GOOGLE_CLOUD_PROJECT` env var. The session-cookie page also mentions `GCLOUD_PROJECT`.
- **Multiple apps:** `FirebaseApp.initializeApp(opts, "other")`, then `FirebaseAuth.getInstance(otherApp)`.
- **Spring:** guard against double init with `if (FirebaseApp.getApps().isEmpty())`. Devtools restarts and tests can re-run configuration.
- **`FIREBASE_CONFIG`** env var is optional JSON, or a path to it. It is set automatically on App Hosting and Cloud Functions.
- **`gcloud auth application-default login` user credentials are rejected by Firebase Auth** unless you pass `--client-id-file` with your own Desktop OAuth client. You also must supply the project ID.
- **Compute Engine VM scopes:** `userinfo.email` plus `cloud-platform` (or `firebase.database`).
- **Custom HTTP transport:** some environments hit GZIP or proxy issues with the default transport. `FirebaseOptions.builder().setHttpTransport(new ApacheHttpTransport())` from `google-http-client-apache-v2` is a known workaround. Keep its version aligned with the `google-http-client` that firebase-admin pulls in, or you'll get linkage errors.

## 2. Verifying ID tokens

```java
try {
  FirebaseToken t = FirebaseAuth.getInstance().verifyIdToken(idToken);          // signature/exp/aud/iss
  // FirebaseToken t = FirebaseAuth.getInstance().verifyIdToken(idToken, true);  // + revocation & disabled check (network call)
  String uid = t.getUid();
  String email = t.getEmail();
  boolean verified = t.isEmailVerified();
  Map<String, Object> claims = t.getClaims();   // all claims incl. custom ones
  boolean isAdmin = Boolean.TRUE.equals(claims.get("admin"));
} catch (FirebaseAuthException e) {
  AuthErrorCode code = e.getAuthErrorCode();   // e.g. EXPIRED_ID_TOKEN, REVOKED_ID_TOKEN, INVALID_ID_TOKEN, USER_DISABLED
}
```
Node: `await getAuth().verifyIdToken(idToken, /*checkRevoked*/ true)`. Error codes include `auth/id-token-expired`, `auth/id-token-revoked`, `auth/argument-error` and `auth/user-disabled`.
Python: `auth.verify_id_token(token, check_revoked=True)`, catching `auth.ExpiredIdTokenError`, `auth.RevokedIdTokenError`, `auth.UserDisabledError` and `auth.InvalidIdTokenError`.

Useful ID-token claims: `sub`/`uid`, `email`, `email_verified`, `name`, `picture`, `auth_time` (seconds), `iat`, `exp`, `firebase.sign_in_provider` (e.g. `password`, `google.com`, `phone`, `anonymous`, `custom`), `firebase.identities`, `firebase.tenant` (multi-tenancy) and `firebase.sign_in_second_factor` (MFA). Custom claims appear at the top level.

The SDK caches Google's public signing keys, so non-revocation verification is local and cheap after the first fetch.

**Manual verification (no Admin SDK for the language)**
- Header: `alg == "RS256"`, and `kid` must be one of the keys at `https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com`. Cache the keys per the response's `Cache-Control: max-age`.
- Payload: `exp` in the future, `iat` in the past, `auth_time` in the past, `aud == <projectId>`, `iss == https://securetoken.google.com/<projectId>`, `sub` non-empty (it is the uid).
- Verify the signature with the matching public key.

## 3. Spring Boot / Spring Security integration

**Option A: a custom `OncePerRequestFilter` (common pattern)**
```java
@Component @RequiredArgsConstructor
public class FirebaseAuthFilter extends OncePerRequestFilter {
  private final FirebaseAuth firebaseAuth;

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    String header = req.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null && header.startsWith("Bearer ")) {
      String token = header.substring(7).trim();
      try {
        FirebaseToken t = firebaseAuth.verifyIdToken(token /*, checkRevoked for sensitive APIs */);
        List<GrantedAuthority> roles = new ArrayList<>(List.of(new SimpleGrantedAuthority("ROLE_USER")));
        if (Boolean.TRUE.equals(t.getClaims().get("admin"))) roles.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
        var authn = new UsernamePasswordAuthenticationToken(t.getUid(), null, roles);
        authn.setDetails(new WebAuthenticationDetailsSource().buildDetails(req));
        SecurityContextHolder.getContext().setAuthentication(authn);
      } catch (FirebaseAuthException e) {
        log.debug("Firebase token rejected: {}", e.getAuthErrorCode());   // never log the token
        SecurityContextHolder.clearContext();
        req.setAttribute("firebaseAuthError", e.getAuthErrorCode().name());
      }
    }
    chain.doFilter(req, res);
  }
}
```
Wiring tips:
- Add the filter with `.addFilterBefore(firebaseAuthFilter, UsernamePasswordAuthenticationFilter.class)`. Use `SessionCreationPolicy.STATELESS`. CSRF can be disabled for a pure Bearer-token API, but not for cookie-session flows.
- A `@Component` filter is **also auto-registered by Spring Boot as a servlet filter**. Disable that with a `FilterRegistrationBean` with `setEnabled(false)`, or don't make it a bean, so the filter runs once.
- Return 401 through an `AuthenticationEntryPoint` and 403 through an `AccessDeniedHandler`. Put a stable error code in the body, not the exception message.
- Catch `FirebaseAuthException` specifically. Catching `Exception` hides programming errors, such as a missing project ID, as "invalid token".
- **Logging:** never log the token or a prefix of it. Log invalid tokens at DEBUG/WARN without a stack trace, since expired tokens are normal traffic.
- **Roles:** prefer custom claims (`admin: true`, `role: "operator"`) set through an admin endpoint or script over a hard-coded UID list in `application.properties`.
- Clear any `ThreadLocal` user context in a `finally` block.

**Option B: Spring's OAuth2 Resource Server (no Admin SDK needed for verification)**
Firebase ID tokens are standard OIDC JWTs, so Spring can verify them itself:
```properties
spring.security.oauth2.resourceserver.jwt.issuer-uri=https://securetoken.google.com/<projectId>
spring.security.oauth2.resourceserver.jwt.audiences=<projectId>
```
```java
http.oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(firebaseClaimsToAuthorities())));
```
This verifies the signature, `iss`, `exp` and (with `audiences`) `aud`. It does **not** check revocation. You still need the Admin SDK for claims management, user management and revocation checks.

**Testing**
- Unit tests: mock `FirebaseAuth` (`when(firebaseAuth.verifyIdToken("good")).thenReturn(token)`), and build `FirebaseToken` through a mock. Test the missing, malformed, expired (throw `FirebaseAuthException`) and admin-claim paths.
- Integration tests: start the Auth emulator, export `FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099`, create users through emulator REST, and use the returned unsigned ID tokens. See `project-config.md`.

## 4. Revocation

```java
FirebaseAuth.getInstance().revokeRefreshTokens(uid);   // signs out all sessions for this user
UserRecord u = FirebaseAuth.getInstance().getUser(uid);
long revokedAtSec = u.getTokensValidAfterTimestamp() / 1000;   // ms → s (auth_time is in seconds)
```
- After revocation, existing ID tokens fail **only** when verified with `checkRevoked = true` (`REVOKED_ID_TOKEN` / `auth/id-token-revoked`). Without it they remain valid until they expire (up to 1h).
- Password resets and email changes revoke tokens automatically.
- `checkRevoked` is "an expensive operation, requiring an extra network round trip." Use it for sensitive operations, or cache the user's revocation time briefly.
- To revoke everyone, iterate `listUsers` and call `revokeRefreshTokens` for each user.
- Doc pattern: verify with `checkRevoked`, compare the request IP to known IPs, and revoke on mismatch.
- `checkRevoked = true` also detects **disabled** users (`USER_DISABLED`).

## 5. Custom claims (roles)

```java
Map<String, Object> claims = new HashMap<>(Optional.ofNullable(
    FirebaseAuth.getInstance().getUser(uid).getCustomClaims()).orElse(Map.of()));
claims.put("admin", true);                         // merge, because set REPLACES all claims
FirebaseAuth.getInstance().setCustomUserClaims(uid, claims);
FirebaseAuth.getInstance().setCustomUserClaims(uid, null);   // remove all
```
Node: `getAuth().setCustomUserClaims(uid, { admin: true })`. Python: `auth.set_custom_user_claims(uid, {'admin': True})`.

Rules:
- At most **1000 bytes** of JSON (`auth/claims-too-large`). Values must be JSON-serializable.
- Reserved names are rejected (`auth/reserved-claims`): `acr, amr, at_hash, aud, auth_time, azp, cnf, c_hash, exp, iat, iss, jti, nbf, nonce, sub, firebase, user_id`.
- Claims "should only be set from a privileged server environment". Use them only for access control; storing profile data in them is "strongly discouraged".
- **Propagation:** claims appear in the *next* ID token issued, through re-sign-in, the hourly refresh, or `getIdToken(true)`. A common pattern is to write a "claims updated" flag to Firestore or RTDB, which the client listens for before forcing a refresh.
- If `createCustomToken` additional claims use the same keys, the custom-token values win for that session.
- Bootstrap the first admin with a one-off script or CLI run using the service account, not an unauthenticated endpoint.

## 6. Session cookies (server-rendered web apps)

Flow: the client signs in (web: `setPersistence(auth, inMemoryPersistence)`), POSTs the ID token plus a CSRF token to `/sessionLogin`, and the server mints a cookie.
```java
// Optional: require recent sign-in before minting
FirebaseToken t = FirebaseAuth.getInstance().verifyIdToken(idToken);
long authTimeMs = TimeUnit.SECONDS.toMillis((long) t.getClaims().get("auth_time"));
if (System.currentTimeMillis() - authTimeMs > TimeUnit.MINUTES.toMillis(5)) { /* 401 recent sign-in required */ }

SessionCookieOptions opts = SessionCookieOptions.builder().setExpiresIn(TimeUnit.DAYS.toMillis(5)).build();
String cookie = FirebaseAuth.getInstance().createSessionCookie(idToken, opts);   // also verifies the ID token
// Set-Cookie: session=<cookie>; HttpOnly; Secure; SameSite=Lax; Max-Age=432000

FirebaseToken decoded = FirebaseAuth.getInstance().verifySessionCookie(cookie, true /* checkRevoked */);
```
- Duration must be **5 minutes to 2 weeks** (`auth/invalid-session-cookie-duration`).
- Checking revocation adds a network call per verification. Without it, verification is cheap because the certificates are cached.
- **Logout:** clearing the cookie isn't enough ("it remains active until its natural expiration"). Call `revokeRefreshTokens(decoded.getUid())` as well.
- Session cookies can't be used with other Firebase services. You must enforce CSRF protection and your own permission checks.
- Manual verification: keys are at `https://www.googleapis.com/identitytoolkit/v3/relyingparty/publicKeys`, and **`iss = https://session.firebase.google.com/<projectId>`**, which differs from ID tokens.
- Error codes: `auth/session-cookie-expired`, `auth/session-cookie-revoked`.

## 7. Custom tokens (bring-your-own auth)

```java
String token = FirebaseAuth.getInstance().createCustomToken(uid);
String token2 = FirebaseAuth.getInstance().createCustomToken(uid, Map.of("premiumAccount", true));
```
- The client calls `signInWithCustomToken(token)` and then sends **ID tokens** to the backend. The custom token is valid for 1 hour, but the resulting session persists.
- The uid can be 1–128 chars, and must be unique and stable per user.
- Signing modes:
  1. A service-account key gives local signing.
  2. ADC on GCP auto-discovers the service account and signs through IAM `signBlob`.
  3. `setServiceAccountId("sa@proj.iam.gserviceaccount.com")` signs remotely through IAM.

  Modes 2 and 3 need the **Service Account Token Creator** role (`iam.serviceAccounts.signBlob`) and the IAM Credentials API enabled.
- Error texts: "Failed to determine service account ID…" means you should use a key file or set the service account ID. "Permission iam.serviceAccounts.signBlob is required…" means you must grant Token Creator.
- Reserved claim names are the same as for custom claims.
- Manual JWT: RS256; `iss` and `sub` = SA email; `aud = https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit`; `exp ≤ iat + 3600`; `uid`; optional `claims`.

## 8. User management

```java
UserRecord u  = auth.getUser(uid);            // also getUserByEmail, getUserByPhoneNumber
UserRecord c  = auth.createUser(new UserRecord.CreateRequest()
    .setEmail("a@b.com").setEmailVerified(false).setPassword("secret12")
    .setDisplayName("Ann").setDisabled(false));          // .setUid(...) optional; phone in E.164
UserRecord up = auth.updateUser(new UserRecord.UpdateRequest(uid)
    .setDisabled(true).setEmailVerified(true));          // unspecified fields unchanged
auth.deleteUser(uid);

GetUsersResult r = auth.getUsersAsync(List.of(new UidIdentifier("u1"), new EmailIdentifier("x@y.com"))).get(); // ≤100
DeleteUsersResult d = auth.deleteUsersAsync(List.of("u1","u2")).get();   // ≤1000, does NOT fire onDelete triggers

ListUsersPage page = auth.listUsers(null);                // ≤1000 per page, ordered by uid
for (ExportedUserRecord user : page.iterateAll()) { ... }
```
- Lookup by email matches only the **top-level** email, not provider-specific emails.
- Create and update fail on a duplicate uid, email or phone (`auth/uid-already-exists`, `auth/email-already-exists`, `auth/phone-number-already-exists`). The password must be at least 6 chars, and the console password policy can be stricter.
- Only set `emailVerified = true` when you actually know the user owns the address.
- Disabling a user blocks new sign-ins and token refreshes. Existing ID tokens still verify until they expire, unless you use `checkRevoked`.
- Password hashes appear in `listUsers` only with `firebaseauth.configs.getHashConfig`. Grant that through a custom role, never Editor. Hashes are base64url; the CLI export uses standard base64.
- `UserRecord` fields: uid, email, emailVerified, phoneNumber, displayName, photoUrl, disabled, customClaims, providerData, userMetadata (creation and last sign-in), tokensValidAfterTimestamp, multiFactor, tenantId.

## 9. Email action links (send through your own mailer)

```java
ActionCodeSettings acs = ActionCodeSettings.builder()
    .setUrl("https://app.example.com/finishSignUp?cartId=1234")   // domain must be authorized
    .setHandleCodeInApp(true)            // required for email-link sign-in
    .setIosBundleId("com.example.ios")
    .setAndroidPackageName("com.example.android").setAndroidInstallApp(true).setAndroidMinimumVersion("12")
    // .setLinkDomain("links.example.com")  // custom Hosting domain for mobile; do NOT set dynamicLinkDomain (deprecated)
    .build();
String reset  = auth.generatePasswordResetLink(email, acs);
String verify = auth.generateEmailVerificationLink(email, acs);
String signin = auth.generateSignInWithEmailLink(email, acs);   // user need not exist
```
Errors: `auth/unauthorized-continue-uri`, `auth/invalid-continue-uri`, `auth/missing-continue-uri`, `auth/missing-ios-bundle-id`, `auth/missing-android-pkg-name`. Daily generation quotas are in `project-config.md`.

## 10. Importing users

`auth.importUsers(List<ImportUserRecord>, UserImportOptions.withHash(...))` imports at most **1000 per call**.
- It **does not de-duplicate**: "Importing a user that collides with an existing uid will replace the existing user." Duplicate emails create extra users.
- Partial failures are reported per index in `UserImportResult`.
- Supported hashes: SCRYPT (Firebase-modified; params from Console → Users → Password hash parameters), STANDARD_SCRYPT, HMAC_MD5/SHA1/SHA256/SHA512 (key), MD5/SHA1/SHA256/SHA512/PBKDF_SHA1/PBKDF2_SHA256 (rounds), BCRYPT, and ARGON2 (Java only).
- Passwords are re-hashed with Firebase's algorithm on first successful sign-in.
- CLI alternative: `firebase auth:import users.json --hash-algo=scrypt --rounds=8 --mem-cost=14`.

## 11. MFA user management (Node Admin SDK only)

`userRecord.multiFactor.enrolledFactors` lists the factors, each with uid, phoneNumber, displayName, enrollmentTime and factorId `'phone'`. `createUser` and `updateUser` accept `multiFactor: { enrolledFactors: [...] }`. The list **replaces** all existing factors; pass `null` or `[]` to remove them all. Users with second factors need a verified email. A user can have at most 5 factors. The docs say "Other Admin SDK languages are not currently supported".

## 12. Errors

Java uses `FirebaseAuthException#getAuthErrorCode()` (enum `AuthErrorCode`). Common values: `EXPIRED_ID_TOKEN`, `INVALID_ID_TOKEN`, `REVOKED_ID_TOKEN`, `USER_DISABLED`, `USER_NOT_FOUND`, `EMAIL_ALREADY_EXISTS`, `UID_ALREADY_EXISTS`, `PHONE_NUMBER_ALREADY_EXISTS`, `EXPIRED_SESSION_COOKIE`, `INVALID_SESSION_COOKIE`, `REVOKED_SESSION_COOKIE`, `CERTIFICATE_FETCH_FAILED`, `UNAUTHORIZED_CONTINUE_URL`, `TENANT_NOT_FOUND`, `TENANT_ID_MISMATCH`. Check the Javadoc for your exact version. `getErrorCode()` gives the platform-level `ErrorCode`.

Node string codes: `auth/claims-too-large`, `auth/email-already-exists`, `auth/id-token-expired`, `auth/id-token-revoked`, `auth/insufficient-permission`, `auth/internal-error`, `auth/invalid-argument`, `auth/invalid-claims`, `auth/invalid-continue-uri`, `auth/invalid-credential`, `auth/invalid-email`, `auth/invalid-id-token`, `auth/invalid-page-token`, `auth/invalid-password`, `auth/invalid-phone-number`, `auth/invalid-session-cookie-duration`, `auth/invalid-uid`, `auth/maximum-user-count-exceeded`, `auth/missing-uid`, `auth/operation-not-allowed`, `auth/phone-number-already-exists`, `auth/project-not-found`, `auth/reserved-claims`, `auth/session-cookie-expired`, `auth/session-cookie-revoked`, `auth/too-many-requests`, `auth/uid-already-exists`, `auth/unauthorized-continue-uri`, `auth/user-disabled`, `auth/user-not-found`, plus the `auth/invalid-hash-*` import errors.

Map these to HTTP responses as follows: expired, invalid or revoked token → 401. A valid token with an insufficient role → 403. `CERTIFICATE_FETCH_FAILED` or internal errors → 503/500, and log server-side. Don't blame the client for those.

## 13. Gotchas and doc inconsistencies

- The errors page says `verifyIdToken`/`createCustomToken` "require … a certificate credential". That's outdated wording. ADC works for verification, and for minting on GCP with Token Creator.
- In the docs' Java and Python `ActionCodeSettings` snippets, `dynamicLinkDomain` is still set even though it is deprecated. Use `linkDomain`.
- `deleteUsers` (bulk) skips Cloud Functions `onDelete` triggers. Delete one at a time if you rely on them.
- Custom tokens aren't ID tokens. Sending one to `verifyIdToken` fails with an `aud` or `iss` mismatch.
- Admin API user creation is not rate-limited the way client sign-ups are, so protect any admin endpoint that creates users.
- Pin firebase-admin and the google-cloud libraries through a BOM where possible. Hand-pinning Firestore, gRPC or http-client versions next to firebase-admin can cause runtime `NoSuchMethodError`.
