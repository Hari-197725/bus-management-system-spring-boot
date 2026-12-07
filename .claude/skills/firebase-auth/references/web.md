# Firebase Auth: Web (modular JS SDK v9+)

Everything here is imported from `firebase/auth` unless noted. The namespaced v8 API (`firebase.auth()`) is different. Match whatever the project already uses, and suggest migrating rather than mixing the two.

## Contents
1. Init and emulator
2. Auth state observers and currentUser
3. ID tokens and calling a backend
4. Persistence
5. Email/password, verification, reset, password policy
6. Email-link (passwordless)
7. Google and popup-vs-redirect (+ redirect best practices)
8. Phone
9. Anonymous, account linking, unlinking
10. Reauth, profile, email change, delete, sign-out
11. Custom tokens, language, tenants
12. Custom email action handler
13. Service-worker sessions and FirebaseUI
14. Error codes

---

## 1. Init and emulator
```js
import { initializeApp } from "firebase/app";
import { getAuth, connectAuthEmulator } from "firebase/auth";
const app = initializeApp(firebaseConfig);          // config incl. apiKey, authDomain, projectId
export const auth = getAuth(app);
if (location.hostname === "localhost") connectAuthEmulator(auth, "http://127.0.0.1:9099");  // right after init
```
- `initializeAuth(app, { persistence, popupRedirectResolver })` gives finer control and a smaller bundle when popup and redirect aren't used.
- Emulator: "Do not use with production credentials as emulator traffic is not encrypted."
- In `firebaseConfig`, normally change only `authDomain`, and only for the redirect fix in §7.

## 2. Auth state observers and currentUser
```js
import { onAuthStateChanged, onIdTokenChanged } from "firebase/auth";
const unsub = onAuthStateChanged(auth, (user) => { /* sign-in / sign-out */ });
onIdTokenChanged(auth, (user) => { /* sign-in, sign-out AND token refresh: use this to sync a token to a server/cookie */ });
await auth.authStateReady();      // resolves once the initial state is known
auth.currentUser;                 // User | null. null can also mean "not initialized yet"
```
- Don't read `auth.currentUser` at page load and conclude the user is signed out. Await `authStateReady()` or use the observer.
- With `signInWithRedirect`, `onAuthStateChanged` waits until `getRedirectResult` resolves.
- `beforeAuthStateChanged(auth, cb, onAbort)` is a blocking hook that can veto a state change.
- To pick up changes made on other devices or by the Admin SDK, call `await reload(user)`.

## 3. ID tokens and calling a backend
```js
import { getIdToken, getIdTokenResult } from "firebase/auth";
const token = await auth.currentUser.getIdToken();          // auto-refreshes when expiring (~5 min)
const res = await fetch("/api/v1/bookings", { headers: { Authorization: `Bearer ${token}` } });

const r = await auth.currentUser.getIdTokenResult(/*forceRefresh*/ true); // after a role change
r.claims.admin; r.authTime; r.signInProvider; r.expirationTime;
```
- Call `getIdToken()` per request instead of caching the string, because the SDK handles refresh.
- Client-side claims "are not to be trusted as they are parsed client side". Use them only to show or hide UI.
- `user.uid`: "Do NOT use this value to authenticate with your backend server". Send the ID token instead.

## 4. Persistence
`browserLocalPersistence` (default in browsers), `browserSessionPersistence`, `inMemoryPersistence` (use for server-side session cookies), `indexedDBLocalPersistence`, and `browserCookiePersistence` (public preview, for SSR/middleware).
```js
import { setPersistence, browserSessionPersistence } from "firebase/auth";
await setPersistence(auth, browserSessionPersistence);
```
- The default is none in Node.js, and `setPersistence` doesn't work there.
- Persistence survives `signInWithRedirect`. Auth persistence is not the same as Firestore offline persistence.

## 5. Email/password
```js
import { createUserWithEmailAndPassword, signInWithEmailAndPassword, sendEmailVerification,
         sendPasswordResetEmail, validatePassword } from "firebase/auth";
const { user } = await createUserWithEmailAndPassword(auth, email, password);   // also signs in
await sendEmailVerification(user, { url: "https://app.example.com/after-verify" });
await signInWithEmailAndPassword(auth, email, password);
await sendPasswordResetEmail(auth, email);
const status = await validatePassword(auth, pw);   // status.isValid, status.containsUppercaseLetter, ...
```
- Enable Email/Password under Authentication → Sign-in method. Per-IP sign-up quotas apply (100 accounts per hour per IP).
- Password policy (Console → Settings) can require lowercase, uppercase, numeric and special characters, with a minimum length of 6–30 (default 6) and a maximum of 4096. In "Require" mode, non-compliant sign-ups fail. In "Notify" mode, use `validatePassword` to prompt the user.
- With **email-enumeration protection** on (the default for projects created on or after 15 Sep 2023), errors are generic (often `auth/invalid-credential`), `sendPasswordResetEmail` doesn't throw for unknown emails, and `fetchSignInMethodsForEmail` returns `[]`.
- Email/password accounts are unverified. Google (@gmail.com), Yahoo, Microsoft (@outlook.com/@hotmail.com) and Apple are trusted verifiers.

