## What's New in v1.2.0-nightly.3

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
