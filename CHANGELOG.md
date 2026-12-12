# Changelog

All notable changes to **Re:anime X** are documented in this file.

## [1.0.0] - Initial Public Release

### Features
- Initial public release of **Re:anime X**, a native Android companion app for Re:ANIME built with Kotlin, Jetpack Compose, and libmpv.
- Full offline episode downloads with multi-audio MKV packing, ASS/SRT/VTT subtitles, embedded custom fonts, intro/outro chapters, and an offline player with 15s watch progress XP sync.
- FastStream HLS prefetch cache, true Activity Picture-in-Picture with soft `.ass` subtitles, native ad blocker, Discord Rich Presence, multi-account quick switching, and optional Aniyomi extension resolver.
- Rename-proof in-app GitHub Releases updater powered by GitHub's permanent repository ID.

### Bug Fixes
- Expanded built-in player sniffer to capture site-provided intro/outro timestamps (`timestamps`, `skipTimes`, `chapters`, `highlights`, `op`/`ed`) directly, with atomic merge-on-write persistence and independent intro/outro AniSkip/IntroDB fallback.
- Hardened HLS download resume, multi-audio track verification, and Auto-PiP exit handling.

### UI / Polish
- Material 3 Obsidian & Lime glassmorphism UI with Android 12+ live GPU blur and 3-tab Settings sheet (`Player`, `Saved`, `App`).