## 6. Email-link (passwordless)
```js
import { sendSignInLinkToEmail, isSignInWithEmailLink, signInWithEmailLink } from "firebase/auth";
const acs = { url: "https://app.example.com/finishSignIn", handleCodeInApp: true /* required */ ,
              // iOS: { bundleId }, android: { packageName, installApp, minimumVersion }, linkDomain: "custom.hosting.domain"
};
await sendSignInLinkToEmail(auth, email, acs);
localStorage.setItem("emailForSignIn", email);

if (isSignInWithEmailLink(auth, location.href)) {
  let email = localStorage.getItem("emailForSignIn") ?? prompt("Confirm your email");  // other-device case
  await signInWithEmailLink(auth, email, location.href);
  localStorage.removeItem("emailForSignIn");
}
```
- Enable both Email/Password and "Email link (passwordless sign-in)". The continue URL's domain must be authorized.
- "Do not pass the user's email in the redirect URL parameters and re-use it as this may enable session injections." If the link opens on another device, ask the user for their email again.
- Completing an email-link sign-in removes earlier unverified sign-in methods and invalidates existing sessions.
- Link or reauthenticate with `EmailAuthProvider.credentialWithLink(email, href)`.
- The Dynamic Links shutdown (25 Aug 2025) **doesn't affect web** email links. It only affects handling links in mobile apps. Never set `dynamicLinkDomain`.
- Spark plans can send only **5 email-link sign-ins per day**; add billing for more.

## 7. Google and popup vs redirect
```js
import { GoogleAuthProvider, signInWithPopup, signInWithRedirect, getRedirectResult } from "firebase/auth";
const provider = new GoogleAuthProvider();
provider.addScope("https://www.googleapis.com/auth/contacts.readonly");
provider.setCustomParameters({ login_hint: "user@example.com" });

try {
  const result = await signInWithPopup(auth, provider);
  const oauthAccessToken = GoogleAuthProvider.credentialFromResult(result)?.accessToken; // for Google APIs, NOT your backend
} catch (e) { /* e.code, e.customData.email, GoogleAuthProvider.credentialFromError(e) */ }

// Redirect variant
await signInWithRedirect(auth, provider);        // navigates away
const result = await getRedirectResult(auth);    // on return; null if no redirect pending
```
- Reserved OAuth params (`client_id`, `redirect_uri`, `response_type`, `scope`, `state`, `response_mode`) are ignored in `setCustomParameters`.
- Redirect is "preferred on mobile devices". Popups are occasionally blocked, so trigger them directly from a click handler.

**Redirect best practices (required for production on modern browsers).** Chrome 115+ (from 24 Jun 2024), Firefox 109+ and Safari 16.1+ block the cross-origin storage the old redirect flow used.
- App served from `<project>.firebaseapp.com`: nothing to do.
- **Option 1** (Firebase Hosting custom domain or `web.app`): set `authDomain` to your app's own domain, and add `https://<your-domain>/__/auth/handler` to each provider's OAuth redirect URIs.
- **Option 2:** use `signInWithPopup` instead.
- **Option 3:** reverse-proxy `/__/auth/*` on your domain to `<project>.firebaseapp.com`. A 302 redirect won't work.
- **Option 4:** self-host the helper files from `/__/auth/` and re-sync them periodically. This doesn't work for Apple or SAML.
- **Option 5:** do the provider's own sign-in, then `signInWithCredential`. The docs call this "a complex approach".

## 8. Phone
```js
import { RecaptchaVerifier, signInWithPhoneNumber } from "firebase/auth";
auth.languageCode = "en";
window.recaptchaVerifier = new RecaptchaVerifier(auth, "sign-in-button", { size: "invisible", callback: () => {} });
const confirmation = await signInWithPhoneNumber(auth, "+16505553434", window.recaptchaVerifier);  // E.164
const cred = await confirmation.confirm(code);
// On error: grecaptcha.reset(widgetId) or recaptchaVerifier.clear() then re-render (tokens are single use)
```
- Enable Phone and **set the SMS region policy**: "For new projects, the default policy allows no regions."
- "localhost is not allowed as a hosted domain for the purposes of phone auth". Use `127.0.0.1`, a test domain or the emulator.
- Phone-only sign-in "is less secure than the other available methods". Get user consent, because Google stores numbers for abuse prevention.
- Test numbers: up to 10 fictional 555 numbers with fixed 6-digit codes. Their tokens are real, so keep them secret and rotate them. In tests only: `auth.settings.appVerificationDisabledForTesting = true`.
- SMS sending requires the Blaze plan. Limits are in `project-config.md`.

