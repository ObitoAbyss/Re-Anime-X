# Nightly Changelog

All preview and beta updates for **Re:anime X Nightly** (`com.obitoabyss.reanimex.nightly`), written simply.

## v1.2.0-nightly.3

### Features
- **Session-Only Unlimited On-Demand Buffer Button:** Added a dedicated **Buffer** button right next to **Download** on watch pages. Normal online watching uses only a lightweight 30s browser buffer (zero hidden background prefetching). Tap **Buffer** to rapidly preload the **entire remaining episode of any size** using dedicated concurrent video (12) + audio (6) workers into a temporary session cache that auto-wipes on episode switch, app close, or next startup.
- **Hard Buffer vs. Download Isolation:** Starting any offline download immediately cancels and blocks on-demand buffering so the two engines never compete for bandwidth or waste mobile data.
- **Per-Episode Locked Download Snapshots:** Every queued episode locks its own **Quality**, **Language**, **All Audio / Default Audio**, **Subtitles**, and **Download Method** (`Built-in` vs `Helper`) in `download_queue.json` the moment you tap Download.
- **50–66% Less Flash Disk Wear:** Encrypted HLS segments (<= 8 MB) on both main tracks and secondary audio tracks are decrypted and TS-validated in memory before atomic staging, cutting flash writes dramatically.
- **Stronger Built-In Ad Blocker:** Expanded `hosts.txt` to 341 ad, popunder, redirect, and tracker domains, added strict third-party ad URL-path rules, and blocked click-jacked ad redirects from opening Chrome Custom Tabs.

### Bug Fixes
- **Faster Site, Covers & Thumbnails:** Cached normalized active-domain lookup in `AdBlocker`, fast-bypassed site & anime cover/image CDNs in `HlsPrefetchEngine.interceptIfApplicable` (zero SHA-256 hashing on covers), and gated `/watchlist` + `/watch/` DOM patches strictly off `/home`.
- **Faster Cellular Downloads & Buffer Engine:** Added a 60-second in-memory DNS cache and dedicated multi-lane HTTP/1.1 connection pooling for binary media segments (eliminating HTTP/2 single-TCP head-of-line stalls on cellular), raised Buffer Engine concurrency with separate video/audio dispatchers (fixing Audio #1 starvation), skipped session `cache_index.json` disk writes, and wired live Buffer progress ticks.
- **Fixed Slow 2nd Audio Track Downloads (3–5× Faster):** Removed the hardcoded 6-worker cap on secondary audio tracks so they use your configured `Workers` setting (up to 20) with fast in-memory AES-128 decryption.
- **Fixed Online Player Gray Buffered Bar:** Kept ArtPlayer's native gray `.art-progress-loaded` bar accurately synced to `max(browserBuffered, onDemandCached)` in real time without snapping back, and reset cleanly on stop or episode/quality switch.
- **Fixed Atomic `.prep` Staging Race, Segment Timeouts & Background Quality Pinning:** Staged in-memory decrypted segments to `.staging` before atomic rename to `.prep`, raised HLS segment retries from 3 to 5, and held background `LEVEL_LOADED` playlists until `MANIFEST_PARSED` pins `targetLevelIdx`.
- **Fixed Online Playback, Speed Meter & Resume:** Stopped `HlsPrefetchEngine` from hijacking live `.m3u8` playlists during normal online watching, upgraded `EpisodeSpeedMeter` to a smoothed 4-second window, raised `maxAheadChunks` headroom to 48+ segments, enforced monotonic progress clamping, serialized resume checkpoint reads behind `trackMutex`, tightened checkpoints to every 5 segments, and cleaned up Helper multi-audio stalls and duplicate ASS font downloads.

### UI / Polish
- **Circular Progress Ring on Buffer Button:** Added a clean circular SVG progress ring around the ⚡ Buffer icon (keeping the `Buffer` label fixed with zero toolbar shift) that fills live from 0% to 100% and restores cleanly when complete.
- **Simplified Stream Buffer Settings:** Cleaned up **Settings → Player → On-Demand Stream Buffer** by removing unused auto-prefetch toggles and limits.

## v1.2.0-nightly.2

### Features
- **Live HLS File Size Estimate & ETA:** Offline HLS downloads now calculate and display a live estimated total file size and ETA (`downloaded / ~estimated · % · speed · ETA`) using per-track bitrate projection, so audio finishing early never skews the estimate.
- **Parallel Direct-File Downloads:** Direct-file Helper downloads now use parallel byte-range chunking (when the server supports `Accept-Ranges: bytes` and size > 10 MB) for much faster speeds.

### Bug Fixes
- **Stopped Double-Downloading & Background Data Waste:** Background WebViews and Engine 1 FastStream preloading now yield completely whenever Engine 2 is actively downloading any episode, preventing two engines from downloading the same or different episodes at the same time.
- **Stopped Cellular ASS Font Re-Downloads:** Subtitle fonts (like large 17 MB fallback fonts) are now deduplicated on disk so they are never re-downloaded on every watch page load.
- **Fixed Partial Segment Resumes & Retry Drift:** Fixed `liveBytesDownloaded` and `downloadedBytes` freezing on out-of-order segments, under-counting on dual-track resumes, and drifting upward when failed segment attempts are retried. Reused `.prep` files are now properly counted on resume.
- **Fixed Truncated HTTP Responses & Range Probes:** Truncated response streams are now treated as retryable I/O errors, `416` range errors allow an optimistic byte-0 fallback, and `openDirectStream()` now passes `rangeStart`/`rangeEnd` directly instead of stripped `"Range"` headers.
- **Faster, More Reliable Helper Downloads:** Enabled HTTP/2 multiplexing in `MediaHttpClient`, raised the hidden 6-worker cap on local extension proxy HLS streams, and fixed `EXTENSION_DIRECT` vs. `EXTENSION_HLS` ownership misclassification so transient segment timeouts retry in-place instead of re-resolving from scratch.
- **Unified Worker Limits:** Consolidated conflicting worker caps into `DownloadSpeedTier` as the single source of truth across video, primary audio, extra audio, Helper proxy, and direct-file range workers.
- **Offline Player & Logging Stability:** Improved thread-safe concurrent logging, atomic file writes, and offline player/MKV packing stability.

## v1.1.1-nightly.1

### Features
- **Simplified Download Speed Presets:** Replaced technical worker numbers in **Settings → Saved → Download Options** with 5 clear speed presets—**Normal**, **Fast**, **Max**, **Turbo**, and **Turbo Max**—with dedicated video + audio worker budgets and expanded connection limits so every tier genuinely boosts speed.

### Bug Fixes
- **Strict FastStream Buffer vs. Offline Downloader Separation:** Watching episodes online now stays strictly inside the temporary FastStream buffer and never silently writes unpacked `.ts` files into your Offline Downloads folder or hijacks download progress.
- **Accurate Storage Counters:** Fixed **Stream Cache** double-counting your entire Offline Library in both the Player and Saved tabs.
- **Fixed FastStream Preload & Workers:** Removed the hidden 12-segment cap so **Manual**, **Half Ep**, and **Full Ep** preload modes work as selected (respecting your **Max MB** limit), and upgraded the FastStream buffer to actually run all **6 workers**.
- **Accurate Live Download Speeds:** Fixed parallel video and audio downloads overwriting each other's speed indicator and fixed direct downloads showing stale averages. The Downloads queue and notification now show the true combined live download speed and decay smoothly to zero if your connection drops.
- **Share Debug Log `.txt` Fix:** Fixed the "Failed to find configured root" error when sharing debug logs from **Settings → Diagnostics & Logs**.
