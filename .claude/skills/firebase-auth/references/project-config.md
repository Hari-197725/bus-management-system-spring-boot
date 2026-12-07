# Project-level configuration, limits and tooling

## Contents
1. Quotas and rate limits
2. Identity Platform upgrade (features and pricing)
3. Blocking functions
4. Auth Emulator
5. REST API
6. Email actions, continue URLs, custom handler
7. Authorized domains
8. API keys
9. Email-enumeration protection, password policy, SMS region policy

---

## 1. Quotas and rate limits
"Limitations apply per customer and can change without notice." To raise a quota, contact support at least 2 weeks ahead. Account-creation limits can be raised temporarily in the console.

| Limit | Value |
|---|---|
| New accounts per IP | 100 / hour (email/password and anonymous sign-ups) |
| Account deletion | 10 / s. Batch delete: 1 request / s |
| Account config updates | 10 / s |
| Anonymous accounts | 100 million (registered accounts: unlimited) |
| Custom claims payload | 1000 bytes |
| `getUsers` / `deleteUsers` / `importUsers` / `listUsers` page | 100 / 1000 / 1000 / 1000 per call |

**Email sending, per day (Spark / Blaze)**

| Email type | Spark | Blaze |
|---|---|---|
| Verification | 1,000 | 100,000 |
| Address change | 1,000 | 10,000 |
| Password reset | 150 | 10,000 |
| **Email-link sign-in** | **5** | 25,000 |

**Admin link generation, per day (Spark / Blaze)**

| Link type | Spark | Blaze |
|---|---|---|
| Verification | 10,000 | 1,000,000 |
| Reset | 1,500 | 100,000 |
| Sign-in | 20,000 | 250,000 |

**Phone/SMS**
- SMS requires **Blaze**. Without Identity Platform there's a cap of 3,000 SMS per day; with it, no cap.
- Per project: 1,600 sign-ins per minute, 900 SMS per minute, 3,000 per day.
- Per IP: 150 verification requests per hour; 50 SMS per minute and 500 per hour.
- There is also a per-number limit.

**Identity Toolkit API**
- Per user: 30k / min. Per project: 180k / min.
- Admin-only: account uploads 3,600 / min, downloads 21k / min, UserInfo 900 / min, config updates 300 / min, bulk delete 60 / min, GetAccountInfo 500k / min.
- Custom-token sign-ins: 45k / min.
- `createAuthUri` (used by `fetchSignInMethodsForEmail`): 120 / hour per IP.
- Blocking-function invocations: 4,000 / min.
- Token exchange: 18k / min per project.

## 2. Identity Platform upgrade
This is a toggle in Authentication → Settings. It "does not require any migration", and existing code keeps working.

**Unlocks:**
- SMS and TOTP MFA
- Blocking functions
- SAML (web) and generic OIDC
- Multi-tenancy
- Audit logging (admin logs automatic; user activity optional)
- SLA and enterprise support
- Automatic clean-up of anonymous users older than 30 days

**Pricing after the upgrade:**
- Spark: **3,000 DAU** cap for email, social, anonymous and custom auth; 2 DAU for SAML/OIDC.
- Blaze: 50k MAU free, then $0.0025–$0.0055 per MAU. SAML/OIDC: 49 MAU free, then $0.015 per MAU.

Check the current pricing page before quoting numbers to a user.

## 3. Blocking functions (Identity Platform)
Cloud Functions that run synchronously during auth and can reject or modify it. The v2 syntax:
```js
import { beforeUserCreated, beforeUserSignedIn, HttpsError } from "firebase-functions/v2/identity";
export const beforecreated = beforeUserCreated((event) => {
  const user = event.data;
  if (!user?.email?.endsWith("@example.com")) throw new HttpsError("invalid-argument", "Unauthorized email");
  return { customClaims: { role: "member" }, displayName: user.displayName ?? "Guest" };
});
export const beforesignedin = beforeUserSignedIn((event) => ({
  sessionClaims: { signInIp: event.ipAddress },            // this token only, not persisted
}));
// Python: @identity_fn.before_user_created() / before_user_signed_in()
```
**Events:**
- `beforeUserCreated`: before the user is saved. It also triggers before-sign-in.
- `beforeUserSignedIn`: after credentials are verified, before the token is issued. With MFA it runs after the second factor. Linking a provider re-triggers it.
- `beforeEmailSent` and `beforeSmsSent`: Node only. `beforeSmsSent` can return `recaptchaActionOverride: "ALLOW" | "BLOCK"` based on `event.additionalUserInfo.recaptchaScore`.

