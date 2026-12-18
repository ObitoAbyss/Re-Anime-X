# Nightly Changelog

All preview and beta updates for **Re:anime X Nightly** (`com.obitoabyss.reanimex.nightly`), written simply.

## v1.2.0-nightly.2

### Features
- **Live HLS File Size Estimate & ETA:** Offline HLS downloads now show a live estimated total file size and ETA (`downloaded / ~estimated · % · speed · ETA`) based on per-track bitrate projection.
- **Parallel Direct-File Downloads:** Direct-file Helper downloads now use parallel byte-range chunking (when supported by the server) for faster speeds.

### Bug Fixes
- **Eliminated Double-Downloading & Cellular Font Waste:** Background WebViews and Engine 1 FastStream preloading now yield completely whenever Engine 2 is actively downloading, and ASS subtitle fonts are deduplicated on disk so they are never re-downloaded on every page load.
- **Accurate Live Progress & Retry Accounting:** Fixed `downloadedBytes` and `liveBytesDownloaded` freezing on out-of-order segments, under-counting on dual-track resume, and drifting on failed/retried segment attempts.
- **Reliable Helper & HTTP/2 Downloads:** Enabled HTTP/2 multiplexing in `MediaHttpClient`, raised the hidden 6-worker cap on local extension proxy HLS streams, fixed `EXTENSION_DIRECT` vs `EXTENSION_HLS` ownership misclassification on timeouts, and treated truncated responses as retryable I/O errors.

## v1.1.1-nightly.1

### Features
- **Simplified Download Speed Presets:** Replaced technical worker numbers in **Settings → Saved → Download Options** with 5 clear speed presets—**Normal**, **Fast**, **Max**, **Turbo**, and **Turbo Max**—with dedicated video + audio worker budgets and expanded connection limits so every tier genuinely boosts speed.

### Bug Fixes
- **Strict FastStream Buffer vs. Offline Downloader Separation:** Watching episodes online now stays strictly inside the temporary FastStream buffer and never silently writes unpacked `.ts` files into your Offline Downloads folder or hijacks download progress.
- **Accurate Storage Counters:** Fixed **Stream Cache** double-counting your entire Offline Library in both the Player and Saved tabs.
- **Fixed FastStream Preload & Workers:** Removed the hidden 12-segment cap so **Manual**, **Half Ep**, and **Full Ep** preload modes work as selected (respecting your **Max MB** limit), and upgraded the FastStream buffer to actually run all **6 workers**.
- **Accurate Live Download Speeds:** Fixed parallel video and audio downloads overwriting each other's speed indicator and fixed direct downloads showing stale averages. The Downloads queue and notification now show the true combined live download speed and decay smoothly to zero if your connection drops.
- **Share Debug Log `.txt` Fix:** Fixed the "Failed to find configured root" error when sharing debug logs from **Settings → Diagnostics & Logs**.
