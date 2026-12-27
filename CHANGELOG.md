# Changelog

All updates and improvements to **Re:anime X**, written simply.

## v1.2.1

### Security
- **Cryptographic Extension Integrity Verification:** Re:anime X now verifies every Helper (Aniyomi extension) APK before installation and again right before class loading using Android's APK Signature Scheme v2/v3 certificate verification (`GET_SIGNING_CERTIFICATES` on Android 9+, with an exact full-file SHA-256 fallback on Android < 9), package-name allowlisting, read-only locking prior to verification, HTTPS-only extension downloads, and strict `AnimeSource`/`AnimeSourceFactory` entry-class validation. Unsigned, tampered, or unapproved APKs are blocked while official Yuzono helper updates continue working seamlessly. *(Reported by @alaughingpillow)*

### Bug Fixes
- **Built-in Quality-Unavailable Picker Parity:** When the Built-in downloader (including automatic fallback after Helper timeouts) encounters an episode that doesn't offer your requested resolution (such as `360p`), it now pauses and opens the **Quality-Unavailable** picker instead of silently downloading a different resolution—including on single-level streams. Also removed the 8-second wrong-level race fallback and fixed per-episode quality override forwarding on Direct → HLS handoffs.
- **Prevented `HTTP 429` Rate-Limit Bursts on High Speed Tiers:** Video and primary audio tracks now share a single episode-wide worker cap matching your selected speed preset (max 20 concurrent requests on Turbo Max instead of 36), and all workers targeting a rate-limited CDN host now pause together during `HTTP 429` cooldown windows with extra retry headroom instead of burning out retries.

## v1.2.0

### Features
- **Session-Only Unlimited Buffer Button:** Added a dedicated **Buffer** button right next to **Download** on watch pages. Normal streaming keeps a lightweight 30-second browser buffer with zero background prefetching; tapping **Buffer** preloads the entire remaining episode into temporary cache (auto-cleared on episode switch, exit, or next launch).
- **5-Tier Download Speed Presets:** Replaced raw worker numbers in **Settings → Saved → Download Options** with 5 clear presets—**Normal**, **Fast**, **Max**, **Turbo**, and **Turbo Max**—with balanced video and audio worker budgets (`4/6/8/12/16` audio workers) so every tier genuinely boosts speed.
- **Live HLS File Size Estimate & ETA:** Offline downloads now show a live estimated total file size, combined live speed, and ETA (`downloaded / ~estimated · % · speed · ETA`).
- **Per-Episode Locked Download Settings & Buffer Isolation:** Each queued episode locks its own Quality, Language, Audio Tracks, Subtitles, and Download Method (`Built-in` vs `Helper`) the moment you tap Download, and starting any offline download immediately stops buffering so they never compete for bandwidth.
- **50–66% Less Flash Storage Wear:** Encrypted HLS video and audio segments are decrypted and verified in memory before atomic staging, cutting disk writes dramatically.
- **Stronger Built-In Ad & Redirect Blocker:** Expanded ad/tracker blocklists to 341 domains, tightened third-party ad URL rules, and blocked click-jacked player redirects from opening external browser tabs.

### Bug Fixes
- **Helper (Extension) Full-Speed Parity & Reliability:** Lifted hidden networking and local-proxy caps (upgraded to a 32-connection-per-host pool) so Helper matches Built-in speeds across all 5 speed tiers. Fixed hoster language/server matching, exact-slug search false ambiguity, Hard Sub exclusion, 15-second true wall-clock hoster timeouts, HLS-first probing for `<1080p` downloads with automatic Built-in fallback on timeout, early fallback break, patient `HTTP 429` rate-limit backoff, single-stream direct transfers, and skipped duplicate retries on search/DNS errors.
- **Eliminated Mid-Download Speed Drop & Smooth Multi-Audio Progress:** Scaled primary audio workers so downloads keep full speed after video finishes instead of dropping around ~59%, lifted the 6-worker cap on 2nd audio tracks, and added smooth live progress updates while secondary audio downloads.
- **Low-End Performance & Anti-Lag Fixes:** Cached episode metadata per URL to eliminate repeated full-page reflows, moved Discord RPC listeners out of the root UI tree, added a fast scroll guard on the bottom navigation bar, skipped unnecessary background download UI pushes, bypassed image/cover interception, gated heavy DOM patches off `/home`, and tuned WebView glass blur for smoother frame rates on budget GPUs.
- **Online Player Grey Buffered Bar & Seek Fix:** Kept the grey buffered progress bar accurately synced to full-episode disk buffer progress without snapping back to 30 seconds, and stopped seeking from re-triggering Buffer or resetting the progress ring.
- **Downloads, Storage, Resume & Cellular Stability:** Stopped background WebViews and FastStream from double-downloading or wasting data, deduplicated ASS subtitle fonts on disk, fixed Stream Cache double-counting the Offline Library, fixed episodes that are already packed as MKV getting stuck on "Connecting…" when resumed, added a 60-second DNS cache and multi-lane HTTP/1.1 pooling for cellular stability, tightened resume checkpoints, and fixed sharing Debug Log `.txt` files.

