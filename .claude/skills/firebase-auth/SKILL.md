---
name: firebase-auth
description: Firebase Authentication for every platform, from client sign-in to server-side token verification. Covers the Admin SDK (Java/Spring Boot, Node.js, Python), Web JS SDK, Android (Kotlin), Apple platforms (Swift), Flutter, Unity and C++. Topics include ID tokens, custom claims and roles, revocation, session cookies, custom tokens, user management, email/password, email link, phone/SMS, Google, Apple, other social/OIDC/SAML providers, anonymous auth, account linking, MFA (SMS/TOTP), blocking functions, the Auth emulator, the REST API, quotas and Identity Platform. Use this skill whenever the user is working with Firebase Auth or Google Identity Platform in any way, even without saying "Firebase Auth". Examples: verifying a Bearer token in a backend, a FirebaseAuthFilter or SecurityConfig, firebase-admin, adding admin roles, "auth/..." error codes, sign-in screens, onAuthStateChanged, getIdToken, signInWithPopup or redirect problems, Sign in with Apple, phone OTP, debugging "token expired" or "invalid credential", or testing auth with the emulator.
---

# Firebase Authentication

Firebase Auth has two halves that must agree:

1. **Client SDKs** (web, Android, Apple, Flutter, Unity, C++). They sign the user in with a provider and hold a session: a long-lived refresh token plus a 1-hour **ID token** (a JWT) that refreshes automatically.
2. **The backend**, usually through the **Admin SDK**. It receives the ID token (typically `Authorization: Bearer <idToken>`), verifies it, and trusts only the claims in the verified token.

Most bugs and security holes come from mixing these two up: trusting client-side values, verifying the wrong kind of token, or expecting server-side changes to appear instantly on the client.

## Step 1: work out where the work happens, then load the matching reference

Read only the reference files the task needs. They are long and dense on purpose.

