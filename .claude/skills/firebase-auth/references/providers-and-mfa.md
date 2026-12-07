# Providers, account linking and MFA (cross-platform)

The client code here is web modular. The same concepts map onto the native SDKs; see each platform file for its syntax.

## Contents
1. Shared provider setup
2. Google, Apple, Microsoft, GitHub, Facebook, X/Twitter
3. Generic OIDC and SAML (Identity Platform)
4. Account linking and "account exists with different credential"
5. Multi-factor auth: SMS
6. Multi-factor auth: TOTP

---

## 1. Shared provider setup
- Enable the provider under Console → Authentication → Sign-in method, and paste in the client ID and secret.
- Register the **OAuth redirect URI `https://<PROJECT_ID>.firebaseapp.com/__/auth/handler`** with the provider. If you use a custom `authDomain`, register `https://<your-domain>/__/auth/handler` and add the domain under Authorized domains.
- `setCustomParameters` ignores the reserved params `client_id`, `response_type`, `redirect_uri`, `state`, `scope` and `response_mode`.
- Provider access tokens (from `XxxAuthProvider.credentialFromResult(result).accessToken`) are for calling **that provider's** APIs. Your backend wants the **Firebase ID token** instead.
- Popup vs redirect, and the browser storage restrictions: see `web.md` §7.

## 2. Social providers

**Google.** Use `new GoogleAuthProvider()`. Add scopes with `addScope(...)` and set `login_hint` through `setCustomParameters`. Native SDKs get a Google ID token first; see each platform file. Gmail addresses count as verified.

**Apple.** Use `new OAuthProvider('apple.com')` with `addScope('email')` and `addScope('name')`.
- Setup: Apple Developer Program, a Services ID with the handler return URL, a private key and Key ID, and the Team ID entered in the console.
- The name arrives **only on the first sign-in**. There's no photo, and emails may be private relay addresses. Register `noreply@<project>.firebaseapp.com` with the relay if Firebase sends emails.
- With "Multiple accounts per email", no scopes are requested unless you add them.
- A custom domain needs `/.well-known/apple-developer-domain-association.txt`.
- **Account deletion:** reauthenticate with Apple, take `OAuthProvider.credentialFromResult(r).accessToken`, call `revokeAccessToken(auth, token)`, then `deleteUser`. Apple requires in-app deletion.
- Manual nonce flow: send the SHA-256 hex of the nonce to Apple and the raw nonce to `provider.credential({ idToken, rawNonce })`. `auth/missing-or-invalid-nonce` means the hash was wrong.

**Microsoft.** Use `new OAuthProvider('microsoft.com')`.
- Register an Azure app on the v2 endpoint. `setCustomParameters({ tenant: '<GUID|domain|common>', prompt: 'consent', login_hint })`, and add Graph scopes such as `mail.read`.
- Firebase **won't accept Microsoft access tokens in `signInWithCredential`**, because the audience can't be verified. Use the popup or redirect flow, or a custom token.
- Microsoft's `sub` does **not** equal the Firebase federated UID; match on `oid` instead. There's no photo, so fetch one from Graph.

**GitHub.** Use `new GithubAuthProvider()` and `addScope('repo')`; `setCustomParameters({ allow_signup: 'false' })` is optional. Set the GitHub OAuth app's callback to the handler URL. Access tokens don't expire unless revoked.

**Facebook.** Use `new FacebookAuthProvider()` and `addScope('user_birthday')`. Enter the App ID and secret, and add the handler URL under Facebook Login → Valid OAuth redirect URIs. Facebook requires HTTPS; on `http://localhost` the app must be in dev mode with test users. Firebase doesn't mark Facebook emails as verified.

**X / Twitter.** Use `new TwitterAuthProvider()` with an API key and secret (OAuth 1.0a) and the callback set to the handler URL. The credential carries `accessToken` plus `secret`.

**Emulator.** OAuth popups show a mock sign-in page. `GoogleAuthProvider.credential('{"sub":"abc123","email":"foo@example.com","email_verified":true}')` works only in the emulator.

## 3. Generic OIDC and SAML (Identity Platform upgrade required)

**OIDC.** In the console, add a new provider → OpenID Connect. You need the client ID (it must match `aud`), the issuer (where `/.well-known/openid-configuration` resolves) and the client secret for the **code flow**. The docs say to use the code flow whenever possible; the implicit flow is "strongly discouraged". Values must match exactly.
```js
const provider = new OAuthProvider('oidc.my-provider');
provider.addScope('profile'); provider.setCustomParameters({ login_hint: 'user@example.com' });
const r = await signInWithPopup(auth, provider);   // or redirect + getRedirectResult
// Manual: signInWithCredential(auth, provider.credential({ idToken }))
```

