<p align="center"><img src="pictures/inner-circle-android.png" alt="Inner Circle for Android by 4vrs — chat and calls on your own server" width="100%"></p>

# Inner Circle for Android

Android client for Inner Circle, a self-hosted messenger with encrypted chats and voice and video calls.

The initial build displays the Android client version. The application module is in `app/`, with Kotlin sources and localized Android resources under `app/src/main/`.

## Build

Open the repository root in Android Studio and sync Gradle. Use JDK 17 and Android SDK Platform 35. To build a debug APK on Windows, run `gradlew.bat assembleDebug`. On Linux or macOS, run `./gradlew assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`.
