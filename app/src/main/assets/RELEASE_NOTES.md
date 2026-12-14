# Re:anime X v1.0.4

### Features
- Added a dedicated App Lock & Privacy sub-page with Digits, Password, and Biometric modes, mode-matched keyboards, and a pitch-black lock screen with an Unlock button.
- **Slim Collapsible Edge Settings Handle with Live Blur**: Replaced the permanently expanded floating settings tab with a 16dp edge-line handle using a translucent Android 12+ SurfaceFlinger live-blur window (`Theme_Translucent_NoTitleBar` + `PixelFormat.TRANSLUCENT`), system Back-gesture exclusion, locked 120 FPS native dragging, 48dp tap-to-expand, and 3-second auto-collapse.

### Bug Fixes
- Fixed Discord RPC button swapping dropping auto-linked watch URLs when toggled, and updated the Discord RPC live preview to show real browsing/idle states instead of a demo card.
- **Download Speed & Stability Overhaul**: Switched HLS segment downloads to HTTP/1.1 keep-alive connections (eliminating Cloudflare HTTP/2 `stream was reset: CANCEL` bursts and cross-stream packet-loss stalls), raised per-segment `callTimeoutMs` to 90s without affecting `EXT_DIRECT`, added live 64 KB byte-level speed tracking with a 6-second real-stall threshold (eliminating `"Downloading video…"` flicker), and tuned worker caps (8 per direct track, 6 per `/_kp/` extension track).
- **Extension HLS Localhost Proxy Fix**: Skipped loopback proxy fallback on local extension `/_kp/` proxy URLs (fixing `Blocked private/internal resolved IP for localhost: 127.0.0.1`) and raised NanoHTTPD socket timeout to 25s.
- **Instant Prefetch Cancellation on Rapid Watch-Page Switching**: Converted WebView HLS prefetch downloads to true cancellable coroutines and hooked foreground navigation changes so switching watch pages rapidly cancels stale prefetches immediately.
- **CDN Rotation & Secondary Audio Cache Integrity**: Preserved valid segment caches across CDN token rotations, invalidated stale secondary-audio temp files when playlists change, hardened secondary audio downloads with bounded retries and strict 100% completion, and removed cross-track AES-128 key fallback.
- **Direct Download Resume Validation**: Migrated direct downloads to `MediaHttpClient.openDirectStream()` with strict HTTP 206 `Content-Range` validation.
- **MKV Packing & Memory Safety**: Parsed exact H.264 SPS video dimensions instead of hardcoding 1080p and streamed embedded ASS fonts in 64 KB chunks with bounded size caps.
- **Startup & Lifecycle Safety**: Guarded `onResume()` extension scans against concurrent overlaps, removed ad-hoc single-thread executors in `ReAnimeWebView`, and hardened GitHub Actions release builds to fail fast on missing keystore secrets.

### UI / Polish
- Upgraded Settings Sheet, Discord RPC Settings, and all modal popups to Android 12+ live hardware blur (with automatic PixelCopy fallback), smoothed the edge pill expand animation, and aligned Settings Sheet tabs to swipe cleanly edge-to-edge.
- **Real Frosted Glass Blur Across All Popups**: Replaced opaque/unblurred dialogs with a shared full-window `ReGlassDialog` using pixel-aligned `PixelCopy` backdrop blur across all 9 confirmation, account, helper, offline, and DevTools popups.