| Task involves | Read |
|---|---|
| Backend verification, Spring Security filter, custom claims/roles, revocation, session cookies, custom tokens, user CRUD, import, email-action links (Java, Node, Python) | `references/admin-sdk.md` |
| Browser / JS / React / Angular / Next.js client | `references/web.md` |
| Android (Kotlin/Java) client | `references/android.md` |
| iOS / macOS (Swift) client, including Sign in with Apple | `references/apple.md` |
| Flutter (Dart) client | `references/flutter.md` |
| Unity (C#) or C++ client | `references/unity-cpp.md` |
| Social providers (Google, Apple, Microsoft, GitHub, Facebook, X), generic OIDC/SAML, account linking, MFA (SMS/TOTP) | `references/providers-and-mfa.md` |
| Quotas, Identity Platform upgrade and pricing, blocking functions, Auth emulator, REST API, email action handlers, authorized domains, API keys, email-enumeration protection, password policy, SMS region policy | `references/project-config.md` |

An end-to-end feature, such as "add Google sign-in to the web app and protect the API", usually needs the client reference, `providers-and-mfa.md`, and `admin-sdk.md`.

## Step 2: apply the rules that hold on every platform

These matter more than any single API call. Each comes with the reason it exists, so you can judge edge cases.

**Identity and trust**
- **Never use the client's `uid` (or email) as proof of identity on a backend.** Each SDK's docs say this explicitly. Send the ID token and have the server verify it. A uid in a request body or header can be forged; a signed JWT cannot.
- **Client-side claims are display-only.** `getIdTokenResult().claims` is decoded on the device and can be tampered with. Every authorization decision belongs on the server, after verification.
- **Verify ID tokens with `verifyIdToken`. Don't hand-roll JWT checks unless no Admin SDK exists for the language.** The SDK checks the signature, expiry, `aud` (= project ID) and `iss` (= `https://securetoken.google.com/<projectId>`). For languages without an SDK, the manual rules are in `admin-sdk.md`.
- **The verify methods do not accept custom tokens.** A custom token from `createCustomToken` is only for the client to exchange through `signInWithCustomToken`. The client then sends the resulting ID token.
- **`verifyIdToken` does not check revocation unless you ask.** Revocation checking (`checkRevoked = true`) costs an extra network round trip per call, so use it on sensitive endpoints or session-cookie flows, not blindly everywhere. A revoked or disabled user's existing ID token stays cryptographically valid for up to an hour otherwise.

**Roles and custom claims**
- Set roles with `setCustomUserClaims` **from a privileged server only**. The call **replaces** all of the user's claims, so read, merge and write if you're adding one. The limit is 1000 bytes; reserved names (`sub`, `iss`, `aud`, `exp`, `iat`, `auth_time`, `firebase`, `user_id`, ...) are rejected.
- Claims reach the client only when a **new ID token** is issued: next sign-in, the hourly refresh, or a forced `getIdToken(true)`. After changing a role, tell the client to force-refresh, or the user will see "permission denied" for up to an hour.
- Claims are for access control, not profile data. They ride along on every request.
- Prefer a claim such as `admin: true` over hard-coded admin UID lists in config. Claims can be changed without a redeploy, and they work across services.

**Sessions**
- ID tokens last 1 hour. Refresh tokens last until the user is deleted or disabled, changes password or email, or you call `revokeRefreshTokens`.
- Client `signOut()` clears local state only. It **does not revoke tokens server-side**. For "log out everywhere", call `revokeRefreshTokens(uid)` on the server and verify with `checkRevoked`.
- Session cookies (server-rendered apps) last from 5 minutes to 2 weeks. Set them `httpOnly` and `secure`, protect against CSRF, and remember that clearing the cookie doesn't revoke it.

**Security hygiene**
- **Never commit service-account JSON.** Prefer Application Default Credentials on Google infrastructure, and `GOOGLE_APPLICATION_CREDENTIALS` elsewhere.
- The Firebase **web API key is not a secret.** It identifies the project. Access control comes from token verification, Security Rules, App Check and IAM. Restrict the key to Firebase APIs, but don't treat it like a password.
- **Never log ID tokens, refresh tokens, session cookies or prefixes of them.** Log the uid at most. A token prefix plus timing data helps attackers, and email addresses in logs are personal data.
- `displayName` and `photoURL` are not sanitized by Firebase. Escape them before rendering, because they are user-controlled strings.
- Email/password accounts are unverified until the user clicks the verification link. Check `email_verified` before trusting an email for anything that matters.
- With **email-enumeration protection** (on by default for projects created on or after 15 Sept 2023), sign-in and reset errors are deliberately vague and `fetchSignInMethodsForEmail` returns an empty list. Don't build UX that depends on "user-not-found" versus "wrong-password".

**Date-sensitive facts (as of the docs read in Dec 2026)**
- **Firebase Dynamic Links shut down on 25 Aug 2025.** Email-link sign-in on mobile now uses Firebase Hosting domains (`linkDomain` in `ActionCodeSettings`). It needs Android Auth SDK 23.2.0+ (BoM 33.9.0+) or iOS SDK 11.8.0+. Never set `dynamicLinkDomain`; it is deprecated.
- Projects created after 28 Apr 2025 do **not** include `localhost` as an authorized domain by default. Add it for local development.
- Chrome 115+, Firefox 109+ and Safari 16.1+ block the third-party storage that `signInWithRedirect` relied on. If the app isn't served from `<project>.firebaseapp.com`, follow one of the redirect best-practice options in `web.md`.
- MFA, blocking functions, SAML/OIDC, multi-tenancy and audit logs need the **Identity Platform upgrade** (a free toggle in the console, with pricing changes). See `project-config.md`.

## Step 3: when debugging, map the symptom to the cause

| Symptom | Usual cause |
|---|---|
| Backend: "Firebase ID token has expired" | The client cached a token for more than 1h. Call `getIdToken()` before every request rather than storing the token, since the SDK refreshes it automatically. |
| Backend: "incorrect aud / iss" | The token came from a different Firebase project than the Admin SDK's project ID, or a custom token or Google OAuth token was sent instead of a Firebase ID token. |
| Backend: "Failed to determine project ID" | ADC without a project. Set `projectId` in options or `GOOGLE_CLOUD_PROJECT`, or use a service-account credential. |
| New role/claim "doesn't work" | The client is still holding the old ID token. Force-refresh with `getIdToken(true)`. |
| `auth/requires-recent-login` | Delete, email change and password change need a fresh sign-in. Reauthenticate, then retry. |
| `auth/account-exists-with-different-credential` | "One account per email" is on. Sign in with the existing provider, then `linkWithCredential(pendingCred)`. |
| `auth/unauthorized-domain` / redirect loops | Add the domain under Authentication → Settings → Authorized domains, and check the redirect best-practice options. |
| `auth/operation-not-allowed` | The provider isn't enabled under Sign-in method. |
| Phone auth fails on a new project | The SMS region policy allows no regions by default, or `localhost` is being used (not allowed for phone auth). Android: SHA-1 and SHA-256 fingerprints missing. iOS: APNs key missing. |
| Emulator tokens rejected by the backend | Set `FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099` (no `http://`) in the backend's environment. Never set it in production. |

## Working style

- Before writing code, check the versions in the project (`pom.xml`/`build.gradle`, `package.json`, `pubspec.yaml`, Podfile/SPM) and match the API surface. For example, the web modular API (`import { getAuth } from "firebase/auth"`) and the namespaced v8 API (`firebase.auth()`) are not interchangeable.
- When an exact signature, enum value or limit isn't in the reference files, say so and point to the official reference (`https://firebase.google.com/docs/reference/...`) instead of guessing. Firebase APIs change between major versions.
- For backend work, suggest tests that mock `FirebaseAuth` (unit) and, where feasible, run against the Auth emulator (integration). Mocks never exercise real verification.