**Fields you can return:** `displayName`, `disabled`, `emailVerified`, `photoURL` and `customClaims` (all persisted), plus `sessionClaims` (before-sign-in only). If both functions set the same persisted field, before-sign-in wins.

**Event fields:** `locale`, `ipAddress`, `userAgent`, `eventId`, `eventType`, `authType`, `resource` (contains `/tenants/<id>` for tenant users), `timestamp`, `additionalUserInfo` and `credential`. OAuth tokens are included only if enabled in the Blocking functions settings.

**Rules:**
- **Respond within 7 seconds** or the sign-in fails.
- Anonymous and custom-token sign-ins **don't** trigger blocking functions.
- When you throw, the client sees `auth/internal-error` with a message mentioning the Cloud Function.
- **Unregister the trigger before deleting a function**, or *nobody* can sign in.
- They apply to all tenants.

## 4. Auth Emulator
```bash
firebase emulators:start --only auth          # default port 9099; UI shows users
```

**Client connections:**
- Web: `connectAuthEmulator(auth, "http://127.0.0.1:9099")`
- Android: `useEmulator("10.0.2.2", 9099)`
- iOS: `useEmulator(withHost:"127.0.0.1", port:9099)`
- Flutter: `useAuthEmulator('localhost', 9099)`

**Admin SDK / backend:**
- Set `FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099`, **with no `http://`**.
- The project ID must match the clients'. Set it with the `projectId` option or `GCLOUD_PROJECT`.
- The SDK then accepts the emulator's **unsigned** ID tokens and session cookies. Never set this variable in production.
- Use `demo-*` project IDs for emulator-only work.

**Behavior:**
- No email or SMS is sent. Action links and SMS codes (including MFA) are printed in the terminal.
- reCAPTCHA and APNs are disabled, and there's no rate limiting.
- Custom tokens aren't signature-checked.
- Blocking functions write the user twice, so `getUser()` inside before-sign-in works in the emulator but fails in production.

**REST for tests** (base `http://127.0.0.1:9099/emulator/v1/projects/{projectId}`):
- `DELETE /accounts` clears all users.
- `GET /oobCodes` returns email action codes and links.
- `GET /verificationCodes` returns phone codes.
- `GET` and `PATCH /config` read and update settings such as `signIn.allowDuplicateEmails`.

**Creating a test user and token without a client SDK:**
```bash
curl -s "http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signUp?key=fake-api-key" \
  -H 'Content-Type: application/json' -d '{"email":"t@example.com","password":"secret12","returnSecureToken":true}'
# → idToken usable as "Authorization: Bearer <idToken>" against a backend with FIREBASE_AUTH_EMULATOR_HOST set
```

## 5. REST API
- **Base:** `https://identitytoolkit.googleapis.com/v1/` with `?key=<WEB_API_KEY>`. Errors come back as `{ "error": { "message": "EMAIL_EXISTS" } }`.
- **Sign-up and sign-in:**
  - `accounts:signUp` with `{email, password, returnSecureToken:true}` returns `idToken`, `refreshToken`, `expiresIn` and `localId`. With only `returnSecureToken` it creates an anonymous user. Errors: `EMAIL_EXISTS`, `OPERATION_NOT_ALLOWED`, `TOO_MANY_ATTEMPTS_TRY_LATER`.
  - `accounts:signInWithPassword` errors with `EMAIL_NOT_FOUND`, `INVALID_PASSWORD`, `USER_DISABLED`, or `INVALID_LOGIN_CREDENTIALS` with enumeration protection.
  - `accounts:signInWithIdp` takes `{postBody:"id_token=...&providerId=google.com", requestUri, returnSecureToken, returnIdpCredential}`.
  - `accounts:signInWithCustomToken` takes `{token, returnSecureToken}`. Errors: `INVALID_CUSTOM_TOKEN`, `CREDENTIAL_MISMATCH`.
