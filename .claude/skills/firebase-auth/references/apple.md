# Firebase Auth: Apple platforms (iOS/macOS, Swift)

## Contents
1. Setup
2. Auth state, currentUser, ID tokens
3. Email/password, verification, reset
4. Google Sign-In
5. Sign in with Apple (nonce, account deletion and token revocation)
6. Phone auth (APNs, reCAPTCHA, swizzling)
7. Email link
8. Anonymous and account linking
9. MFA
10. Reauth, delete, sign-out
11. Errors

---

## 1. Setup
- SPM: add `https://github.com/firebase/firebase-ios-sdk.git` and choose **FirebaseAuth**. Add `-ObjC` to Other Linker Flags.
- Add `GoogleService-Info.plist` to the target. It contains `CLIENT_ID` and `REVERSED_CLIENT_ID`.
- Call `FirebaseApp.configure()` in `application(_:didFinishLaunchingWithOptions:)`. In SwiftUI, attach the AppDelegate with `@UIApplicationDelegateAdaptor`.
- macOS: enable the **Keychain Sharing** capability, because the SDK stores users in the keychain.
- Localization: `Auth.auth().languageCode = "fr"` or `Auth.auth().useAppLanguage()`.
- Emulator: `Auth.auth().useEmulator(withHost: "127.0.0.1", port: 9099)`.
- Auth state lives in the keychain and can **survive app uninstall**. If that matters, sign out on the first launch after a reinstall, detected with a UserDefaults flag.

## 2. Auth state, currentUser, ID tokens
```swift
handle = Auth.auth().addStateDidChangeListener { auth, user in /* update UI */ }     // in viewWillAppear
Auth.auth().removeStateDidChangeListener(handle!)                                    // in viewWillDisappear
// addIDTokenDidChangeListener also fires on token refresh

let token = try await Auth.auth().currentUser?.getIDToken()                 // auto-refresh
let result = try await Auth.auth().currentUser?.getIDTokenResult(forcingRefresh: true)  // result.claims["admin"]
var req = URLRequest(url: apiURL); req.setValue("Bearer \(token!)", forHTTPHeaderField: "Authorization")
```
- Use the listener so you don't read `currentUser` while it's still initializing, when it can be nil.
- Don't send `uid` to the backend as identity. Send the ID token.
- Profile: `uid`, `email`, `displayName`, `photoURL`, `isEmailVerified`, `isAnonymous`, `providerData` and `multiFactor.enrolledFactors`. Change them with `createProfileChangeRequest()`, set the fields, then `commitChanges`.

## 3. Email/password, verification, reset
```swift
let r = try await Auth.auth().createUser(withEmail: email, password: password)   // also signs in
try await Auth.auth().signIn(withEmail: email, password: password)
try await Auth.auth().currentUser?.sendEmailVerification()
try await Auth.auth().sendPasswordReset(withEmail: email)
try await user.updatePassword(to: newPw)                 // recent login
try await user.sendEmailVerification(beforeUpdatingEmail: newEmail)   // preferred over updateEmail(to:)
```
The password policy and email-enumeration protection work the same as on web.

## 4. Google Sign-In
```swift
// SPM: https://github.com/google/GoogleSignIn-iOS ; URL Types → URL Schemes += REVERSED_CLIENT_ID
guard let clientID = FirebaseApp.app()?.options.clientID else { return }
GIDSignIn.sharedInstance.configuration = GIDConfiguration(clientID: clientID)
let res = try await GIDSignIn.sharedInstance.signIn(withPresenting: rootVC)
guard let idToken = res.user.idToken?.tokenString else { return }
let cred = GoogleAuthProvider.credential(withIDToken: idToken, accessToken: res.user.accessToken.tokenString)
try await Auth.auth().signIn(with: cred)
// URL handling: in application(_:open:options:) / .onOpenURL → GIDSignIn.sharedInstance.handle(url)
```
- Re-download the plist after enabling Google in the console. `GIDSignInButton` doesn't render in Interface Builder.
- On sign-out, also call `GIDSignIn.sharedInstance.signOut()` so the account picker appears next time.

