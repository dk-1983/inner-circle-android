<p align="center"><img src="pictures/inner-circle-android.png" alt="Inner Circle for Android by 4vrs — chat and calls on your own server" width="100%"></p>

# Inner Circle for Android

Android client for Inner Circle, a self-hosted messenger with encrypted chats and voice and video calls.

Enter the public HTTPS address of your Inner server (a hostname and optional port), then sign in with an existing username and password. On success the client displays the account and server. Sign out to revoke the session. The client remembers the server address and keeps the session token in memory until sign-out, expiry, or process termination. The application module is in `app/`, with Kotlin sources and localized Android resources under `app/src/main/`.

## Build

Open the repository root in Android Studio and sync Gradle. Use JDK 17 and Android SDK Platform 35. To build a debug APK on Windows, run `gradlew.bat assembleDebug`. On Linux or macOS, run `./gradlew assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`.
