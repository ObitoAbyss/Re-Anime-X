## What's New in v1.2.0-nightly.2

### Features
- **Live HLS File Size Estimate & ETA:** Offline HLS downloads now show a live estimated total file size and ETA (`downloaded / ~estimated · % · speed · ETA`) based on per-track bitrate projection.
- **Parallel Direct-File Downloads:** Direct-file Helper downloads now use parallel byte-range chunking (when supported by the server) for faster speeds.

### Bug Fixes
- **Eliminated Double-Downloading & Cellular Font Waste:** Background WebViews and Engine 1 FastStream preloading now yield completely whenever Engine 2 is actively downloading, and ASS subtitle fonts are deduplicated on disk so they are never re-downloaded on every page load.
- **Accurate Live Progress & Retry Accounting:** Fixed `downloadedBytes` and `liveBytesDownloaded` freezing on out-of-order segments, under-counting on dual-track resume, and drifting on failed/retried segment attempts.
- **Reliable Helper & HTTP/2 Downloads:** Enabled HTTP/2 multiplexing in `MediaHttpClient`, raised the hidden 6-worker cap on local extension proxy HLS streams, fixed `EXTENSION_DIRECT` vs `EXTENSION_HLS` ownership misclassification on timeouts, and treated truncated responses as retryable I/O errors.