## 5. Sign in with Apple
**Console and Apple setup:**
- Apple Developer Program membership.
- Enable the Sign in with Apple capability.
- A Services ID with return URL `https://PROJECT_ID.firebaseapp.com/__/auth/handler`.
- A private key, noting its Key ID.
- In the Firebase console, enter the Services ID, Team ID, key and Key ID under "OAuth code flow configuration".
- If Firebase sends emails to relay addresses, register `noreply@PROJECT_ID.firebaseapp.com` with Apple's private email relay.

**Nonce (required):**
```swift
let rawNonce = randomNonceString()                 // SecRandomCopyBytes-based
let request = ASAuthorizationAppleIDProvider().createRequest()
request.requestedScopes = [.fullName, .email]
request.nonce = sha256(rawNonce)                   // lowercase hex SHA-256 to Apple
// ASAuthorizationControllerDelegate:
let cred = OAuthProvider.appleCredential(withIDToken: idTokenString, rawNonce: rawNonce, fullName: appleIDCredential.fullName)
try await Auth.auth().signIn(with: cred)
```
- `.missingOrInvalidNonce` means the hashed nonce wasn't sent as a hex string.
- Apple shares the name **only on the first sign-in**. Pass `fullName` to persist it. There is no photo, and the email may be `@privaterelay.appleid.com`.
- Apple requires explicit user consent before linking an Apple ID to other data.
- Linking: Apple won't let you reuse a credential. Attempt the link, then read `AuthErrorUserInfoUpdatedCredentialKey` from the error's `userInfo`.
- **Account deletion (App Store requirement):** Firebase doesn't store Apple tokens. Run a fresh Apple sign-in to get `authorizationCode`, call `try await Auth.auth().revokeToken(withAuthorizationCode: code)`, then `try await user.delete()`. "you must ask the user to sign in again before revoking their token and deleting the account."
- Testers need an Apple ID with 2FA, signed in to iCloud.

## 6. Phone auth
**Setup:**
- The Push Notifications capability.
- An **APNs auth key (.p8)** uploaded under Firebase Console → Project settings → Cloud Messaging.
- Background Modes with "Background fetch" and "Remote notifications".
- A URL scheme for the reCAPTCHA fallback. The phone-auth page says the "Encoded App ID" (from General → Your apps); the MFA page says `REVERSED_CLIENT_ID`. Add whichever your console shows, or both.

```swift
let verificationID = try await PhoneAuthProvider.provider().verifyPhoneNumber("+16505553434", uiDelegate: nil)
UserDefaults.standard.set(verificationID, forKey: "authVerificationID")    // survive app relaunch
let cred = PhoneAuthProvider.provider().credential(withVerificationID: verificationID, verificationCode: code)
try await Auth.auth().signIn(with: cred)
```
- Verification uses silent APNs pushes (no user permission prompt needed) and falls back to reCAPTCHA in an `SFSafariViewController`. **The simulator always uses reCAPTCHA.**
- **Swizzling:** Firebase swizzles AppDelegate methods to get the APNs token and handle the push and URL callbacks. If `FirebaseAppDelegateProxyEnabled = NO`, you must forward these yourself, and it also disables FCM swizzling:
  - `didRegisterForRemoteNotificationsWithDeviceToken` → `Auth.auth().setAPNSToken(deviceToken, type: .unknown)`
  - `didReceiveRemoteNotification` → `if Auth.auth().canHandleNotification(userInfo) { completionHandler(.noData); return }`
  - `open url` / `scene(_:openURLContexts:)` → `Auth.auth().canHandle(url)`
- Testing: `Auth.auth().settings?.isAppVerificationDisabledForTesting = true` (fictional numbers only; never in production). Set the SMS region policy too.

