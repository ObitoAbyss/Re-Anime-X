# Re:anime X v1.0.4

### Features
- **Slim Collapsible Edge Settings Handle**: Replaced the permanently expanded floating settings tab with a sleek edge-line handle that smoothly expands into a frosted Settings button on tap and auto-collapses after 3 seconds.

### Bug Fixes
- **Extension HLS Download Stability**: Skipped loopback proxy fallback on local extension `/_kp/` proxy URLs (fixing `Blocked private/internal resolved IP for localhost: 127.0.0.1`), capped concurrent workers per extension-proxied track to prevent upstream `HTTP 502` floods, raised NanoHTTPD socket timeout to 25s, added a per-segment 25s `callTimeout` without affecting `EXT_DIRECT` downloads, and added a 2s stale-speed decay so stalled segments no longer freeze the speed readout.
- **Instant Prefetch Cancellation on Rapid Watch-Page Switching**: Converted WebView HLS prefetch downloads to true cancellable coroutines and hooked foreground navigation changes so switching watch pages rapidly cancels stale prefetches immediately instead of slowing down the active player.
- **CDN Rotation & Secondary Audio Cache Integrity**: Preserved valid segment caches across CDN token rotations, invalidated stale secondary-audio temp files when playlists change, hardened secondary audio downloads with bounded retries and strict 100% completion, and removed cross-track AES-128 key fallback.
- **Direct Download Resume Validation**: Migrated direct downloads to `MediaHttpClient.openDirectStream()` with strict HTTP 206 `Content-Range` validation.
- **MKV Packing & Memory Safety**: Parsed exact H.264 SPS video dimensions instead of hardcoding 1080p and streamed embedded ASS fonts in 64 KB chunks with bounded size caps.
- **Startup & Lifecycle Safety**: Guarded `onResume()` extension scans against concurrent overlaps and removed ad-hoc single-thread executors in `ReAnimeWebView`.
- **Release Signing Guard**: Hardened GitHub Actions release builds to fail fast if any required keystore secret is missing.

### UI / Polish
- **Real Frosted Glass Blur Across All Popups & Settings Handle**: Replaced opaque/unblurred dialogs with a shared full-window `ReGlassDialog` using pixel-aligned `PixelCopy` backdrop blur across all 9 confirmation, account, helper, offline, and DevTools popups, plus one-shot `PixelCopy` blur on the expanded Settings handle so blur renders reliably on both Xiaomi and Pixel devices.
