## What's New in v1.2.0-nightly.2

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

