# Firebase Auth: Unity (C#) and C++

Coverage in the official docs is thinner for these SDKs: start, manage-users, password and Google pages. For other providers, the flow mirrors the native SDKs. Get a provider credential, then sign in with it, and check the API reference for exact names.

## Unity

**Setup**
- Unity 2022 LTS or later, iOS 15+, Android API 24+. The Google sign-in page says 34; the setup page says 24.
- Import `FirebaseAuth.unitypackage` and put `google-services.json` and `GoogleService-Info.plist` in `Assets/`.
- On iOS, don't disable method swizzling.
- Desktop (editor, Windows, macOS, Linux) is beta and for development only. Linux needs `libsecret` for credential storage.

```csharp
using Firebase; using Firebase.Auth; using Firebase.Extensions;
FirebaseAuth auth;
void Start() {
  FirebaseApp.CheckAndFixDependenciesAsync().ContinueWithOnMainThread(task => {
    if (task.Result == DependencyStatus.Available) {
      auth = FirebaseAuth.DefaultInstance;
      auth.StateChanged += OnAuthStateChanged; OnAuthStateChanged(this, null);
    } else Debug.LogError($"Firebase deps: {task.Result}");
  });
}
void OnDestroy() { if (auth != null) { auth.StateChanged -= OnAuthStateChanged; auth = null; } }
void OnAuthStateChanged(object s, System.EventArgs e) { var u = auth.CurrentUser; /* null = signed out; u.IsValid() */ }
```
**Threading:** a plain `ContinueWith` may run off the main thread. Use **`ContinueWithOnMainThread`** before touching GameObjects or UI.

**Methods** (all return `Task`; check `IsCanceled`, `IsFaulted` and `Exception`)
```csharp
auth.CreateUserWithEmailAndPasswordAsync(email, pw).ContinueWithOnMainThread(t => { AuthResult r = t.Result; FirebaseUser u = r.User; });
auth.SignInWithEmailAndPasswordAsync(email, pw);
auth.SignInAndRetrieveDataWithCredentialAsync(EmailAuthProvider.GetCredential(email, pw));
auth.SendPasswordResetEmailAsync(email);
user.SendEmailVerificationAsync();
user.UpdateUserProfileAsync(new UserProfile { DisplayName = "Jane", PhotoUrl = new System.Uri("https://...") });
user.UpdateEmailAsync(e); user.UpdatePasswordAsync(p); user.DeleteAsync(); user.ReauthenticateAsync(cred);
auth.SignOut();
user.TokenAsync(false).ContinueWithOnMainThread(t => { string idToken = t.Result; /* Bearer to backend */ });
```
- "Do not use UserId for backend auth". Send `TokenAsync()` to the backend.
- Profile fields: `DisplayName`, `Email`, `PhotoUrl`, `UserId`, `ProviderData`.

**Google Sign-In (Unity)**
1. Enable Google in the console and copy the **Web client ID**. iOS also needs `REVERSED_CLIENT_ID`.
2. Import `GoogleSignInNative.unitypackage` from googlesamples/siwg-mobile-unity-plugin.
3. Under Window → Google Sign-In Native → Settings, set the Web Client ID and iOS Reversed Client ID.
4. Run Assets → External Dependency Manager → Android Resolver → Force Resolve.
5. Use `GoogleSignInManager.Instance.StartSignIn()`. When `OnSignInCompleted(idToken)` fires, call `auth.SignInAndRetrieveDataWithCredentialAsync(GoogleAuthProvider.GetCredential(idToken, null))`.

If the project has custom `baseProjectTemplate.gradle` or `settingsTemplate.gradle` files, merge the plugin's Kotlin 1.9.24 definitions by hand.

## C++

```cpp
#include "firebase/app.h"
#include "firebase/auth.h"
#if defined(__ANDROID__)
firebase::App* app = firebase::App::Create(firebase::AppOptions(), jni_env, activity);
#else
firebase::App* app = firebase::App::Create(firebase::AppOptions());
#endif
firebase::auth::Auth* auth = firebase::auth::Auth::GetAuth(app);   // one Auth per App
```
**Futures:** methods return `firebase::Future<T>`. Either poll `...LastResult()` until `status() == firebase::kFutureStatusComplete`, then check `error() == firebase::auth::kAuthErrorNone` and read `*result()` or `error_message()`, or register a completion callback:
```cpp
auto f = auth->SignInWithEmailAndPassword(email, password);
f.OnCompletion([](const firebase::Future<firebase::auth::AuthResult>& r, void*) {
  // "We are probably in a different thread right now." Marshal to your main/game thread.
  if (r.error() == firebase::auth::kAuthErrorNone) { const firebase::auth::User& u = r.result()->user; }
}, nullptr);
```
- Completion lambdas passed with a `void* user_data` must not capture.
- **State listener:** subclass `firebase::auth::AuthStateListener`, override `OnAuthStateChanged(Auth*)`, and register it with `auth->AddAuthStateListener(&l)`. It fires once on registration. Use `auth->current_user()` and `.is_valid()`.
- **User operations:** `display_name()`, `email()`, `photo_url()`, `uid()`, `provider_data()`, `UpdateUserProfile(User::UserProfile{...})`, `UpdateEmail`, `UpdatePassword`, `SendEmailVerification`, `Delete`, `Reauthenticate(EmailAuthProvider::GetCredential(email, pw))`, `auth->SendPasswordResetEmail(email)` and `auth->SignOut()`.
- **Backend calls:** use `User::GetToken(force_refresh)`, not `uid()`.
- Doc inconsistencies: the start page uses `auth.current_user()` while manage-users uses `auth->current_user()`, and the create-user callback is shown typed as `Future<User*>` while `LastResult` returns `AuthResult`. Follow your SDK version's headers.

## Shared console settings
- **Password policy:** lowercase, uppercase, numeric and special characters; length 6–30 (default 6), maximum 4096; Require or Notify mode.
- **Email-enumeration protection:** on by default for projects created on or after 15 Sep 2023, so errors are less specific.
