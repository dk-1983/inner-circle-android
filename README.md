<p align="center"><img src="pictures/inner-circle-android.png" alt="Inner Circle for Android by 4vrs — chat and calls on your own server" width="100%"></p>

# Inner Circle for Android

Android client for Inner Circle, a self-hosted messenger with encrypted chats and voice and video calls.

Enter the public HTTPS address of your Inner server (a hostname and optional port), then sign in with an existing username and password. After sign-in the client lists the account’s private chats. Tap a conversation to open the server-hosted messenger inside the app, or choose Open messenger to start a chat. Existing encrypted history may require linking this installation from a trusted device. The native menu includes profile, call history, language settings (Auto, Eng, Ru), linked devices, About and sign-out. Sign out to revoke the session. The client remembers the server address and keeps the session token in memory until sign-out, expiry, or process termination. The application module is in `app/`, with Kotlin sources and localized Android resources under `app/src/main/`.

## Link a device

Sign in to the same account on both devices. Choose **Devices → Link a device via QR code or link**. On a trusted device, scan the new device’s request and approve it. Alternatively, generate a link on the trusted device and scan it on the new one. You can paste the link if the camera is unavailable. Scanning requires a server with the Devices QR scanner. The embedded web client decodes camera frames locally.

## Build

Open the repository root in Android Studio and sync Gradle. Use JDK 17 and Android SDK Platform 35. To build a debug APK on Windows, run `gradlew.bat assembleDebug`. On Linux or macOS, run `./gradlew assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`.