**SAML.** Web only, and SP-initiated only. Add a new provider → SAML with the IdP entity ID, SSO URL and certificate, plus your SP entity ID.
```js
const provider = new SAMLAuthProvider('saml.my-idp');
const r = await signInWithRedirect(auth, provider);
// attributes: getAdditionalUserInfo(r).profile, or ID token claim firebase.sign_in_attributes
```
Email is populated only if the NameID uses the emailAddress format. Common pattern: a blocking function copies stable SAML attributes into `customClaims` and volatile ones (groups) into `sessionClaims`. See `project-config.md`.

## 4. Account linking
- **Upgrade the current user:** `linkWithCredential(user, cred)`, `linkWithPopup` or `linkWithRedirect`. The uid stays the same, which is how anonymous users convert.
- **The credential already belongs to another user** (`auth/credential-already-in-use`): sign in as that user, merge your app data, then delete the orphaned account.
- **`auth/account-exists-with-different-credential`** happens with "One account per email address", the default. The user signed up with provider A and now tries provider B with the same email.
  1. Take the pending credential with `OAuthProvider.credentialFromError(e)`, or the provider-specific equivalent. Store it in sessionStorage if a redirect follows.
  2. Have the user sign in with the original provider. With enumeration protection on, you can't look up which provider that is, so ask the user.
  3. Call `linkWithCredential(result.user, pendingCred)`.
- **Trusted-provider auto-linking:** a trusted provider (Google for Gmail, Apple, Microsoft for Outlook, Yahoo) signing in with the same email as an *unverified* email/password account **replaces** the password method. That protects against pre-hijacking.
- `unlink(user, providerId)`. Signing in with that provider again creates a **new** account.

## 5. MFA: SMS (Identity Platform)
**Prerequisites:**
- An upgraded project.
- A first factor other than phone, anonymous, custom token or Game Center.
- **A verified email.**
- An authorized domain and an SMS region policy that allows the regions you need.
- SMS MFA enabled under Sign-in method → Advanced.
- For tenants, set `auth.tenantId`.

**Enroll (web):**
```js
await reauthenticateWithCredential(user, cred);                      // fresh login
const verifier = new RecaptchaVerifier(auth, 'recaptcha', { size: 'invisible' });
const session = await multiFactor(user).getSession();
const verificationId = await new PhoneAuthProvider(auth).verifyPhoneNumber({ phoneNumber, session }, verifier);
const assertion = PhoneMultiFactorGenerator.assertion(PhoneAuthProvider.credential(verificationId, code));
await multiFactor(user).enroll(assertion, 'Personal phone');
```
**Sign in:**
```js
try { await signInWithEmailAndPassword(auth, email, pw); }
catch (e) {
  if (e.code !== 'auth/multi-factor-auth-required') throw e;
  const resolver = getMultiFactorResolver(auth, e);
  const hint = resolver.hints[0];                          // factorId: PhoneMultiFactorGenerator.FACTOR_ID | TotpMultiFactorGenerator.FACTOR_ID
  const vid = await new PhoneAuthProvider(auth).verifyPhoneNumber({ multiFactorHint: hint, session: resolver.session }, verifier);
  const cred = await resolver.resolveSignIn(PhoneMultiFactorGenerator.assertion(PhoneAuthProvider.credential(vid, code)));
}
```
- With federated first factors, the error is thrown from `signInWithPopup` or `getRedirectResult`.
- Strongly encourage users to enroll **two or more factors**, because losing the only one locks them out. Admin recovery is Node-only; see `admin-sdk.md` §11.
- The backend can see whether MFA was used through the ID token claim `firebase.sign_in_second_factor`.

## 6. MFA: TOTP (web SDK 9.19.1+)
Enable it with Admin Node SDK 11.6.0+:
```js
await getAuth().projectConfigManager().updateProjectConfig({
  multiFactorConfig: { providerConfigs: [{ state: 'ENABLED', totpProviderConfig: { adjacentIntervals: 5 } }] } });
// adjacentIntervals 0–10 (default 5) = tolerated 30-s windows. REST alternative: PATCH identitytoolkit admin/v2 .../config?updateMask=mfa
```
```js
// Enroll
const secret = await TotpMultiFactorGenerator.generateSecret(await multiFactor(user).getSession());
showQr(secret.generateQrCodeUrl(user.email, 'My App')); show(secret.secretKey);      // always show the key too
await multiFactor(user).enroll(TotpMultiFactorGenerator.assertionForEnrollment(secret, otp), 'Authenticator');
// Sign in
await resolver.resolveSignIn(TotpMultiFactorGenerator.assertionForSignIn(hint.uid, otp));
```
Unenrolling the most recently added factor throws `auth/user-token-expired` and signs the user out. Reauthenticate and retry.
