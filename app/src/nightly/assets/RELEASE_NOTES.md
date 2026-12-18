## What's New in v1.2.0-nightly.4

### Features
- **Per-Episode Locked Download Snapshots:** Every queued episode now locks its own **Quality**, **Language**, **All Audio / Default Audio**, **Subtitles**, and **Download Method** (`Built-in` vs `Helper`) in `download_queue.json` the moment you tap Download. Queuing Ep 2 at 720p will never overwrite Ep 1's 1080p setting when paused or restarted.
- **50–66% Less Flash Disk Wear:** Encrypted HLS segments (<= 8 MB) are now decrypted and TS-validated **in memory** directly into `.prep`, eliminating intermediate `.dec` and `.align` disk writes on every segment.

### Bug Fixes
- **Fixed Online Video Playback & Watchpage Buffer:** Stopped `HlsPrefetchEngine` from hijacking live `.m3u8` playlists during normal online watching (eliminating `TypeError: Failed to fetch` stalls), restricted `MANIFEST_PARSED` quality pinning strictly to background download WebViews, and capped in-flight buffer awaits to 350ms so WebView's network thread never stalls.
- **Fixed Stable Download Speeds & Head-of-Line Stalls:** Upgraded `EpisodeSpeedMeter` to a smoothed 4-second sliding window (eliminating sawtooth spikes while still decaying cleanly to `0 B/s` when idle) and raised `maxAheadChunks` headroom to 48+ segments so one slow CDN segment no longer freezes all workers.
- **Fixed Progress Bar Jumps & Paused MB Inflation:** Enforced monotonic progress clamping so the bar never snaps backward when a separate audio track registers mid-download, and changed paused cards to report actual media bytes instead of inflating with temp/backup files.
- **Fixed Rapid Pause → Resume Race & Reduced App-Kill Loss:** Serialized resume checkpoint reads behind `trackMutex` so a quick Pause → Resume never reads stale metadata before the prior writer flushes, and tightened checkpoints from every 12 segments to every 5 segments to cut swipe-up kill re-downloads by ~60%.
- **Fixed Batch Re-Enqueue Overrides & Orphaned Backup Cleanup:** Preserved audio/quality overrides in `enqueueAll()`, automatically cleaned up leaked `*.legacy.bak` files after MKV verification and startup cleanup, skipped redundant disk walks for completed episodes, and eliminated duplicate file reads in `saveOfflinePlaylist()`.
