<p align="center"><img src="pictures/inner-circle-android.png" alt="Inner Circle for Android by 4vrs — chat and calls on your own server" width="100%"></p>

# Inner Circle for Android

Android client for Inner Circle, a self-hosted messenger with encrypted chats and voice and video calls.

Enter the public HTTPS address of your Inner server (a hostname and optional port), then sign in with an existing username and password. After sign-in the client lists the account’s private chats. Tap a conversation to open the server-hosted messenger inside the app, or choose Open messenger to start a chat. Existing encrypted history may require linking this installation from a trusted device. The native menu includes profile, call history, language settings (Auto, Eng, Ru), linked devices, About and sign-out. Sign out to revoke the session. The client remembers the server address and keeps the session token in memory until sign-out, expiry, or process termination. The application module is in `app/`, with Kotlin sources and localized Android resources under `app/src/main/`.

## Link a device

Sign in to the same account on both devices. Choose **Devices → Link a device via QR code or link**. On a trusted device, scan the new device’s request and approve it. Alternatively, generate a link on the trusted device and scan it on the new one. You can paste the link if the camera is unavailable. Scanning requires a server with the Devices QR scanner. The embedded web client decodes camera frames locally.

## Notifications, camera and microphone

In Settings, enable background notifications and allow Android notifications. The app keeps an ongoing notification and connects directly to the selected server using GET /api/v1/push/events. Requires an updated server with Push enabled. Each account remembers its choice. Tap an alert to open its chat. Notifications contain no message body. The service uses the current in-memory session and stops on sign-out, expiry or process termination. After a force stop or reboot, open the app and sign in again. Power saving and network loss may delay alerts.

In Open messenger, use the attachment or profile picture control to take a photo or choose a file. The system camera receives access only to the temporary photo. Calls and recordings ask for camera and/or microphone permission for the selected HTTPS origin. Grants are reused only within the current messenger view while Android permission remains active. After the initial prompts, hold the record button again to see the live circular video preview on updated servers. Android also needs MODIFY_AUDIO_SETTINGS for WebRTC communication audio. The app handles overlapping capture prompts in sequence. Remote playback and the muted camera preview can start after permission prompts without another playback tap. Verify both a voice and video call in both directions, then record and send a five-second voice note and video note and play each on the receiving device. Test QR scanning, a voice note, an incoming video call and camera capture separately, including denied permission and cancellation.

## Build

Open the repository root in Android Studio and sync Gradle. Use JDK 17 and Android SDK Platform 35. To build a debug APK on Windows, run `gradlew.bat assembleDebug`. On Linux or macOS, run `./gradlew assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`.
