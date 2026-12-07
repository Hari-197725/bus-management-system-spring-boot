# Firebase Auth: Flutter (Dart)

## Contents
1. Setup
2. Auth state streams and currentUser
3. ID tokens and calling a backend
4. Persistence (web only)
5. Email/password and profile
6. Email link
7. Federated providers (native vs web)
8. Phone
9. Anonymous, linking, custom tokens
10. MFA
11. Errors

---

## 1. Setup
```bash
firebase login
dart pub global activate flutterfire_cli
flutterfire configure            # generates lib/firebase_options.dart; re-run when adding platforms/products
flutter pub add firebase_core firebase_auth
```
```dart
import 'package:firebase_core/firebase_core.dart';
import 'package:firebase_auth/firebase_auth.dart';
import 'firebase_options.dart';
Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await Firebase.initializeApp(options: DefaultFirebaseOptions.currentPlatform);
  // await FirebaseAuth.instance.useAuthEmulator('localhost', 9099);   // after initializeApp
  runApp(const MyApp());
}
```
- Minimum versions: iOS 15, macOS 11, Android API 24. Windows support is "not intended for production use cases".
- The platform prerequisites still apply: SHA-1 and SHA-256 for Android, APNs and URL schemes for iOS, authorized domains for web. See `android.md` and `apple.md`.

## 2. Auth state streams
| Stream | Fires on |
|---|---|
| `authStateChanges()` | subscribe, sign-in, sign-out |
| `idTokenChanges()` | the above plus token refresh (including after `getIdTokenResult(true)`) |
| `userChanges()` | the above plus `reload()`, `updateProfile/Email/Password/PhoneNumber`, `unlink()` |

```dart
StreamBuilder<User?>(stream: FirebaseAuth.instance.authStateChanges(),
  builder: (ctx, snap) => snap.data == null ? const SignInPage() : const HomePage());
```
- Don't call `.listen()` inside `build()`. Use a `StreamBuilder` or a state-management provider.
- None of the streams fire for Admin SDK changes or for a user disabled elsewhere. `currentUser!.reload()` surfaces those, throwing `user-disabled` or `user-not-found`.
- `currentUser` is null while signed out *or* before the first event. The first event arrives after the local credential is restored.

## 3. ID tokens and calling a backend
```dart
final token = await FirebaseAuth.instance.currentUser!.getIdToken();          // auto-refresh
final r = await FirebaseAuth.instance.currentUser!.getIdTokenResult(true);     // r.claims?['admin'] after role change
await http.get(uri, headers: {'Authorization': 'Bearer $token'});
```
Never send `uid` as identity. Custom claims set on the server reach the client only through a new token.

## 4. Persistence (web only)
Native platforms always persist, and this isn't configurable. Clearing app data removes the session. On iOS and macOS the keychain can keep it **across uninstall**.
Web defaults to IndexedDB. Set it at init with `FirebaseAuth.instanceFor(app: Firebase.app(), persistence: Persistence.LOCAL /*SESSION/NONE*/)`, or change it later with `setPersistence(Persistence.SESSION)`.

## 5. Email/password and profile
```dart
try {
  await FirebaseAuth.instance.createUserWithEmailAndPassword(email: e, password: p);   // also signs in
  await FirebaseAuth.instance.signInWithEmailAndPassword(email: e, password: p);
} on FirebaseAuthException catch (err) {
  // weak-password, email-already-in-use, invalid-credential (with enumeration protection), user-disabled, too-many-requests
}
await user.sendEmailVerification();
await FirebaseAuth.instance.sendPasswordResetEmail(email: e);
await FirebaseAuth.instance.setLanguageCode('fr');
await user.updateDisplayName('Jane'); await user.updatePhotoURL(url);
await user.verifyBeforeUpdateEmail(newEmail); await user.updatePassword(newPw); await user.delete();  // recent login
await user.reauthenticateWithCredential(EmailAuthProvider.credential(email: e, password: p));
```

## 6. Email link
```dart
final acs = ActionCodeSettings(url: 'https://app.example.com/finish', handleCodeInApp: true,
    iOSBundleId: 'com.example.ios', androidPackageName: 'com.example.android',
    androidInstallApp: true, androidMinimumVersion: '12' /*, linkDomain: 'custom.hosting.domain' */);
await FirebaseAuth.instance.sendSignInLinkToEmail(email: e, actionCodeSettings: acs);   // store e locally
if (FirebaseAuth.instance.isSignInWithEmailLink(link)) {
  await FirebaseAuth.instance.signInWithEmailLink(email: storedEmail, emailLink: link);
}
```
Requirements:
- Email/Password plus Email link enabled.
- An authorized `url` domain.
- `handleCodeInApp: true`.
- Dynamic Links shut down on 25 Aug 2025. Use Hosting links (`linkDomain` must be a custom Hosting domain, not `web.app` or `firebaseapp.com`), and don't set `dynamicLinkDomain`.
- Don't pass the email in the URL.

