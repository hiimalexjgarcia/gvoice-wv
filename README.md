<img src="assets/icon.svg" width="64" height="64" alt="GVoice WV icon">

# GVoice WV

Native Android wrapper around [Google Voice](https://voice.google.com) (`https://voice.google.com`) built with Kotlin, Jetpack Compose, and AndroidX WebKit.

GVoice WV keeps your Google Account session persistent in Android System WebView, adapts the web interface cleanly for phones, bridges Google Voice web notifications to native Android notification channels, and routes calls and messages from system intents. Multiple Google Voice accounts can stay signed in and connected at the same time, each in its own isolated WebView profile.

## Features

- **Persistent Google Sign-In:** Configured in [`SystemWebViewEngine`](app/src/main/kotlin/app/gvoicewv/web/GVoiceWebViewFactory.kt) with `CookieManager` persistence, `WebSettingsCompat.setWebAuthenticationSupport`, and Safe Browsing.
- **Native Android Notifications:** Bridges Google Voice web notifications over an origin-locked `WebMessageListener` (`GVoiceNativeBridge`) in [`notification_polyfill.js`](app/src/main/assets/web/notification_polyfill.js) and [`NotificationHelper`](app/src/main/kotlin/app/gvoicewv/notification/NotificationHelper.kt) into four dedicated Android channels (**Messages**, **Voicemail**, **Calls**, and **Incoming calls**). Incoming and ongoing call alerts use `NotificationCompat.CallStyle` with caller `Person` metadata, ring/vibrate (`gv_incoming_call`), lock-screen wake/full-screen intent, native **Answer** / **Decline** / **Hang up** chips (backed by [`IncomingCallActionReceiver`](app/src/main/kotlin/app/gvoicewv/call/IncomingCallActionReceiver.kt)), and background focus/blur sync so Google Voice reliably fires incoming call notifications when minimized. Notifications from each account are grouped and sub-labelled with the account name, and tapping one switches to that account before opening the message.
- **Multiple Google Voice Accounts:** Each account runs in its own isolated AndroidX WebKit [`Profile`](app/src/main/kotlin/app/gvoicewv/web/AccountSessionManager.kt) (separate cookie jar + storage), so several accounts stay signed in and connected simultaneously. Accounts are stored in a DataStore-backed [`AccountRegistry`](app/src/main/kotlin/app/gvoicewv/account/AccountRegistry.kt) and switched instantly from the options sheet with no reload. While minimized, every account's WebView is kept warm in its own background overlay window so all accounts keep receiving notifications and calls. Only one call is active at a time: an incoming call on a different account while one is busy is auto-declined ([`CallBusyPolicy`](app/src/main/kotlin/app/gvoicewv/call/CallBusyPolicy.kt)), and Answer / Decline / Hang up route to the owning account. Removing an account deletes its isolated profile.
- **WebRTC Calling, Audio Routing & Call Service:** [`WebPermissionPolicy`](app/src/main/kotlin/app/gvoicewv/web/WebPermissionPolicy.kt) and [`GVoiceChromeClient`](app/src/main/kotlin/app/gvoicewv/web/GVoiceChromeClient.kt) restrict `RESOURCE_AUDIO_CAPTURE` strictly to `https://voice.google.com` after runtime `RECORD_AUDIO` / `BLUETOOTH_CONNECT` grants, while syncing Android's `RECORD_AUDIO` state into `navigator.permissions` (`microphone`) and unlocking Google Voice's web calling/VoIP UI in WebView without UA spoofing. Coordinated by [`CallSessionCoordinator`](app/src/main/kotlin/app/gvoicewv/call/CallSessionCoordinator.kt), active calls detected by [`call_lifecycle_bridge.js`](app/src/main/assets/web/call_lifecycle_bridge.js) switch audio to `MODE_IN_COMMUNICATION` via [`CallAudioRouter`](app/src/main/kotlin/app/gvoicewv/call/CallAudioRouter.kt) (prioritizing Bluetooth/wired headset/earpiece over speakerphone with a proximity screen-off wake lock), display an in-app `ActiveCallAudioBar`, and run [`CallForegroundService`](app/src/main/kotlin/app/gvoicewv/call/CallForegroundService.kt) (`microphone|mediaPlayback`) with Speaker / End Call controls when minimized or locked.
- **Optional Background Keep-Alive:** [`KeepAliveService`](app/src/main/kotlin/app/gvoicewv/notification/KeepAliveService.kt) runs a low-priority foreground service (`remoteMessaging` on Android 14+) with a **Turn off** notification action so active web sessions stay connected for incoming messages and calls while minimized, backed by [`WebEngineHost`](app/src/main/kotlin/app/gvoicewv/web/WebEngineHost.kt).
- **Mobile & Desktop Layout Modes:** Origin-scoped CSS/JS ([`mobile_layout.css`](app/src/main/assets/web/mobile_layout.css) + [`mobile_layout.js`](app/src/main/assets/web/mobile_layout.js)) provides responsive viewport sizing, hides the idle call sidebar across mobile routes while promoting active and incoming call UI to a full-screen layout, and collapses the thread list into single-pane drill-down when opening conversations—switchable anytime between **Mobile** and **Desktop**.
- **Live Theme Synchronization:** Switching **System**, **Light**, or **Dark** in the options sheet updates the Material 3 shell, WebView darkening (`ALGORITHMIC_DARKENING` / `FORCE_DARK`), Google Voice theme state (`prefers-color-scheme`, `localStorage`, `.gvDarkMode`), and OneGoogleBar dynamically without reloading the page.
- **Google Voice UI Refinements:** [`voice_ui_fixes.css`](app/src/main/assets/web/voice_ui_fixes.css) and [`voice_ui_fixes.js`](app/src/main/assets/web/voice_ui_fixes.js) hide the OneGoogleBar 9-dot Google apps launcher in this dedicated app and prevent sticky grey focus/hover highlights on the **Calls** navigation drawer item.
- **MMS Attachments & Voicemail Downloads:** [`GVoiceChromeClient`](app/src/main/kotlin/app/gvoicewv/web/GVoiceChromeClient.kt) and [`FileChooserResolver`](app/src/main/kotlin/app/gvoicewv/web/FileChooserResolver.kt) back `<input type="file">` pickers with Android Photo Picker and document content pickers without storage permissions, while [`MediaDownloadManager`](app/src/main/kotlin/app/gvoicewv/download/MediaDownloadManager.kt) + [`blob_download_helper.js`](app/src/main/assets/web/blob_download_helper.js) save authenticated `https:` downloads via `DownloadManager` and `blob:` / `data:` exports directly to `MediaStore.Downloads` with a Share sheet snackbar action.
- **Android System Integration:** Handles `tel:`, `sms:` / `smsto:`, `text/plain` Share intents, and static launcher shortcuts (**Calls**, **Messages**, **Voicemail** via [`shortcuts.xml`](app/src/main/res/xml/shortcuts.xml)) through [`IntentRouter`](app/src/main/kotlin/app/gvoicewv/intent/IntentRouter.kt), enables Android 14+ predictive back navigation, opens outbound third-party links in Chrome Custom Tabs, monitors connectivity via [`ConnectivityMonitor`](app/src/main/kotlin/app/gvoicewv/network/ConnectivityMonitor.kt) for offline status and auto-retry, and offers a draggable, IME-aware options trigger with Quick Jump chips (**Calls**, **Messages**, **Voicemail**, **Voice Settings**).

## Security & Origin Isolation

- **Strict URL Classification:** [`OriginPolicy`](app/src/main/kotlin/app/gvoicewv/web/OriginPolicy.kt) keeps `voice.google.com` and required Google sign-in/auth endpoints inside the embedded WebView (`www.google.com` restricted to `/recaptcha`, `/accounts`, `/signin`), routes third-party links to Chrome Custom Tabs, delegates `tel:` / `sms:` / `mailto:` / `geo:` schemes to Android system handlers, and blocks `javascript:`, `file:`, `content:`, `intent:`, `data:`, `about:`, `market:`, and cleartext Google URLs.
- **Safe Redirect Unwrapping:** Outbound `www.google.com/url?q=...` wrappers are decoded and re-validated against `OriginPolicy` before opening externally.
- **HTTPS-Only & Backup Exclusion:** [`network_security_config.xml`](app/src/main/res/xml/network_security_config.xml) disables cleartext traffic (`cleartextTrafficPermitted="false"`), and `android:allowBackup="false"` paired with [`data_extraction_rules.xml`](app/src/main/res/xml/data_extraction_rules.xml) excludes session cookies and local data from cloud backups and device transfers.
- **Origin-Locked Bridges & No UA Spoofing:** All `DOCUMENT_START_SCRIPT` and `WebMessageListener` registrations are restricted to `https://voice.google.com`, and no custom or spoofed User-Agent header is sent.

## Notifications & Calling Setup

1. Grant notification and microphone permissions when prompted (or use the draggable options button `⋮`/sliders and tap **Allow notifications**).
2. Inside Google Voice, open **Settings → Web notifications** to enable notifications, and under **Settings → Calls → My devices** ensure **Web** is enabled for browser VoIP calling.
3. *(Optional)* Keep **Background notifications** enabled in the GVoice WV options sheet and tap **Unrestricted battery recommended** if shown so Android does not pause incoming message and call delivery when minimized.

## Requirements & Building

- **Android OS:** Android 10+ (`minSdk = 29`, `targetSdk = 35`)
- **JDK:** Java 21 (configured via [`gradle/gradle-daemon-jvm.properties`](gradle/gradle-daemon-jvm.properties))
- **Android SDK:** Platform 35 (`compileSdk = 35`); set `ANDROID_HOME` or add `sdk.dir=/path/to/Android/Sdk` in `local.properties`

Run unit tests, Android Lint, instrumented tests, and APK builds:

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew lintRelease
./gradlew assembleDebug
./gradlew assembleRelease
./gradlew connectedDebugAndroidTest
```

Outputs:

```text
app/build/outputs/apk/debug/app-debug.apk
app/build/outputs/apk/release/app-release-unsigned.apk   # or app-release.apk when signed
app/build/outputs/mapping/release/mapping.txt
```

Release builds enable R8 code minification (`isMinifyEnabled = true`) and resource shrinking (`isShrinkResources = true`) using [`proguard-rules.pro`](app/proguard-rules.pro). To sign release builds automatically, set `GVOICE_RELEASE_STORE_FILE`, `GVOICE_RELEASE_STORE_PASSWORD`, `GVOICE_RELEASE_KEY_ALIAS`, and `GVOICE_RELEASE_KEY_PASSWORD` in your environment.

## Project Structure

```text
app/
  proguard-rules.pro             # R8 keep/line-number rules for release builds
  src/main/
    assets/web/
      blob_download_helper.js    # Origin-scoped blob: download & chunked bridge helper
      call_lifecycle_bridge.js   # Origin-scoped WebRTC/incoming-call lifecycle & action bridge
      mobile_layout.css          # Responsive rules, single-pane drill-down & full-screen call overlay
      mobile_layout.js           # Viewport meta, route tracking & idle/active call sidebar helpers
      notification_polyfill.js   # Origin-scoped Notification, mic/focus sync & ClientFlags bridge
      voice_ui_fixes.css         # Sticky nav highlight suppression, canvas theme, 9-dot hide
      voice_ui_fixes.js          # Focus guard, live light/dark sync & OneGoogleBar helpers
    kotlin/app/gvoicewv/
      MainActivity.kt            # Single-activity Compose, Photo Picker & SplashScreen host
      account/
        Account.kt               # Account model & per-account WebKit profile naming
        AccountCodec.kt          # Pure account-list serialization for DataStore
        AccountRegistry.kt       # DataStore-backed account list & active-account selection
      call/
        CallAudioRouter.kt       # MODE_IN_COMMUNICATION audio routing & proximity wake lock
        CallBusyPolicy.kt        # Single-call-at-a-time auto-decline decision
        CallForegroundService.kt # Active-call microphone|mediaPlayback foreground service
        CallModels.kt            # Call audio route policy & call lifecycle bridge parser
        CallSessionCoordinator.kt # Process-scoped coordinator across service, audio & UI
        IncomingCallActionReceiver.kt # Non-exported receiver for background Decline action
      data/AppPreferences.kt     # DataStore-backed LayoutMode, ThemeMode & notification prefs
      download/
        DownloadBridgeModels.kt  # Pure-Kotlin blob bridge parser & filename/MIME resolver
        MediaDownloadManager.kt  # DownloadManager & MediaStore.Downloads writer
      intent/IntentRouter.kt     # tel:, sms:/smsto:, Share & launcher shortcut routing
      network/ConnectivityMonitor.kt  # Default network callback for offline & auto-retry
      notification/
        KeepAliveService.kt      # Optional foreground service for background notifications
        NotificationBridgeModels.kt   # Pure-Kotlin WebMessage JSON parser & classifier
        NotificationHelper.kt    # Notification channels, permission checks & posting
        NotificationTags.kt      # Per-account notification tag namespacing
      ui/GVoiceAppScreen.kt      # Material 3 shell, draggable trigger, options sheet & errors
      web/
        AccountSessionManager.kt # One isolated engine per account & active-session switching
        FileChooserResolver.kt   # Accept-type mapper for Photo Picker vs document chooser
        GVoiceChromeClient.kt    # Progress, file chooser & multi-window popup isolation
        GVoiceWebViewClient.kt   # Navigation enforcement, back-stack tracking & error handling
        GVoiceWebViewFactory.kt  # SystemWebViewEngine & AndroidX WebKit bridge wiring
        OriginPolicy.kt          # URL/scheme origin policy & history filtering
        WebEngine.kt             # WebEngineController interface & UI state model
        WebEngineHost.kt         # Process-scoped WebView host across configuration/keep-alive
        WebPermissionPolicy.kt   # Origin-locked audio capture permission policy
    res/xml/shortcuts.xml        # Static launcher shortcuts (Calls, Messages, Voicemail)
  src/test/kotlin/app/gvoicewv/  # JVM unit tests (routing, calls, permissions, notifications)
  src/androidTest/kotlin/app/gvoicewv/ # Compose UI, DataStore & notification channel tests
```
