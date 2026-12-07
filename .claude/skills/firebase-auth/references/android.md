# Firebase Auth: Android (Kotlin)

## Contents
1. Setup
2. Auth state, currentUser, ID tokens
3. Email/password, verification, reset
4. Google Sign-In (Credential Manager)
5. Phone auth
6. Email link (post-Dynamic-Links)
7. Anonymous and account linking
8. MFA
9. Reauth, delete, sign-out
10. Errors

---

## 1. Setup
```kotlin
// app/build.gradle.kts
dependencies {
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))   // BoM version current in the docs read; check project
    implementation("com.google.firebase:firebase-auth")                     // no version with BoM
}
```
- Add `google-services.json` to `app/` and apply the `com.google.gms.google-services` plugin. **Re-download it after enabling Google sign-in**, since it then carries the OAuth client.
- Register the **SHA-1 and SHA-256** fingerprints under Project settings → Your apps, for debug, release and the Play App Signing key. Google sign-in, phone auth (Play Integrity) and App Links need them.
- `private lateinit var auth: FirebaseAuth` … `auth = Firebase.auth` (Java: `FirebaseAuth.getInstance()`).
- Localization: `auth.setLanguageCode("fr")` or `auth.useAppLanguage()`.
- Emulator: `Firebase.auth.useEmulator("10.0.2.2", 9099)` (`10.0.2.2` is the host machine as seen from the Android emulator).

## 2. Auth state, currentUser, ID tokens
```kotlin
override fun onStart() { super.onStart(); updateUI(auth.currentUser) }   // null = signed out (or not yet initialized)

val listener = FirebaseAuth.AuthStateListener { a -> updateUI(a.currentUser) }
auth.addAuthStateListener(listener)      // remove in onStop: auth.removeAuthStateListener(listener)
// FirebaseAuth.IdTokenListener / addIdTokenListener also fires on token refresh

Firebase.auth.currentUser?.getIdToken(/* forceRefresh = */ false)
    ?.addOnSuccessListener { result -> val idToken = result.token; val claims = result.claims
        // send "Authorization: Bearer $idToken" to your backend (OkHttp/Retrofit interceptor)
    }
```
- "Do NOT use this value [uid] to authenticate with your backend server … Use FirebaseUser.getIdToken() instead."
- `currentUser` can be non-null while its token is invalid, for example after the user was deleted on another device. Calling `user.reload()` surfaces this.
- Use `getIdToken(true)` to pull in new custom claims after a server-side role change.
- Profile fields: `displayName`, `email`, `photoUrl`, `isEmailVerified`, `uid`, `providerData` (providerId, uid, ...).

## 3. Email/password, verification, reset
```kotlin
auth.createUserWithEmailAndPassword(email, password).addOnCompleteListener(this) { task ->
    if (task.isSuccessful) updateUI(auth.currentUser)          // also signed in
    else Log.w(TAG, "createUser failed", task.exception)
}
auth.signInWithEmailAndPassword(email, password).addOnCompleteListener(this) { /* same shape */ }
auth.currentUser!!.sendEmailVerification()
Firebase.auth.sendPasswordResetEmail(email)
user.updateProfile(userProfileChangeRequest { displayName = "Jane"; photoUri = Uri.parse("https://...") })
user.updatePassword(newPassword)      // needs recent login
user.verifyBeforeUpdateEmail(newEmail)   // preferred; updateEmail requires recent login and is deprecated
```
- The password policy and email-enumeration protection behave as on web: errors are vague and `fetchSignInMethodsForEmail` returns an empty list.
- In coroutines, use `kotlinx-coroutines-play-services` with `.await()` instead of listeners.

