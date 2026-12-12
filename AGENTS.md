# AGENTS.md — AI & Vibe-Coder Operating Manual for Re:anime X

Read this file **before** modifying any Kotlin, JavaScript, XML, or Gradle code in this repository. It documents the architecture, visual rules, and hard-won workarounds that MUST NOT be broken.

---

## 1. Visual & Code Style Rules
* **Palette:** Dark obsidian (`#08090D` bg, `#11131B` surface, `#171A24` card, `#262B3D` border) with Lime (`#84CC16`), Cyan (`#38BDF8`), and Purple (`#C084FC`) accents.
* **Icons:** Crisp **Lucide** outline SVGs in JS and Material Outlined icons in Compose. **Zero emojis** in UI chrome.
* **Privacy & Security:**
  * `android:allowBackup="false"` must remain disabled.
  * **NEVER** hardcode or bake GitHub tokens or API keys into `BuildConfig` or the APK.
  * `WebView.setWebContentsDebuggingEnabled` must stay gated behind `SitePrefs.usbDebuggingEnabled` (default `false`).

---

## 2. "Do Not Break" Workarounds Registry

Before refactoring any of the patterns below, understand the exact platform quirk it solves:

1. **Mobile ArtPlayer `.art-bottom` Covers the Full Player (`reanimex_player.js`)**
   * *Why:* On mobile `flixcloud.cc`, `.art-bottom` has `x:0, y:0, w:391, h:220` (the entire player height!).
   * *Rule:* NEVER use `.art-bottom` as a touch exclusion zone or height cutoff. Always measure `.art-progress` (`y≈168`) or `.art-controls`, and never skip `.art-control-setting` with `el.closest('.art-bottom')`.
3. **ArtPlayer Native `2x` Stuck-Timer Prevention (`reanimex_player.js`)**
   * *Why:* Letting `touchstart` reach ArtPlayer while stopping `touchend` leaves ArtPlayer's built-in long-press `2x` timer stuck permanently.
   * *Rule:* Always call `stopPropagation()` on `touchstart`/`pointerdown` in the top video zone when custom gestures are active.
4. **First-Tap Bottom Reveal Swallow (`reanimex_player.js`)**
   * *Why:* While `reanimex-silent-hide` is active, bottom controls have `opacity: 0` but remain interactive underneath.
   * *Rule:* On tap 1 while hidden, reveal the UI and swallow `touchstart`/`touchend`/`mousedown`/`mouseup`/`click` via `swallowingRevealTouch` + `revealSwallowClickUntil`; clear immediately on tap 2 so the 2nd tap interacts with zero lag.
5. **Origin-Scoped `ReAnimeXBridge` + Verified `postMessage` (`ReAnimeWebView.kt` & `reanimex_player.js`)**
   * *Why:* `@JavascriptInterface` is exposed to all iframes, while `flixcloud.cc` needs to send HLS segment lists, UI snapshots, and PiP requests.
   * *Rule:* Mutating bridge calls go through `WebViewCompat.addWebMessageListener("ReAnimeXBridge", siteOrigins, ...)`. The player iframe communicates with the top frame via `postMessage`; BOTH sides must strictly verify `ev.source` (mounted `<iframe>` / `window.top`) and `ev.origin` (`https://` / trusted site origin).
6. **True Activity PiP for Soft `.ass` Subtitles (`MainActivity.kt` & `reanimex_player.js`)**
   * *Why:* Browser `video.requestPictureInPicture()` drops `<canvas class="libassjs-canvas">` subtitles.
   * *Rule:* `reanimex_player.js` overrides `HTMLVideoElement.prototype.requestPictureInPicture` (plus `.art-control-pip` clicks) to trigger `MainActivity.enterPictureInPictureMode()`. While in PiP, `.reanimex-in-pip` hides player chrome while leaving `<video>` and `libassjs-canvas` visible, and PiP `RemoteAction`s dispatch `REANIMEX_PIP_TOGGLE_SUBS` / `REANIMEX_PIP_TOGGLE_PLAY`.
7. **Token-Resilient HLS Cache Keys (`HlsPrefetchEngine.kt`)**
   * *Why:* CDN signed URLs rotate tokens across app restarts.
   * *Rule:* Fallback lookup uses `"$episodeKey|$parentDir/$segName"` where `episodeKey` includes `slug:epN:lang:server`. Keep `Range` requests bypassed (`return null`) for fMP4 compatibility, and keep `scheduleIndexSave()` throttled (not cancelled-and-restarted) so sustained prefetches flush `cache_index.json`.
8. **R8 Keep Rules (`app/proguard-rules.pro`)**
   * *Why:* `isMinifyEnabled = true` shrinks the APK from ~11 MB to ~1.8 MB, but R8 will strip `@JavascriptInterface` methods and `androidx.webkit` boundary classes without explicit `-keep` rules.
   * *Rule:* Any new `@JavascriptInterface` class MUST be listed in `app/proguard-rules.pro`.

---

## 3. Pre-Release Verification Checklist

Run these checks before packaging or committing:

```bash
# 1. JavaScript syntax verification
node --check app/src/main/assets/scripts/reanimex_player.js

# 2. XML well-formedness check
python3 -c "import xml.etree.ElementTree as ET, pathlib; [ET.parse(p) for p in pathlib.Path('app/src/main').rglob('*.xml')]; print('XML OK')"

# 3. Release APK build (when JDK 17 + Android SDK available)
./gradlew assembleRelease
```

* Always update `RELEASE_NOTES.md` with **only** the changes for the upcoming release (grouped under `### Features`, `### Bug Fixes`, `### UI / Polish`).
* Always run `git pull` before extracting a new source zip to avoid `version.properties` merge conflicts with GitHub Actions' auto-bump commits.
