<p align="center"><img src="pictures/inner-circle-android.png" alt="Inner Circle for Android by 4vrs — chat and calls on your own server" width="100%"></p>

**Contact links.** Open a public `?contact=login` link and choose Open in Inner. Sign in to the matching server and confirm the login. The `innercircle://host/contact/login` handler never changes your server or accepts keys. If unavailable, continue in the browser or paste the link in Inner search. The scanner beside search also accepts profile QR codes. These actions require the updated server web client.

# Background delivery (2026.12.15)

Inner Push first reads current events over HTTPS, then upgrades to a WebSocket. A missing heartbeat or unavailable upgrade falls back to HTTPS long polling. The notification settings show the current transport and missing session recovery. A per-session acknowledgement suppresses a queued Firebase fallback. Message delivery is confirmed separately after ciphertext fetch.

Enable notifications and Remember me for process recovery. Allow the Calls channel, full-screen alerts and background autostart where required by the device. Force stop requires reopening the app. A cold start needs an unlocked user profile after reboot. Test locked, foreground, Wi-Fi to cellular, remote decline and sign-out. Verify delivered without viewed in a closed chat.

Optional Firebase wake-up requires the matching server and app/src/release/google-services.json for store.v4rs.innercircle before assembling release. Keep it outside Git. Pushes to codex/incoming-calls verify a second release build with the base64 client file in Actions secret ANDROID_GOOGLE_SERVICES_B64. The uploaded unsigned artifact is built before this check and does not include Firebase configuration. Never put a service account in the app. Debug and builds without configuration use the direct service. Firebase receives an opaque binding, kind and expiry. The device fetches current state from Inner before showing anything.

# Inner Circle for Android

## Incoming call controls

Incoming calls use the same system bar and keyboard insets as the main window. The lock-screen panel stays protected from screenshots. After unlocking and entering the active call, check that a screenshot works as in an outgoing call. Return from the file picker and verify that the controls remain above the navigation bar.

Android 2026.12.18 loads the incoming call at the final window size behind the opaque native controls. Check that the call and chat fit the screen before and after unlocking, with round microphone, output and chat controls.

After answering an incoming voice or video call on an unlocked phone, use the same call dialog as for outgoing calls. Tap Chats, attach a document, send it and tap the call bar to return. The call stays in its original WebView. A locked voice call keeps native controls until unlocking. Chats requests unlock even if audio device discovery is still pending.

Device check: accept from a notification both unlocked and locked. Cancel unlock once and verify that chat content remains hidden. Unlock, switch audio output, mute and unmute, cancel the document picker, then send a file and return. Verify two-way audio, the selected output and video where applicable. Repeat the round trip, then hang up from the other phone.

With web client 2026.12.9 or newer, Settings shows background notification status on the button. Green requires a live service, allowed notifications, enabled channels and a successful server poll. Check Android notification categories for partial availability. Turning the service off remains a local choice.

### Message previews
Enable background notifications and choose Settings → Notification preview. With a matching live chat WebView, notifications show sender, available avatar and message type. Full also shows text or filenames, including potentially sensitive codes. Private hides the sender. If the view is unavailable or slow the service uses a generic alert. Calls bypass preview loading. Verify with a second account while minimized, after signing out and with the screen locked. Android lock screen visibility also depends on system settings.

2026.12.12 — с веб-клиентом 2026.12.8 нажмите имя в диалоге, выберите аудио или видео, затем «Звук». Выбор режима хранится локально. Android 12+ использует коммуникационные устройства, Android 8–11 — управление динамиком и Bluetooth SCO. Доступность зависит от телефона и гарнитуры. Проверьте входящий и исходящий вызовы, отключение гарнитуры, повторный звонок и возврат звука после завершения. Проверка — ./gradlew testDebugUnitTest assembleDebug.

## Android updates from 2026.12.11

Install the signed APK from Releases. Keep the existing app and its data when updating. Each release must increase versionCode and retain the same signing certificate and package (store.v4rs.innercircle). Debug builds now use a separate package (store.v4rs.innercircle.debug) and cannot serve as the attested primary app.

**Migrating from earlier debug builds:** Android rejects an update signed with a different certificate. Before uninstalling anything, link another device in Devices and verify that it can read old messages. Keep that device connected and check access to primary-device approval. If the phone is your only working copy, stop here. After installing the signed release, link it from the trusted device and verify your history before removing any backup.

CI runs unit tests and checks both package identities. Its unsigned release artifact is for the maintainer only. Never distribute debug builds as updates.

## Share to Inner Circle

With server 2026.12.21 and a signed-in, approved device, choose Inner Circle from Android Share. Review the destination, file names and sizes, edit the caption and tap Send. Text and links up to 4,000 characters and up to ten non-empty content streams with a known size of at most 2,000,000,000 bytes each are supported. Each attachment is a separate encrypted message. The first carries the caption.