## 4. Google Sign-In (Credential Manager)
```kotlin
// deps: androidx.credentials:credentials:1.3.0, androidx.credentials:credentials-play-services-auth:1.3.0,
//       com.google.android.libraries.identity.googleid:googleid:1.1.1
val googleIdOption = GetGoogleIdOption.Builder()
    .setServerClientId(getString(R.string.default_web_client_id))   // the WEB client ID, not the Android one
    .setFilterByAuthorizedAccounts(true)                            // false to allow new accounts / first sign-in
    .build()
val request = GetCredentialRequest.Builder().addCredentialOption(googleIdOption).build()
val result = CredentialManager.create(context).getCredential(context, request)
val cred = result.credential
if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
    val idToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
    auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
}
// Sign-out must also clear credential state:
auth.signOut(); CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
```
- The current docs show only Credential Manager. Treat the legacy `GoogleSignInClient` (play-services-auth) as legacy and migrate away from it in new code.
- A common failure is `NoCredentialException` on the first sign-in with `setFilterByAuthorizedAccounts(true)`. Retry with `false`.

## 5. Phone auth
```kotlin
val options = PhoneAuthOptions.newBuilder(auth)
    .setPhoneNumber("+16505553434")            // E.164
    .setTimeout(60L, TimeUnit.SECONDS)
    .setActivity(this)                          // needed for reCAPTCHA fallback; optional since SDK 21.2.0
    .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
        override fun onVerificationCompleted(c: PhoneAuthCredential) { auth.signInWithCredential(c) } // instant/auto-retrieval
        override fun onVerificationFailed(e: FirebaseException) {
            when (e) { is FirebaseAuthInvalidCredentialsException -> {}  // bad number/request
                       is FirebaseTooManyRequestsException -> {}         // SMS quota
                       is FirebaseAuthMissingActivityForRecaptchaException -> {} }
        }
        override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) { verificationId = id; resendToken = token }
    }).build()
PhoneAuthProvider.verifyPhoneNumber(options)
// later
auth.signInWithCredential(PhoneAuthProvider.getCredential(verificationId, code))
```
- App verification uses **Play Integrity** (needs SHA-256, Auth SDK 21.2.0+) and falls back to reCAPTCHA (needs SHA-1, and the API key must allow `PROJECT_ID.firebaseapp.com`). SDKs older than 22.0.0 used SafetyNet.
- Enabling phone auth means agreeing to the Play Integrity terms. Set the SMS region policy, since new projects allow no regions.
- `verifyPhoneNumber` is reentrant and won't resend until the timeout passes. Persist an "in progress" flag in `onSaveInstanceState`.
- The "Missing initial state" error after reCAPTCHA means the browser didn't return to the app. Firefox for Android blocks this by default.
- Testing: use fictional numbers (at most 10) with `firebaseAuthSettings.setAppVerificationDisabledForTesting(true)`, `setAutoRetrievedSmsCodeForPhoneNumber(phone, code)` or `forceRecaptchaFlowForTesting(true)`. "Make sure this is disabled and no fictional phone numbers are hardcoded in your app when publishing".

## 6. Email link (post-Dynamic-Links)
Firebase Dynamic Links shut down on **25 Aug 2025**. Use Auth SDK **23.2.0+** (BoM 33.9.0+), which uses Firebase Hosting links at `/__/auth/links`.
```kotlin
val acs = actionCodeSettings {
    url = "https://app.example.com/finishSignUp?cartId=1234"
    handleCodeInApp = true                                     // required
    setAndroidPackageName("com.example.android", true, "12")
    setIOSBundleId("com.example.ios")
    // linkDomain = "links.example.com"   // custom Hosting domain; never set dynamicLinkDomain
}
Firebase.auth.sendSignInLinkToEmail(email, acs)      // save email in SharedPreferences
// In the activity receiving the link:
val link = intent.data.toString()
if (auth.isSignInWithEmailLink(link)) auth.signInWithEmailLink(savedEmail, link)
```
```xml
<intent-filter android:autoVerify="true">
  <action android:name="android.intent.action.VIEW"/>
  <category android:name="android.intent.category.BROWSABLE"/><category android:name="android.intent.category.DEFAULT"/>
  <data android:scheme="https" android:host="PROJECT_ID.firebaseapp.com" android:pathPrefix="/__/auth/links"/>
</intent-filter>
```
- Enable Email/Password plus Email link, authorize the domain, and register the SHA-256 so App Links verify.
- Don't put the email in the URL, since that enables session injection. Use HTTPS. Completing the link invalidates earlier unverified sign-in methods.
- To migrate, keep the old Dynamic Links intent filter during rollout and set the project's `mobileLinksConfig.domain` to the Hosting domain with the Admin SDK `projectConfigManager().updateProjectConfig(...)`.
- Link or reauthenticate with `EmailAuthProvider.getCredentialWithLink(email, link)`.