## 9. Anonymous, linking, unlinking
```js
import { signInAnonymously, linkWithCredential, linkWithPopup, unlink, EmailAuthProvider } from "firebase/auth";
await signInAnonymously(auth);
// upgrade later, keeping the same uid:
await linkWithCredential(auth.currentUser, EmailAuthProvider.credential(email, password));
await linkWithPopup(auth.currentUser, new GoogleAuthProvider());
await unlink(auth.currentUser, "google.com");
```
- Linking fails with `auth/credential-already-in-use` if the credential belongs to another user. To merge: save the old user's data, `signInWithCredential(newCred)`, merge into the new user, then `deleteUser(oldUser)`.
- After unlinking, signing in with that provider again creates a **new, separate account**.
- `auth/account-exists-with-different-credential` (with "One account per email" on): take the pending credential from `OAuthProvider.credentialFromError(e)` (store it in sessionStorage across redirects), sign in with the existing method, then `linkWithCredential(user, pending)`.
- Auto-linking rules: a trusted provider overwrites an untrusted one with the same email; going from trusted to untrusted errors; two trusted providers link.
- Anonymous auto-cleanup of accounts older than 30 days is Identity Platform only. Linked accounts are kept.
- There is a known `linkWithCredential` issue in some projects (firebase-js-sdk #7675).

## 10. Reauth, profile, email change, delete, sign-out
```js
import { reauthenticateWithCredential, reauthenticateWithPopup, updateProfile, verifyBeforeUpdateEmail,
         updatePassword, deleteUser, signOut } from "firebase/auth";
await reauthenticateWithCredential(user, EmailAuthProvider.credential(email, pw)); // or reauthenticateWithPopup
await updateProfile(user, { displayName, photoURL });   // NOT sanitized: escape before rendering (XSS)
await verifyBeforeUpdateEmail(user, newEmail);           // preferred over the deprecated updateEmail
await updatePassword(user, newPw);                       // expires tokens on other devices
await deleteUser(user);
await signOut(auth);                                     // does NOT revoke tokens server-side
```
- Delete, email change and password change need a recent login (`auth/requires-recent-login`).
- If self-service is disabled in the console, these fail with `auth/admin-restricted-operation`.

## 11. Custom tokens, language, tenants
- `signInWithCustomToken(auth, tokenFromYourServer)`.
- `auth.languageCode = "fr"` or `auth.useDeviceLanguage()` localizes emails, SMS, reCAPTCHA and OAuth screens.
- Multi-tenancy (Identity Platform): set `auth.tenantId = "tenant-123"` before sign-in. `null` means the parent project.

## 12. Custom email action handler
Configure it under Console → Authentication → Templates → "customize action URL". Query params are `mode` (`resetPassword` | `recoverEmail` | `verifyEmail`), `oobCode`, `apiKey`, `continueUrl` and `lang`.
```js
import { verifyPasswordResetCode, confirmPasswordReset, checkActionCode, applyActionCode } from "firebase/auth";
// resetPassword:  const email = await verifyPasswordResetCode(auth, oobCode); await confirmPasswordReset(auth, oobCode, newPw);
// recoverEmail:   const info = await checkActionCode(auth, oobCode); await applyActionCode(auth, oobCode);
// verifyEmail:    require a button click, THEN applyActionCode (email scanners prefetch links and burn codes)
```

## 13. Service-worker sessions and FirebaseUI
- A service worker can attach `Authorization: Bearer` to same-origin fetches. It needs HTTPS or localhost, must be registered with `scope: '/'`, and must call `clients.claim()` on activate.
- FirebaseUI for web is now `@firebase-oss/ui-core`, `ui-react@beta` and `ui-angular@beta`, initialized with `initializeUI({ app, behaviors })`. The behaviors include `providerRedirectStrategy()`, `autoUpgradeAnonymousUsers()` and `oneTapSignIn()`. For migrating from v6, see MIGRATION.md in the repo.

## 14. Common error codes (`e.code`)
`auth/invalid-credential`, `auth/invalid-email`, `auth/user-disabled`, `auth/user-not-found`*, `auth/wrong-password`*, `auth/email-already-in-use`, `auth/weak-password`, `auth/missing-password`, `auth/too-many-requests`, `auth/network-request-failed`, `auth/popup-blocked`, `auth/popup-closed-by-user`, `auth/cancelled-popup-request`, `auth/unauthorized-domain`, `auth/operation-not-allowed`, `auth/requires-recent-login`, `auth/account-exists-with-different-credential`, `auth/credential-already-in-use`, `auth/provider-already-linked`, `auth/invalid-verification-code`, `auth/code-expired`, `auth/invalid-phone-number`, `auth/quota-exceeded`, `auth/captcha-check-failed`, `auth/multi-factor-auth-required`, `auth/invalid-action-code`, `auth/expired-action-code`, `auth/user-token-expired`, `auth/invalid-api-key`, `auth/admin-restricted-operation`, `auth/tenant-id-mismatch`, `auth/missing-or-invalid-nonce`.

*With enumeration protection on, these collapse into `auth/invalid-credential`. Error objects carry `code`, `message`, and sometimes `customData.email` and a credential (retrieve it with `XxxAuthProvider.credentialFromError(e)`).
