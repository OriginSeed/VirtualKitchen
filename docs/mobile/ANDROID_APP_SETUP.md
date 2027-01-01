# Android app: setup

The Android app is the website inside an app shell made by [Capacitor](https://capacitorjs.com/docs) (MIT licence). The
screens, the backend and the database are the same ones the website uses; there is no second copy of the code.

```text
frontEnd/src ── npm run build ──► frontEnd/dist ─┬─► the website's server
                                                 └─► cap sync ──► frontEnd/android ── Android Studio ──► the app
```

## The pieces

| Piece | What it is |
|---|---|
| `frontEnd/capacitor.config.json` | The app's id, its name and the folder with the built website |
| `frontEnd/android/` | The app shell, an Android Studio project. Made once by `cap add android`, then kept in Git |
| `frontEnd/src/platform/nativeApp.ts` | `isNativeApp()`: whether the code runs inside the app or in a browser |
| `https://localhost` in `CORS_ALLOWED_ORIGINS` | The address the pages have inside the app; the backend must allow it |

**The app id** is `com.virtualkitchen.app`. It can be changed until the first upload to the Play Store, never after.

## Once per computer

1. Install [Android Studio](https://developer.android.com/studio) (2026.1.4 or later for Capacitor 9). Its first start
   downloads the Android SDK. It brings its own Java, so `JAVA_HOME` doesn't matter when building from Android Studio.
2. Point npm at the company's registry. Packages are never installed from the public one.
3. The Android build downloads its own libraries (Google's Maven repository, Maven Central, Gradle). Those need a company
   mirror too.

## Once for the project

From `frontEnd/`, with npm pointing at the company's registry:

1. `npm install @capacitor/core@9 @capacitor/android@9`
2. `npm install --save-dev @capacitor/cli@9`
3. `npm run build`
4. `npx cap add android`, which makes `frontEnd/android/`
5. Allow `http://` in **debug builds only**, so a test app can call the backend on the computer. Release builds must use
   an `https://` backend.

Commit `package.json`, `package-lock.json` and `android/` together.

## Every time you want to try the app

1. Start the backend on the computer, port 8080.
2. From `frontEnd/`, `npm run app:sync`: builds the website and copies it into the app.
3. `npm run app:open`, then press **Run** in Android Studio, with a phone connected or the emulator started.
4. Let the phone reach the computer's backend: `adb reverse tcp:8080 tcp:8080`. `adb` is in the SDK's `platform-tools`.
   Repeat it after reconnecting the phone.

The backend's address is fixed when the website is built (`VITE_API_BASE_URL`, else `http://localhost:8080`).

If the backend's environment sets `CORS_ALLOWED_ORIGINS`, add `https://localhost` to it. The default already has it.

## What is different inside the app

- **Google sign-in is hidden.** Google doesn't allow its web sign-in in an app's built-in browser. Password and email
  code work as usual.

## Before the Play Store

- [ ] Backend online at an `https://` address
- [ ] Google sign-in for Android (the backend accepts one Google client id today)
- [ ] Stay signed in for longer than 24 hours
- [ ] No sale of AI credits in the app, or sale through Google Play Billing (Razorpay isn't allowed for them)
- [ ] Delete account, in the app and from a web page; a privacy policy page
- [ ] Downloads (recipe export, print), sharing and the Back button checked on a real phone
- [ ] Timer alerts while the phone is locked, "recipe ready" notifications
- [ ] App icon and splash screen
- [ ] Signing key made and backed up outside Git (`*.jks`, `*.keystore` and `keystore.properties` are ignored)