- **Token refresh:** `POST https://securetoken.googleapis.com/v1/token?key=...` with form body `grant_type=refresh_token&refresh_token=...`. Returns `id_token`, `refresh_token`, `expires_in`, `user_id` and `project_id`. Errors: `TOKEN_EXPIRED`, `USER_DISABLED`, `USER_NOT_FOUND`, `INVALID_REFRESH_TOKEN`.
- **Out-of-band codes:**
  - `accounts:sendOobCode` with `requestType` `PASSWORD_RESET` (email) or `VERIFY_EMAIL` (idToken).
  - `accounts:resetPassword` with `{oobCode[, newPassword]}`.
  - `accounts:update` with `{oobCode}` confirms an email verification.
- **Account operations:**
  - `accounts:update` with idToken and email, password, displayName, photoUrl, `deleteAttribute` or `deleteProvider`.
  - `accounts:lookup` with `{idToken}` returns users[] with `validSince` (tokens issued before it are revoked), `lastLoginAt` and `createdAt`.
  - `accounts:delete` with `{idToken}`.
  - `accounts:createAuthUri`.

## 6. Email actions, continue URLs, custom handler
- `ActionCodeSettings`: `url` (continue URL; the domain must be authorized), `handleCodeInApp` (true opens the app first, and is required for email-link sign-in), `iOS.bundleId`, `android.{packageName, installApp, minimumVersion}`, and `linkDomain` (a custom Hosting domain for mobile). **`dynamicLinkDomain` is deprecated; don't set it.**
- The Dynamic Links shutdown (25 Aug 2025) affected mobile email-link handling, Android OAuth on old SDKs and Cordova OAuth. For mobile links, configure the Android package, SHA-1 and SHA-256 and an intent filter, and the iOS Associated Domains.
- **Custom action handler:** set it under Templates → "customize action URL", which applies to every template. The URL receives `mode`, `oobCode`, `apiKey`, `continueUrl` and `lang`. Use `verifyPasswordResetCode` plus `confirmPasswordReset`, `checkActionCode` plus `applyActionCode`, and for verifyEmail **require a click** before applying, so link scanners don't consume the code.
- A rotated or deleted API key breaks links with `auth/invalid-api-key`. Redeploy Hosting to refresh `init.json`.
- Admin-generated links (`generatePasswordResetLink` and friends) let you send branded emails through your own SMTP service. See `admin-sdk.md` §9.

## 7. Authorized domains
Configure them under Authentication → Settings → Authorized domains. They're needed for OAuth popups and redirects, email continue URLs, MFA and custom `authDomain`s.
- Projects created after **28 Apr 2025** don't include `localhost` by default.
- Phone auth never allows `localhost`.

## 8. API keys
- Firebase API keys **identify** a project; they don't authorize access. The docs say they're "OK to include in code or checked-in config files", and "None of the Firebase-related APIs use an API key as authorization".
- Restrict keys to the Firebase APIs. Auth needs `identitytoolkit.googleapis.com` and `securetoken.googleapis.com`. Removing those causes `API_KEY_SERVICE_BLOCKED` or 403 errors.
- Use separate, restricted keys for non-Firebase APIs, and never allowlist the Gemini API on a public key.
- To slow password brute-forcing, lower the identitytoolkit per-user quota in Cloud Console. That risks errors during sudden growth.
- Real protection comes from token verification, Security Rules, App Check and IAM: "Don't rely only on restricting and/or obscuring your API keys."

## 9. Enumeration protection, password policy, SMS region policy
- **Email-enumeration protection** is on by default for projects created on or after 15 Sep 2023, under Settings → User actions. With it on:
  - sign-in errors are generic (`auth/invalid-credential` / `INVALID_LOGIN_CREDENTIALS`);
  - password reset doesn't reveal whether the account exists;
  - `fetchSignInMethodsForEmail` returns `[]`;
  - email-change errors are vague.

  The docs warn: make sure your app "doesn't rely on the more specific errors."
- **Password policy** is under Settings → Password policy. Requirements: lowercase, uppercase, numeric, and special characters (`^ $ * . [ ] { } ( ) ? " ! @ # % & / \ , > < ' : ; | _ ~`); minimum length 6–30 (default 6); maximum 4096.
  - Require mode always applies to new users. Notify mode lets non-compliant passwords through, and the client checks with `validatePassword`.
  - Don't force-upgrade active users unless you mean to block them.
- **SMS region policy** is under Settings → SMS region policy. "For new projects, the default policy allows no regions." It allowlists or denylists regions to limit SMS toll fraud. MFA uses a fully blocking policy.
- **Test phone numbers:** at most 10, using fictional 555 numbers. Their tokens are real, so store them securely and rotate them.
