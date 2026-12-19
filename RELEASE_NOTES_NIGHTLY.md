## What's New in v1.2.0-nightly.3

### Features
- **Session-Only Unlimited On-Demand Buffer Button:** Added a dedicated **Buffer** button right next to **Download** on watch pages. Normal online watching uses only a lightweight 30s browser buffer (zero hidden background prefetching). Tap **Buffer** to preload the **entire remaining episode of any size** into a temporary session cache that automatically wipes on episode switch, app close, or next startup (never piling up storage or touching offline downloads).
- **Hard Buffer vs. Download Isolation:** Starting any offline download immediately cancels and blocks on-demand buffering so the two engines never compete for bandwidth or waste mobile data.
- **Per-Episode Locked Download Snapshots:** Every queued episode locks its own **Quality**, **Language**, **All Audio / Default Audio**, **Subtitles**, and **Download Method** (`Built-in` vs `Helper`) in `download_queue.json` the moment you tap Download.
- **50–66% Less Flash Disk Wear:** Encrypted HLS segments (<= 8 MB) on both main tracks and secondary audio tracks are decrypted and TS-validated in memory before atomic staging, cutting flash writes dramatically.
- **Stronger Built-In Ad Blocker:** Expanded `hosts.txt` to 220+ ad, popunder, redirect, and tracker domains, added strict third-party ad URL-path rules, and blocked click-jacked ad redirects from opening Chrome Custom Tabs.

### Bug Fixes
- **Fixed Slow 2nd Audio Track Downloads (3–5× Faster):** Removed the hardcoded 6-worker cap on secondary audio tracks so they now use your configured `Workers` setting (up to 20) with fast in-memory AES-128 decryption.
- **Fixed Online Player Gray Buffered Bar:** Kept ArtPlayer's native gray `.art-progress-loaded` bar accurately synced to `max(browserBuffered, onDemandCached)` in real time without snapping back, and reset cleanly on stop or episode/quality switch.
- **Fixed Atomic `.prep` Staging Race & Segment Timeouts:** Staged in-memory decrypted segments to `.staging` before atomic rename to `.prep` (fixing `Empty or missing prepared segment file`) and raised HLS segment retries from 3 to 5.
- **Fixed Background Quality Pinning Race (1080p Dropping to 360p/480p):** Held background `LEVEL_LOADED` video playlists until `MANIFEST_PARSED` pins `targetLevelIdx` and raised the fallback timer to 8s so Level 0 never latches early.
- **Fixed Online Video Playback, Stable Download Speeds & Resume:** Stopped `HlsPrefetchEngine` from hijacking live `.m3u8` playlists during normal online watching, upgraded `EpisodeSpeedMeter` to a smoothed 4-second window, raised `maxAheadChunks` headroom to 48+ segments, enforced monotonic progress clamping, serialized resume checkpoint reads behind `trackMutex`, tightened checkpoints to every 5 segments, and cleaned up Helper multi-audio stalls and duplicate ASS font downloads.

### UI / Polish
- **Circular Progress Ring on Buffer Button:** Added a clean circular SVG progress ring around the ⚡ Buffer icon (keeping the `Buffer` label fixed with zero toolbar shift) that fills live from 0% to 100% and restores cleanly when complete.
- **Simplified Stream Buffer Settings:** Cleaned up **Settings → Player → On-Demand Stream Buffer** by removing unused auto-prefetch toggles and limits.
