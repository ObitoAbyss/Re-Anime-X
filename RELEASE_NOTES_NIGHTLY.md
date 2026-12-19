## What's New in v1.2.0-nightly.3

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
