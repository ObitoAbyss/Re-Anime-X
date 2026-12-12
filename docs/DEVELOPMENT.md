# Re:anime X — Development & Architecture Guide

This document covers the internal architecture, local/CI build setup, signing, and release workflow for **Re:anime X** (`com.obitoabyss.reanimex`).

## Tech Stack
* **Language / UI:** Kotlin + Jetpack Compose (Material 3, dark obsidian theme)
* **Web Engine:** Android System WebView + `androidx.webkit:webkit:1.12.1` (`DOCUMENT_START_SCRIPT`, `WEB_MESSAGE_LISTENER`, `MULTI_PROFILE`)
* **Min / Target SDK:** API 26 (Android 8.0) / API 35 (Android 15)
* **Release Optimization:** R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) with explicit WebView / `@JavascriptInterface` keep rules in `app/proguard-rules.pro`

## Component Map

| File | Responsibility |
| :--- | :--- |
| `MainActivity.kt` | Compose root, Dynamic RAM-Aware Stacked WebView container (`FrameLayout` stack + `onTrimMemory` eviction), True Activity PiP (`RemoteAction` CC & Play/Pause), floating Settings FAB, Update dialog, lifecycle handoff. |
| `web/ReAnimeWebView.kt` | `ReAnimeWebController`: WebView configuration, `ProfileStore` profile binding, `DOCUMENT_START_SCRIPT` injection, origin-scoped `ReAnimeXBridge` (`WebMessageListener`), `shouldInterceptRequest`, `shouldOverrideUrlLoading`, `onRenderProcessGone` recovery, async `CookieManager.flush()`. |
| `web/HlsPrefetchEngine.kt` | FastStream v2 persistent disk cache (`filesDir/hls_persistent_cache`), 4-worker parallel prefetcher, `lang:server` + `parentDir/segName` token-resilient hits, `Range` bypass, 25 MB streaming cap, throttled `cache_index.json` persistence, pin protection, retention/size sweep. |
| `web/AdBlocker.kt` | Async background-loaded host blocker (`assets/adblock/hosts.txt`) with explicit anime media/CDN allowlist (`anilist.co`, `flixcloud.cc`, `cloudflare.com`, etc.). |
| `data/SitePrefs.kt` | `SharedPreferences` storage for active domain, Multi-Account profiles, FastStream settings, stacked page limit, USB debugging toggle, and optional local-only GitHub update token. |
| `data/AppUpdater.kt` | GitHub Releases checker & APK downloader (supports private repos via optional local token with S3-safe redirect handling, or public unauthenticated repos) + `FileProvider` package installer handoff. |
| `data/DebugLogger.kt` | Single-thread background I/O persistent debug logger (`filesDir/reanimex_debug.log`). |
| `ui/SettingsSheet.kt` | 3-tab Material 3 bottom sheet (`Player`, `Saved`, `App`) + top Multi-Account quick switcher bar. |
| `assets/scripts/reanimex_player.js` | Injected at `document-start`: ArtPlayer UI/gesture engine (`v5` defaults OFF), native PiP hook (`HTMLVideoElement.prototype.requestPictureInPicture`), watch-bar `Load All` & `Pin Cache` slots, collapsible *Watch More Seasons* section, SPA stacked-link bridge, and `window.Hls` prefetcher hook. |

## Building Locally

Requires **JDK 17** and Android SDK 35:

```bash
./gradlew assembleRelease
```

The APK outputs to `app/build/outputs/apk/release/app-release.apk`.

## GitHub Actions CI & Permanent Signing

The release pipeline lives in `.github/workflows/build-apk.yml` (triggered manually via `workflow_dispatch`):

* **Permanent Keystore Secrets (Repository Settings → Secrets → Actions):**
  * `KEYSTORE_BASE64`: Base64-encoded `.jks` keystore
  * `KEYSTORE_PASSWORD`: Keystore password
  * `KEY_ALIAS`: Signing key alias (`reanimex`)
  * `KEY_PASSWORD`: Key password
* **Tag-Aware Versioning:** Reads `version.properties` and existing Git tags so `VERSION_NAME` never collides and `VERSION_CODE` never downgrades.
* **Curated Release Notes:** Bundled `RELEASE_NOTES.md` is used for the GitHub Release body and archived automatically into `CHANGELOG.md`.