Try sharing from Photos, Files and a browser. Check a multi-file selection on a slow network. The status shows the current file, its position in the batch, reading or acknowledged upload progress and a separate confirmation stage. If the operation stalls for two minutes the client closes the transfer window and shows a timeout. Retry in the same window after a dropped connection. Cancelling stops remaining work. Already delivered messages stay in the chat. Check the chat before starting a new share if confirmation was lost.

## Incoming calls · Android 2026.12.10

Install Inner server 2026.12.21 or newer first. Enable background notifications, check the Calls channel and allow lock-screen notifications. Android 14 and later may require special full-screen access in notification settings. The system controls whether the notification or full screen appears. On a server without v2 the previous chat-opening notification remains available.

The full-screen panel uses the Inner rings, labelled decline and answer controls and an elapsed timer once audio connects. The separate call screen uses your active session and the device’s existing conversation key. It shows no chat on the lock screen. Answering a voice call needs microphone permission. Unlock before granting missing permissions or accepting video. Declining never requests microphone or camera access. The service must still be running.

On a device, test answer, decline, cancellation, timeout, answer on a second device, denied full-screen access and a video call while locked. Verify audio in both directions. Check that the dialler stops ringing and returning to the lock screen does not expose a chat.

The launcher uses the two-ring Inner Circle mark with a themed layer on Android 13 and later. The background service, messages and incoming calls use its monochrome variant. To check it, enable background notifications and compare the status bar and notification shade with the launcher icon.

Android client for Inner Circle, a self-hosted messenger with encrypted chats and voice and video calls.

Enter your Inner HTTPS hostname and optional port. Choose **First sign-in with invitation** to paste a registration code or the complete invitation from that server. Set and confirm your password. Once it is saved, the sign-in form retains your username. Enter the new password to open your chat list.

On an updated server, **Remember me for 30 days** saves the expiring session encrypted with an Android Keystore key. Otherwise the session lasts in memory until sign-out, expiry or process termination. Sign out to revoke it. Tap a conversation to open the messenger or choose Open messenger to start a chat. The menu includes profile, call history, language settings (Auto, Eng, Ru), linked devices, About and sign-out.

## Link a device

### Device approval (2026.12.6)

Android 2026.12.9 adds Android Key Attestation for a server requesting a mobile primary. Only the selected HTTPS origin in the main frame can request proof. The app signs a login-bound challenge with a temporary Android Keystore key. Unsupported devices can still request linked access. A debug APK is for transition tests only. For production set INNER_KEYSTORE (absolute path), INNER_STORE_PASSWORD, INNER_KEY_ALIAS and INNER_KEY_PASSWORD in a private environment, then run ./gradlew assembleRelease. Register the SHA-256 digest of the APK signing certificate on the server. Keep the signing identity stable. Do not uninstall a previous build holding the only chat keys to change signatures.

New and restored sessions check `GET /api/v1/session` before loading native lists or starting alerts. Pending sessions open the server's secure approval screen for SMS bootstrap or approval from the primary device. After approval, press Back to recheck access and return to the native list. Back while pending offers Refresh or Sign out. Servers without a primary role keep the original flow.

Sign in to the same account on both devices. Choose **Devices → Link a device via QR code or link**. On a trusted device, scan the new device’s request and approve it. Alternatively, generate a link on the trusted device and scan it on the new one. You can paste the link if the camera is unavailable. Scanning requires a server with the Devices QR scanner. The embedded web client decodes camera frames locally.

## Notifications, camera and microphone

With Android 2026.12.8 and server 2026.12.7 or later, open **Menu → Settings → Background notifications** inside a conversation or use the native Settings screen. Both control the same direct connection. Allow Android notifications when prompted. If blocked, open Android notification settings, allow messages and calls, return and enable the background service. On older servers use Android Back to reach the native chat list and open Settings there.

The admitted chat WebView advertises `InnerCircleAndroid/1`. A user tap on the same-origin `/?notifications=native` link opens local controls without closing the chat. The link cannot grant permission or start the service. Test with permission granted, denied and restored via system settings, then stop the service from the other menu and check that both menus agree.

In Settings, enable background notifications and allow Android notifications. The app keeps an ongoing notification and connects directly to the selected server using GET /api/v2/push/events with a v1 fallback. Requires an updated server with Push enabled. Each account remembers its choice. Tap an alert to open its chat. Android 2026.12.13 posts the generic notification immediately. An available preview can update it silently. With Remember me and notifications enabled, the service requests recovery after an OS process restart, update or reboot following unlock. It rechecks device access before polling. Temporary sessions require another sign-in after process loss. After a force stop open Inner again. For testing, verify the ongoing notification, lock the device and send a message and call from a second account. Repeat after updating in place, rebooting and unlocking once. Check that opting out or signing out prevents restoration. Power saving and network loss may delay alerts.

