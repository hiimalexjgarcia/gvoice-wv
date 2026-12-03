<img src="assets/icon.svg" width="64" height="64" alt="GVoice WV icon">

# GVoice WV

Native Android wrapper around [Google Voice](https://voice.google.com) (`https://voice.google.com`) built with Kotlin, Jetpack Compose, and AndroidX WebKit.

GVoice WV keeps your Google Account session persistent in Android System WebView, adapts the web interface cleanly for phones, bridges Google Voice web notifications to native Android notification channels, and routes calls and messages from system intents.

## Features

- **Persistent Google Sign-In:** Configured in [`SystemWebViewEngine`](app/src/main/kotlin/app/gvoicewv/web/GVoiceWebViewFactory.kt) with `CookieManager` persistence, `WebSettingsCompat.setWebAuthenticationSupport`, and Safe Browsing.
- **Native Android Notifications:** Bridges Google Voice web notifications over an origin-locked `WebMessageListener` (`GVoiceNativeBridge`) in [`notification_polyfill.js`](app/src/main/assets/web/notification_polyfill.js) and [`NotificationHelper`](app/src/main/kotlin/app/gvoicewv/notification/NotificationHelper.kt) into three dedicated Android channels (**Messages**, **Voicemail**, **Calls**) with tap-to-open conversation routing.
- **Optional Background Keep-Alive:** [`KeepAliveService`](app/src/main/kotlin/app/gvoicewv/notification/KeepAliveService.kt) runs a low-priority foreground service (`remoteMessaging` on Android 14+) with a **Turn off** notification action so active web sessions can stay connected for new incoming messages while minimized, backed by [`WebEngineHost`](app/src/main/kotlin/app/gvoicewv/web/WebEngineHost.kt).
- **Mobile & Desktop Layout Modes:** Origin-scoped CSS/JS ([`mobile_layout.css`](app/src/main/assets/web/mobile_layout.css) + [`mobile_layout.js`](app/src/main/assets/web/mobile_layout.js)) provides responsive viewport sizing, hides the idle call sidebar off the Calls route, and collapses the thread list into single-pane drill-down when opening conversations—switchable anytime between **Mobile** and **Desktop**.
- **Live Theme Synchronization:** Switching **System**, **Light**, or **Dark** in the options sheet updates the Material 3 shell, WebView darkening (`ALGORITHMIC_DARKENING` / `FORCE_DARK`), Google Voice theme state (`prefers-color-scheme`, `localStorage`, `.gvDarkMode`), and OneGoogleBar dynamically without reloading the page.
- **Google Voice UI Refinements:** [`voice_ui_fixes.css`](app/src/main/assets/web/voice_ui_fixes.css) and [`voice_ui_fixes.js`](app/src/main/assets/web/voice_ui_fixes.js) hide the OneGoogleBar 9-dot Google apps launcher in this dedicated app and prevent sticky grey focus/hover highlights on the **Calls** navigation drawer item.
- **MMS Attachments & Voicemail Downloads:** [`GVoiceChromeClient`](app/src/main/kotlin/app/gvoicewv/web/GVoiceChromeClient.kt) and [`FileChooserResolver`](app/src/main/kotlin/app/gvoicewv/web/FileChooserResolver.kt) back `<input type="file">` pickers with Android Photo Picker and document content pickers without storage permissions, while [`MediaDownloadManager`](app/src/main/kotlin/app/gvoicewv/download/MediaDownloadManager.kt) + [`blob_download_helper.js`](app/src/main/assets/web/blob_download_helper.js) save authenticated `https:` downloads via `DownloadManager` and `blob:` / `data:` exports directly to `MediaStore.Downloads` with a Share sheet snackbar action.
- **Android System Integration:** Handles `tel:`, `sms:` / `smsto:`, and `text/plain` Share intents via [`IntentRouter`](app/src/main/kotlin/app/gvoicewv/intent/IntentRouter.kt), opens outbound third-party links in Chrome Custom Tabs, monitors connectivity via [`ConnectivityMonitor`](app/src/main/kotlin/app/gvoicewv/network/ConnectivityMonitor.kt) for offline status and auto-retry, and offers a draggable, IME-aware options trigger with Quick Jump chips (**Calls**, **Messages**, **Voicemail**, **Voice Settings**).

## Security & Origin Isolation

- **Strict URL Classification:** [`OriginPolicy`](app/src/main/kotlin/app/gvoicewv/web/OriginPolicy.kt) keeps `voice.google.com` and required Google sign-in/auth endpoints inside the embedded WebView (`www.google.com` restricted to `/recaptcha`, `/accounts`, `/signin`), routes third-party links to Chrome Custom Tabs, delegates `tel:` / `sms:` / `mailto:` / `geo:` schemes to Android system handlers, and blocks `javascript:`, `file:`, `content:`, `intent:`, `data:`, `about:`, `market:`, and cleartext Google URLs.
- **Safe Redirect Unwrapping:** Outbound `www.google.com/url?q=...` wrappers are decoded and re-validated against `OriginPolicy` before opening externally.
- **HTTPS-Only & Backup Exclusion:** [`network_security_config.xml`](app/src/main/res/xml/network_security_config.xml) disables cleartext traffic (`cleartextTrafficPermitted="false"`), and `android:allowBackup="false"` paired with [`data_extraction_rules.xml`](app/src/main/res/xml/data_extraction_rules.xml) excludes session cookies and local data from cloud backups and device transfers.
- **Origin-Locked Bridges & No UA Spoofing:** All `DOCUMENT_START_SCRIPT` and `WebMessageListener` registrations are restricted to `https://voice.google.com`, and no custom or spoofed User-Agent header is sent.

## Notifications Setup

1. Grant notification permission when prompted, or open the draggable options button (`⋮`/sliders) and tap **Allow notifications**.
2. Inside Google Voice, open **Settings → Web notifications** and enable notifications.
3. *(Optional)* Keep **Background notifications** enabled in the GVoice WV options sheet and tap **Unrestricted battery recommended** if shown so Android does not pause background message delivery when minimized.

## Requirements & Building

- **Android OS:** Android 10+ (`minSdk = 29`, `targetSdk = 35`)
- **JDK:** Java 21 (configured via [`gradle/gradle-daemon-jvm.properties`](gradle/gradle-daemon-jvm.properties))
- **Android SDK:** Platform 35 (`compileSdk = 35`); set `ANDROID_HOME` or add `sdk.dir=/path/to/Android/Sdk` in `local.properties`

Run unit tests, Android Lint, and build the debug APK:

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```

Debug APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Project Structure

```text
app/
  src/main/
    assets/web/
      blob_download_helper.js    # Origin-scoped blob: download & chunked bridge helper
      mobile_layout.css          # Mobile-optimized responsive rules & single-pane drill-down
      mobile_layout.js           # Viewport meta, route tracking & idle sidebar helpers
      notification_polyfill.js   # Origin-scoped Notification API & ClientFlags permission bridge
      voice_ui_fixes.css         # Sticky nav highlight suppression, canvas theme, 9-dot hide
      voice_ui_fixes.js          # Focus guard, live light/dark sync & OneGoogleBar helpers
    kotlin/app/gvoicewv/
      MainActivity.kt            # Single-activity Compose, Photo Picker & SplashScreen host
      data/AppPreferences.kt     # DataStore-backed LayoutMode, ThemeMode & notification prefs
      download/
        DownloadBridgeModels.kt  # Pure-Kotlin blob bridge parser & filename/MIME resolver
        MediaDownloadManager.kt  # DownloadManager & MediaStore.Downloads writer
      intent/IntentRouter.kt     # tel:, sms:/smsto:, and ACTION_SEND intent mapping
      network/ConnectivityMonitor.kt  # Default network callback for offline & auto-retry
      notification/
        KeepAliveService.kt      # Optional foreground service for background notifications
        NotificationBridgeModels.kt   # Pure-Kotlin WebMessage JSON parser & classifier
        NotificationHelper.kt    # Notification channels, permission checks & posting
      ui/GVoiceAppScreen.kt      # Material 3 shell, draggable trigger, options sheet & errors
      web/
        FileChooserResolver.kt   # Accept-type mapper for Photo Picker vs document chooser
        GVoiceChromeClient.kt    # Progress, file chooser & multi-window popup isolation
        GVoiceWebViewClient.kt   # Navigation enforcement, back-stack tracking & error handling
        GVoiceWebViewFactory.kt  # SystemWebViewEngine & AndroidX WebKit bridge wiring
        OriginPolicy.kt          # URL/scheme origin policy & history filtering
        WebEngine.kt             # WebEngineController interface & UI state model
        WebEngineHost.kt         # Process-scoped WebView host across configuration/keep-alive
  src/test/kotlin/app/gvoicewv/  # JVM unit tests (routing, origin policy, theme, notifications)
```
