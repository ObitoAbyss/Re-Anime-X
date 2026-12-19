# Nightly Changelog

All preview and beta updates for **Re:anime X Nightly** (`com.obitoabyss.reanimex.nightly`), written simply.

## v1.2.0-nightly.3

### Features
- **On-Demand Watchpage Buffer Button:** Added a dedicated **Buffer** button right next to **Download** on watch pages. Watching online now uses zero hidden background prefetching by default—tap **Buffer** whenever you want to preload the current episode ahead for smooth playback, or tap it again to stop immediately.
- **Hard Buffer vs. Download Isolation:** Starting any offline download immediately cancels and blocks on-demand buffering so the two engines never compete for bandwidth or waste mobile data.
- **Per-Episode Locked Download Snapshots:** Every queued episode locks its own **Quality**, **Language**, **All Audio / Default Audio**, **Subtitles**, and **Download Method** (`Built-in` vs `Helper`) in `download_queue.json` the moment you tap Download. Queuing Ep 2 at 720p will never overwrite Ep 1's 1080p setting when paused or restarted.
- **50–66% Less Flash Disk Wear:** Encrypted HLS segments (<= 8 MB) are decrypted and TS-validated in memory before being atomically staged into `.prep`, eliminating intermediate `.dec` and `.align` flash writes on every segment.

### Bug Fixes
- **Fixed Atomic `.prep` Staging Race:** Staged in-memory decrypted segments to `.staging` before atomic rename to `.prep` so the writer thread can never read a 0-byte segment mid-write (`Empty or missing prepared segment file`).
- **Fixed Background Quality Pinning Race (1080p Dropping to 360p/480p):** Held background `LEVEL_LOADED` video playlists until `MANIFEST_PARSED` pins `targetLevelIdx` and raised the fallback timer to 8s so Level 0 never latches early over 1080p.
- **Increased Segment Timeout Resilience:** Raised HLS segment fetch retries from 3 to 5 so a single transient CDN timeout under 20 workers recovers in-place instead of aborting the episode.
- **Fixed Online Video Playback & Watchpage Buffer:** Stopped `HlsPrefetchEngine` from hijacking live `.m3u8` playlists during normal online watching, restricted `MANIFEST_PARSED` quality pinning strictly to background download WebViews, and capped in-flight buffer awaits to 350ms.
- **Fixed Stable Download Speeds & Head-of-Line Stalls:** Upgraded `EpisodeSpeedMeter` to a smoothed 4-second sliding window and raised `maxAheadChunks` headroom to 48+ segments so one slow CDN segment no longer stalls all workers.
- **Fixed Progress Bar Jumps, Paused MB Inflation & Rapid Pause → Resume:** Enforced monotonic progress clamping, reported actual media bytes on paused cards, serialized resume checkpoint reads behind `trackMutex`, and tightened checkpoints to every 5 segments.
- **Fixed Helper Multi-Audio Delays, Font Duplicates & Backup Cleanup:** Stopped Helper from probing unnecessary servers, added retryable playlist fetches, deduplicated ASS fonts case-insensitively with an in-flight lock, blocked extra background media/font leaks, preserved overrides in `enqueueAll()`, and cleaned up orphaned `*.legacy.bak` files.

### UI / Polish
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