## 7. Email link
- Add the Associated Domains capability with `applinks:PROJECT_ID.firebaseapp.com` (or your custom Hosting domain).
- The SDK must be **11.8.0+** (Dynamic Links shut down on 25 Aug 2025). Don't set `dynamicLinkDomain`.

```swift
let s = ActionCodeSettings(); s.url = URL(string: "https://app.example.com/finish"); s.handleCodeInApp = true
s.setIOSBundleID(Bundle.main.bundleIdentifier!)
try await Auth.auth().sendSignInLink(toEmail: email, actionCodeSettings: s)   // save email in UserDefaults
if Auth.auth().isSignIn(withEmailLink: link) { try await Auth.auth().signIn(withEmail: savedEmail, link: link) }
```
"The sign-in operation has to always be completed in the app." Handle the universal link in `onOpenURL` or `continueUserActivity`. Link or reauthenticate with `EmailAuthProvider.credential(withEmail:link:)`.

## 8. Anonymous and account linking
```swift
let r = try await Auth.auth().signInAnonymously()            // r.user.isAnonymous == true
try await Auth.auth().currentUser?.link(with: credential)     // upgrade; keeps uid
try await Auth.auth().currentUser?.unlink(fromProvider: "google.com")
```
If the credential is already in use, sign in with it and merge the data manually. Signing in again with an unlinked provider creates a new account.

## 9. MFA (Identity Platform)
- **Enroll:** reauthenticate, then `user.multiFactor.session()`. Call `PhoneAuthProvider.provider().verifyPhoneNumber(phone, uiDelegate: nil, multiFactorSession: session)`, build the credential, then `PhoneMultiFactorGenerator.assertion(with: cred)`, then `user.multiFactor.enroll(with: assertion, displayName: "Phone")`.
- **Sign in:** catch the error where `code == AuthErrorCode.secondFactorRequired.rawValue`. Get `resolver = error.userInfo[AuthErrorUserInfoMultiFactorResolverKey] as! MultiFactorResolver` and pick from `resolver.hints` (`PhoneMultiFactorID` / `TotpMultiFactorID`). Call `verifyPhoneNumber(with: hint, uiDelegate: nil, multiFactorSession: resolver.session)`, then `resolver.resolveSignIn(with: assertion)`.
- A verified email is required. Encourage users to enroll at least two factors.

## 10. Reauth, delete, sign-out
```swift
try await user.reauthenticate(with: EmailAuthProvider.credential(withEmail: email, password: pw))
try await user.delete()
do { try Auth.auth().signOut() } catch { /* keychain error */ }
```
The docs give two different codes for a stale login: `.requiresRecentLogin` (errors page) and `credentialTooOld` (manage-users page). Handle both.

## 11. Errors
These are `AuthErrorCode` cases. Read the code from `(error as NSError).code`.
- Common to all methods: `.networkError`, `.userNotFound`, `.userTokenExpired`, `.tooManyRequests`, `.invalidAPIKey`, `.appNotAuthorized`, `.keychainError`, `.internalError`.
- Sign-in: `.operationNotAllowed`, `.invalidEmail`, `.userDisabled`, `.wrongPassword`, `.invalidCredential`, `.emailAlreadyInUse`, `.invalidCustomToken`, `.customTokenMismatch`.
- Creating users: `.weakPassword` (user-facing text is in `NSLocalizedFailureReasonErrorKey`).
- User operations: `.requiresRecentLogin`, `.invalidUserToken`, `.providerAlreadyLinked`, `.credentialAlreadyInUse`, `.noSuchProvider`, `.userMismatch`.
- MFA: `.secondFactorRequired`.
- Only `.networkError` and `.tooManyRequests` are worth retrying automatically.
- Keys: `AuthErrorUserInfoNameKey` (cross-platform name), `AuthErrorUserInfoMultiFactorResolverKey`, `AuthErrorUserInfoUpdatedCredentialKey`.
