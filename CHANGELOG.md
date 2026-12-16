# Changelog

All updates and improvements to **Re:anime X**, written simply.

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
