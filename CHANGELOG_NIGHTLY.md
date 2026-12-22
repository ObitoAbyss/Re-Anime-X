# Nightly Changelog

All preview and beta updates for **Re:anime X Nightly** (`com.obitoabyss.reanimex.nightly`), written simply.

## v1.2.0-nightly.3

### Features
- **Session-Only Unlimited Buffer Button:** Added a **Buffer** button next to **Download** on watch pages. Normal streaming keeps a light 30-second browser buffer with zero background prefetching; tapping **Buffer** preloads the entire remaining episode into temporary cache (auto-cleared on episode switch, exit, or next launch).
- **Hard Buffer vs. Download Isolation:** Starting an offline download immediately stops and blocks on-demand buffering so they never compete for bandwidth or mobile data.
- **Per-Episode Locked Download Settings:** Each queued episode locks its own Quality, Language, Audio Tracks, Subtitles, and Download Method (`Built-in` vs `Helper`) the moment you tap Download.
- **50–66% Less Flash Storage Wear:** Encrypted HLS video and audio segments are decrypted and verified in memory before atomic staging, cutting disk writes significantly.
- **Stronger Built-In Ad & Redirect Blocker:** Expanded ad/tracker blocklists to 341 domains, tightened third-party ad URL rules, and blocked click-jacked player redirects from opening external browser tabs.

### Bug Fixes
- **Helper (Extension) Full-Speed Parity & Reliability:** Lifted hidden networking and local-proxy caps (upgraded to a 32-connection-per-host pool) so Helper runs at your full selected Speed Tier (`Normal` through `Turbo Max`) just like Built-in. Fixed hoster language/server matching, exact-slug search false ambiguity, Hard Sub exclusion, 15-second true wall-clock hoster timeouts, HLS-first probing for `<1080p` downloads with automatic Built-in fallback on timeout, early fallback break, patient `HTTP 429` rate-limit backoff, single-stream direct transfers, and skipped duplicate retries on search/DNS errors.
- **Eliminated Mid-Download Speed Drop & Faster Multi-Audio:** Scaled primary audio parallel workers across all 5 speed tiers (`4/6/8/12/16`) so downloads keep full speed after video finishes instead of dropping around ~59%, lifted the 6-worker cap on 2nd audio tracks, and added smooth live progress updates while secondary audio downloads.
- **Low-End Performance & Anti-Lag Fixes:** Cached episode metadata per URL to eliminate repeated full-page reflows, moved Discord RPC listeners out of the root UI tree, added a fast scroll guard on the bottom navigation bar, skipped unnecessary background download UI pushes, bypassed image/cover interception, gated heavy DOM patches off `/home`, and tuned WebView glass blur for smoother frame rates on budget GPUs.
- **Online Player Grey Buffered Bar & Seek Fix:** Kept the grey buffered progress bar accurately synced to full-episode disk buffer progress without snapping back to 30 seconds, and stopped seeking from re-triggering Buffer or resetting the progress ring.
- **Resume, Cellular & Playback Stability:** Fixed episodes that are already packed as MKV getting stuck on "Connecting…" when resumed, added a 60-second DNS cache and multi-lane HTTP/1.1 pooling for cellular stability, fixed atomic `.prep` staging races and segment timeouts, prevented live `.m3u8` hijacking during normal playback, smoothed the live speed meter, and tightened resume checkpoints.

### UI / Polish
- **Quality-Unavailable Glass Bottom Sheet:** Added a slide-up glass bottom sheet (matching the Settings sheet in both Blur ON and Blur OFF modes, with spring slide-up and swipe-down dismiss, clean 2-column quality tiles, and an optional batch auto-pick toggle) when an episode doesn't offer your requested resolution.
- **Circular Buffer Progress Ring:** Added a fixed-width circular SVG progress ring around the ⚡ Buffer button so the toolbar never shifts while buffering.
- **Collapsed Downloaded Anime Groups & Cleaner Settings:** Anime groups in the Downloads tab now start collapsed by default, and unused auto-prefetch toggles were removed from **Settings → Player → On-Demand Stream Buffer**.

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