### UI / Polish
- **Quality-Unavailable Glass Bottom Sheet:** Added a slide-up glass bottom sheet (matching the Settings sheet in both Blur ON and Blur OFF modes, with spring slide-up and swipe-down dismiss, clean 2-column quality tiles, and an optional batch auto-pick toggle) when an episode doesn't offer your requested resolution.
- **Circular Buffer Progress Ring:** Added a fixed-width circular SVG progress ring around the ⚡ Buffer button so the toolbar never shifts while buffering.
- **Collapsed Downloaded Anime Groups & Cleaner Settings:** Anime groups in the Downloads tab now start collapsed by default, and unused auto-prefetch toggles were removed from **Settings → Player → On-Demand Stream Buffer**.

## v1.1.0

### Features
- **Re:anime X Nightly Edition:** You can now install **Re:anime X Nightly** side-by-side with Stable (different icon and separate updates) to test upcoming features without risking your main app. Quick download links for both editions are now in **Settings → Updates**.
- **Upgraded App Lock & Privacy:** Added a dedicated **App Lock & Privacy** menu where you can choose a **Digits PIN** (opens the number pad), a full **Password**, or **Fingerprint / Face Unlock**, set an auto-lock timer, and enable a true **Pitch-Black Recents Screen** to hide your app preview in the Android app switcher.
- **Live Glass Blur:** Settings, Discord RPC settings, popups, and the floating Edge Pill now feature smooth, real-time glass blur on Android 12+ (with a clean dark fallback on older phones or Battery Saver).
- **Updated Default Mirrors (`/home` & `reanime.wtf`):** Preset domains now open straight to `/home` (`reanime.cz/home`, `reanime.to/home`, and the newly added `reanime.wtf/home`) with full ad-blocker support.

### Bug Fixes
- **Bottom Navigation Bar Overlap:** Fixed the bottom site menu sitting behind Android's 3-button or gesture navigation bar so every button is easy to tap, while keeping fullscreen video and PiP edge-to-edge.
- **Faster, More Reliable Downloads:** Improved download speeds, live speed tracking, multi-audio track saving, and MKV video packing so offline episodes finish cleanly without errors.
- **Discord Rich Presence:** Fixed custom buttons when links were blank and fixed the live preview so it accurately shows what you're currently watching or browsing.
- **Smoother Navigation & Popups:** Fixed overlapping screens so App Lock, Update alerts, and Discord login always appear cleanly on top.

### UI / Polish
- **Crisp New Vector Icons:** Upgraded both Stable and Nightly app icons to sharp, scalable vector icons.
- **Refined Sheets & Edge Pill:** Made Settings tabs full edge-to-edge width and smoothed out the floating Edge Pill animation.

## v1.0.3

### Features
- **Smarter Discord Privacy Lists:** Search anime directly inside the **Exclude List** and **Allow List** with cover art, release year, and episode info, then add or remove shows in one tap.
- **Faster Batch Download Picker:** Hold `-` or `+` to scroll through episode numbers quickly, or tap the number directly to type a custom episode range.

### Bug Fixes
- **Auto Picture-in-Picture:** Fixed Auto-PiP stopping after you expanded the floating video and minimized the app a second time.
- **Better Discord Title Matching:** Exclude and Allow lists now match shows reliably even across English, Japanese/Romaji, or shortened titles.
- **No More Keyboard Overlap:** Fixed the on-screen keyboard covering inputs across Discord settings, Discord login, Offline episode search, App Lock, and Batch Downloads.

### UI / Polish
- **Cleaner Settings & Diagnostics:** Replaced the old developer menu with a simple **Diagnostics & Logs** page for easy bug reports, removed unused clutter, and tucked hidden Developer Options behind a 7-tap unlock on **App Version** in **About**.

## v1.0.2

### Bug Fixes
- **Picture-in-Picture Video Freeze:** Fixed an issue on Android 12–16 where entering Picture-in-Picture could freeze on the website header instead of immediately showing the playing video.

## v1.0.1

### Bug Fixes
- **Clean Picture-in-Picture Video:** Fixed Auto-PiP on Android 12–16 showing the site header above the video instead of filling the floating window with only the video, and restored your scroll position when returning to the app.

### UI / Polish
- **Crash Reporting:** Added better startup crash details to the Debug Log so unexpected system closes are easier to report and fix.

## v1.0.0 — Initial Public Release

### Features
- **Built for Re:ANIME on Android:** Smooth browsing and playback with built-in ad & popup blocking, custom mirror domain support, and one-tap multi-account switching.
- **Offline Downloads & Built-in Player:** Download full episodes with multiple audio tracks, styled subtitles, custom fonts, and intro/outro skip markers—export them as `.mkv` files or watch in the built-in offline player while still syncing watch progress and XP when online.
- **Smoother Streaming & True PiP:** FastStream preloading for fewer stalls, floating Picture-in-Picture that keeps styled subtitles visible, Discord Rich Presence, optional Aniyomi extension support, and built-in app updates.

### Bug Fixes
- **Auto Intro/Outro Detection:** Captures skip timestamps automatically from the site with AniSkip/IntroDB fallback, alongside more reliable download resuming and multi-audio saving.

### UI / Polish
- **Obsidian & Lime Theme:** Clean dark glass UI with a 3-tab Settings menu (**Player**, **Saved**, **App**).
