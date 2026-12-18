# Nightly Changelog

All preview and beta updates for **Re:anime X Nightly** (`com.obitoabyss.reanimex.nightly`), written simply.

## v1.2.0-nightly.4

### Features
- **Per-Episode Locked Download Snapshots:** Every queued episode now locks its own **Quality**, **Language**, **All Audio / Default Audio**, **Subtitles**, and **Download Method** (`Built-in` vs `Helper`) in `download_queue.json` the moment you tap Download. Queuing Ep 2 at 720p will never overwrite Ep 1's 1080p setting when paused or restarted.
- **50–66% Less Flash Disk Wear:** Encrypted HLS segments (<= 8 MB) are now decrypted and TS-validated **in memory** directly into `.prep`, eliminating intermediate `.dec` and `.align` disk writes on every segment.

### Bug Fixes
- **Fixed Online Video Playback & Watchpage Buffer:** Stopped `HlsPrefetchEngine` from hijacking live `.m3u8` playlists during normal online watching (eliminating `TypeError: Failed to fetch` stalls), restricted `MANIFEST_PARSED` quality pinning strictly to background download WebViews, and capped in-flight buffer awaits to 350ms so WebView's network thread never stalls.
- **Fixed Stable Download Speeds & Head-of-Line Stalls:** Upgraded `EpisodeSpeedMeter` to a smoothed 4-second sliding window (eliminating sawtooth spikes while still decaying cleanly to `0 B/s` when idle) and raised `maxAheadChunks` headroom to 48+ segments so one slow CDN segment no longer freezes all workers.
- **Fixed Progress Bar Jumps & Paused MB Inflation:** Enforced monotonic progress clamping so the bar never snaps backward when a separate audio track registers mid-download, and changed paused cards to report actual media bytes instead of inflating with temp/backup files.
- **Fixed Rapid Pause → Resume Race & Reduced App-Kill Loss:** Serialized resume checkpoint reads behind `trackMutex` so a quick Pause → Resume never reads stale metadata before the prior writer flushes, and tightened checkpoints from every 12 segments to every 5 segments to cut swipe-up kill re-downloads by ~60%.
- **Fixed Batch Re-Enqueue Overrides & Orphaned Backup Cleanup:** Preserved audio/quality overrides in `enqueueAll()`, automatically cleaned up leaked `*.legacy.bak` files after MKV verification and startup cleanup, skipped redundant disk walks for completed episodes, and eliminated duplicate file reads in `saveOfflinePlaylist()`.

## v1.2.0-nightly.3

### Features
- **On-Demand Watchpage Buffer Button:** Added a dedicated **Buffer** button right next to **Download** on watch pages. Watching online now uses zero hidden background prefetching by default—tap **Buffer** whenever you want to preload the current episode ahead for smooth playback, or tap it again to stop immediately.
- **Hard Buffer vs. Download Isolation:** Starting any offline download now immediately cancels and blocks on-demand buffering so the two engines never compete for bandwidth or waste mobile data.

### Bug Fixes
- **Fixed Helper Stalling on Multi-Audio (40–146s Delay):** Stopped the Helper from sequentially probing 8–10 extra servers before resolving the chosen video. It now stops on the first matching-language preferred server and only lazily checks one alternate-language server if the resolved stream doesn't already include multiple audio tracks.
- **Retryable Playlist Fetches & Zero Duplicate Re-Resolves:** Added automatic exponential-backoff retries (up to 3 attempts) to `MediaHttpClient.fetchText()` on transient timeouts and HTTP `429`/`5xx` errors, and moved `EXTENSION_HLS` ownership handoff before playlist fetches so a temporary hiccup never triggers a full duplicate re-resolve.
- **Fixed Case-Sensitive & Concurrent ASS Font Re-Downloads:** Subtitle fonts are now normalized to lowercase on disk with an in-flight download lock (stopping duplicate downloads of `arial.ttf` vs `ARIAL.ttf` and large fallback fonts), and font downloads are skipped completely when **Subtitles** is set to **None**.
- **Blocked Extra Background Media & Font Leaks:** Added `.m4v`, `.m4a`, `.cmfv`, `.cmfa`, `.ttf`, and `.otf` to the background-download WebView zero-byte blocklist so hidden download tabs waste zero extra data.
- **More Accurate Live Download Size & Progress:** Subtracted internal retry overshoot bytes on segment completion so live downloaded bytes never drift upward, and smoothed per-track size/ETA projection to activate after 2 finished segments.

### UI / Polish
- **Simplified Stream Buffer Settings:** Cleaned up **Settings → Player → On-Demand Stream Buffer** by removing the old Manual/Half/Full preload modes, Ahead timers, and Max MB/Days clutter, leaving a clear usage summary and **Clear** button.
- **Direct Watchpage Download Button:** Tapping **Download** on a watch page now opens the Download confirmation modal directly instead of an extra two-option popup.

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