## 7. Federated providers
| Provider | Native (Android/iOS) | Web |
|---|---|---|
| Google | `google_sign_in` plugin: `GoogleSignIn.instance.authenticate()`, then `googleUser.authentication.idToken`, then `GoogleAuthProvider.credential(idToken: ...)` and `signInWithCredential` | `signInWithPopup(GoogleAuthProvider())` or `signInWithRedirect` |
| Apple | `signInWithProvider(AppleAuthProvider())` | `signInWithPopup(AppleAuthProvider())` |
| Microsoft / GitHub / Yahoo / X | `signInWithProvider(MicrosoftAuthProvider())`, etc. | `signInWithPopup(...)` |
| Facebook | `flutter_facebook_auth`, then `FacebookAuthProvider.credential(token)` | `signInWithPopup(FacebookAuthProvider()..addScope('email'))` |
| Game Center / Play Games | `GameCenterAuthProvider.credential()` / `PlayGamesAuthProvider.credential(serverAuthCode:)` | n/a |

- Get the provider access token from `userCredential.credential?.accessToken`.
- Apple: the nonce variant is `AppleAuthProvider.credentialWithIDToken(idToken, rawNonce, fullName)`. Revoke on account deletion with `revokeTokenWithAuthorizationCode(userCredential.additionalUserInfo?.authorizationCode)`.
- Facebook emails are not marked verified by Firebase.
- Use the matching link and reauth methods: `linkWithProvider` / `linkWithPopup` and `reauthenticateWithProvider` / `reauthenticateWithPopup`.

## 8. Phone
```dart
// Android/iOS
await FirebaseAuth.instance.verifyPhoneNumber(
  phoneNumber: '+16505553434',
  verificationCompleted: (PhoneAuthCredential c) async => FirebaseAuth.instance.signInWithCredential(c), // Android auto-retrieval only
  verificationFailed: (FirebaseAuthException e) { /* invalid-phone-number, quota */ },
  codeSent: (String verificationId, int? resendToken) { /* resendToken null on iOS */ },
  codeAutoRetrievalTimeout: (String verificationId) {},
);
final cred = PhoneAuthProvider.credential(verificationId: vid, smsCode: code);
await FirebaseAuth.instance.signInWithCredential(cred);

// Web
final confirmation = await FirebaseAuth.instance.signInWithPhoneNumber('+16505553434'); // invisible reCAPTCHA by default
await confirmation.confirm(code);
```
Phone auth works on real devices and on web. Set the SMS region policy and use test numbers, as on the other platforms.

## 9. Anonymous, linking, custom tokens
- `signInAnonymously()`, then upgrade with `currentUser!.linkWithCredential(cred)`, which keeps the uid.
- `unlink(providerId)`. Link errors: `provider-already-linked`, `credential-already-in-use`, `invalid-credential`.
- `account-exists-with-different-credential`: `e.email` and `e.credential` carry the pending credential. Sign in with the existing provider, then `linkWithCredential(e.credential!)`.
- `signInWithCustomToken(token)` (errors `invalid-custom-token`, `custom-token-mismatch`).

## 10. MFA (Identity Platform)
- **Not supported:** Windows, or multi-tenancy on Flutter. The docs warn: "Avoid the use of SMS-based MFA."
- **Enroll:** `session = await user.multiFactor.getSession()`, then `verifyPhoneNumber(multiFactorSession: session, phoneNumber: ..., codeSent: ...)`, then `user.multiFactor.enroll(PhoneMultiFactorGenerator.getAssertion(cred))`.
- **Sign in:** catch `FirebaseAuthMultiFactorException e`. Use `e.resolver.hints` and `verifyPhoneNumber(multiFactorSession: e.resolver.session, multiFactorInfo: hint as PhoneMultiFactorInfo, ...)`, then `e.resolver.resolveSignIn(PhoneMultiFactorGenerator.getAssertion(cred))`.

## 11. Errors
`FirebaseAuthException` has `.code`, `.message`, and sometimes `.email` and `.credential`. Codes include:
`weak-password`, `email-already-in-use`, `invalid-email`, `user-not-found`, `wrong-password`, `invalid-credential`, `user-disabled`, `too-many-requests`, `operation-not-allowed`, `requires-recent-login`, `account-exists-with-different-credential`, `credential-already-in-use`, `provider-already-linked`, `no-such-provider`, `invalid-phone-number`, `invalid-verification-code`, `invalid-custom-token`, `custom-token-mismatch`, `network-request-failed`.

The full list is in the `firebase_auth` API reference on pub.dev.
