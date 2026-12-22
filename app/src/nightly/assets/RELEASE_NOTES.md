## What's New in v1.2.0-nightly.3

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