In Open messenger, use the attachment or profile picture control to take a photo or choose a file. The system camera receives access only to the temporary photo. Calls and recordings ask for camera and/or microphone permission for the selected HTTPS origin. Grants are reused only within the current messenger view while Android permission remains active. After the initial prompts, hold the record button again to see the live circular video preview on updated servers. Android also needs MODIFY_AUDIO_SETTINGS for WebRTC communication audio. The app handles overlapping capture prompts in sequence. Remote playback and the muted camera preview can start after permission prompts without another playback tap. Verify both a voice and video call in both directions, then record and send a five-second voice note and video note and play each on the receiving device. Test QR scanning, a voice note, an incoming video call and camera capture separately, including denied permission and cancellation.

## Build

Open the repository root in Android Studio and sync Gradle. Use JDK 17 and Android SDK Platform 35. To build a debug APK on Windows, run `gradlew.bat assembleDebug`. On Linux or macOS, run `./gradlew assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`.

### Password recovery (2026.12.7)

Enter your HTTPS server and tap **Forgot password?**. Server 2026.12.5 or later presents recovery inside the app. Request an email link or SMS code, or paste the administrator link for this server. After saving, check that the native sign-in form shows the recovered username, a confirmation and a blank password field. Back cancels the flow. Test with both an expired code and a fresh link. No recovery token is passed to the native activity.

### Signing GitHub APKs on the maintainer's Windows machine

Only sign a reviewed commit from this repository. Compare the Actions run head SHA with the local commit before downloading the unsigned artifact. Keep signing independent of CI. Use Docker Desktop with Linux containers and PowerShell 7. Build the signing tools once from the repository root:

```powershell
docker build -t ic-android-signer:local -f tools/Signer.Dockerfile tools
./tools/Sign-Apk.ps1 -UnsignedApk ./app-release-unsigned.apk -OutputApk ./InnerCircle-Android-release.apk
```

The offline signer expects a PKCS#12 file named inner-circle.p12 (alias inner-circle) and a Windows DPAPI-protected SecureString exported as password.xml under %LOCALAPPDATA%/InnerCircle/AndroidSigning. It never generates a replacement key. Back up the encrypted keystore offline and keep its password separately in a password manager. The XML alone cannot restore access on another Windows account. On a replacement host, restore the original keystore, then use Read-Host -AsSecureString piped to Export-Clixml to provision password.xml under the new account.

Pinned SHA-256 certificate fingerprint: `4d292423c1849fc40ce73fa02b1dab5922d5f573f8cb7c59aa99a4c8cc85c9ba`. Compare it with the previous signed release before distribution. The APK file hash changes on each update. Verify the package, increasing versionCode, signature, and a real upgrade over the last signed APK with a test chat. Confirm that old messages remain readable and linked devices are unchanged. Never publish an APK if any check fails.

### Local signing of the Firebase build

On trusted pushes to codex/incoming-calls, set the Actions variable ANDROID_TRANSFER_CERT to the public PEM certificate of the signing workstation (a separate transfer key). The configured unsigned APK is exported for one day as inner-circle-android-configured. Decrypt inner-release.cms locally with openssl cms -decrypt -binary -inform DER -in inner-release.cms -recip transfer.crt -inkey transfer.key -out unsigned.apk. Compare SHA-256 with the encryption step before running tools/Sign-Apk.ps1. Keep both private keys outside Git and Actions. The ordinary unsigned artifact excludes Firebase configuration.

## Входящий голосовой звонок

После ответа проверьте на заблокированном телефоне выключение и включение микрофона у собеседника, выбор телефона, громкой связи и Bluetooth, отключение гарнитуры и завершение. Переписка остаётся скрытой. Для управления нужен веб-клиент с командой media. На старом сервере остаётся завершение вызова.

### Чаты во время разговора

После соединения нажмите «К чатам» на панели вызова или «Личные чаты» на отдельном экране входящего звонка. Если телефон заблокирован, пройдите системную разблокировку. Отмена оставляет звонок на защищённом экране. В открытом чате отправьте сообщение и выберите файл через системное окно. На отдельном экране входящего звонка доступен выбор готового файла без запуска второй камеры. Для возврата нажмите «К звонку» над чатом. Проверьте также смену чата, сохранение микрофона и завершение звонка во время отправки. Нужен веб-клиент с командами minimize и switchScreen.

## Видео поверх других приложений

Разрешите для Inner Circle режим «Картинка в картинке» в системных настройках. Проверьте входящий и исходящий видеозвонки. Нажмите «Домой» сначала с экрана звонка, затем из переписки. Должно остаться системное окно только с видео собеседника. Переместите окно и вернитесь к звонку. Отдельно проверьте запрет PiP, отмену выбора файла и голосовой вызов без видео. Для проверки отключите камеру собеседника и завершите вызов. Старый кадр не должен оставаться видимым. Для этой функции нужен веб-клиент с поддержкой innerPipFrame.

При включённой двухэтапной проверке после пароля введите код приложения-аутентификатора или одноразовый резервный код. Отмена возвращает к вводу пароля. Данные второго шага не сохраняются на диске.