## 7. Anonymous and account linking
```kotlin
auth.signInAnonymously()
auth.currentUser!!.linkWithCredential(EmailAuthProvider.getCredential(email, password))   // keeps uid
auth.currentUser!!.unlink(providerId)
```
- Credential builders: `GoogleAuthProvider.getCredential(idToken, null)`, `EmailAuthProvider.getCredential(email, pw)`, `FacebookAuthProvider.getCredential(token)` and `PhoneAuthProvider.getCredential(id, code)`.
- Linking fails if the credential belongs to another user (`FirebaseAuthUserCollisionException`). Sign in with it and merge the data manually.
- Signing in again with an unlinked provider creates a new account.

## 8. MFA (Identity Platform upgrade required)
- Every provider can use MFA except phone, anonymous and Apple Game Center. MFA requires a verified email, and isn't supported with multi-tenancy on Android.
- **Enroll:** reauthenticate, then `user.multiFactor.session`, then `PhoneAuthOptions` with `.setMultiFactorSession(session)` and `verifyPhoneNumber`. Build `PhoneAuthProvider.getCredential(id, code)`, then `PhoneMultiFactorGenerator.getAssertion(cred)`, then `user.multiFactor.enroll(assertion, "Personal phone")`.
- **Sign in:** catch `FirebaseAuthMultiFactorException` from the first factor, read `e.resolver`, and pick a hint from `resolver.hints` (`PhoneMultiFactorGenerator.FACTOR_ID` / `TotpMultiFactorGenerator.FACTOR_ID`). Build options with `.setMultiFactorHint(hint).setMultiFactorSession(resolver.session)`, then call `resolver.resolveSignIn(assertion)`.
- Instant verification is on by default. Use `requireSmsValidation(true)` to force entering the SMS code.
- Encourage users to enroll more than one factor so they can't get locked out. TOTP details are in `providers-and-mfa.md`.

## 9. Reauth, delete, sign-out
```kotlin
user.reauthenticate(EmailAuthProvider.getCredential(email, pw)).addOnCompleteListener { user.delete() }
```
- Delete, email change and password change throw `FirebaseAuthRecentLoginRequiredException` when the login isn't recent.
- `Firebase.auth.signOut()` doesn't revoke tokens server-side. For Google, also call `clearCredentialState`.

## 10. Errors
These are exception classes, with `(e as FirebaseAuthException).errorCode` giving strings such as `ERROR_INVALID_EMAIL`:
- `FirebaseAuthInvalidCredentialsException`: bad credential or code.
- `FirebaseAuthInvalidUserException`: user disabled or deleted.
- `FirebaseAuthUserCollisionException`: email or credential already in use.
- `FirebaseAuthWeakPasswordException`
- `FirebaseAuthRecentLoginRequiredException`
- `FirebaseAuthMultiFactorException`
- `FirebaseAuthActionCodeException`
- `FirebaseAuthEmailException`
- `FirebaseTooManyRequestsException`
- `FirebaseNetworkException`
- `FirebaseAuthMissingActivityForRecaptchaException`

The docs' Android errors page currently 404s. Check the class reference at `firebase.google.com/docs/reference/android/com/google/firebase/auth/package-summary` before matching on specific code strings.
