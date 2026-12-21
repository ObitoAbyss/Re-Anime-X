## What's New in v1.2.0-nightly.3

### Features
- **Session-Only Unlimited Buffer Engine:** Episode buffering now runs in temporary app cache (auto-cleared on exit or episode switch) with no 250-segment cap, faster parallel fetching, and a circular progress ring around the ⚡ Buffer button.
- **Stronger Built-In Ad & Redirect Blocker:** Expanded ad/tracker blocklists and blocked click-jacked ad redirects inside the player.

### Bug Fixes
- **Helper (Extension) Full-Speed Parity & Reliability:** Upgraded extension networking with a 32-connection-per-host OkHttp `Dispatcher` and `ConnectionPool` (removing OkHttp's default 5-connection bottleneck) and lifted the artificial local-proxy worker cap so Helper honors your full selected Speed Tier (`Normal` through `Turbo Max`) just like Built-in. Also fixed hoster language/server matching, added immediate fallback-hoster break when primary-language hosters time out, added a true 15-second wall-clock hoster timeout (unblocking extensions that use synchronous OkHttp calls), sequential matching-language HLS-first probing for `<1080p` downloads with automatic Built-in fallback if extension HLS times out, Hard Sub exclusion from normal Sub/Dub hoster probing, and an interactive Quality-Unavailable picker dialog when an episode genuinely doesn't offer your requested resolution, added a 60-second DNS cache for Cellular stability, added patient `HTTP 429` rate-limit backoff, fixed local extension proxy loopback URLs and stale lease promotion, fixed exact-slug search ambiguity (`100` vs `95`), and skipped duplicate `EXT_HLS` retries on search/DNS errors.
- **Low-End Performance & Anti-Lag Fixes:** Eliminated repeated full-page `innerText` reflows in the RPC watcher (cached metadata per URL with `textContent`), moved Discord RPC state listeners out of the root UI tree so playback stops recomposing the whole app, added a fast-exit guard in the bottom-nav patcher to prevent scroll layout thrashing, skipped background download JSON pushes on pages without download badges (and relaxed live ticks to 1.5s), and tuned WebView frosted-glass CSS blur from `18px` to `10px` for smoother frame rates on budget GPUs.
- **Online Player Grey Buffered Progress Bar:** Fixed ArtPlayer overwriting the grey buffered progress bar back down to the 30-second browser buffer, and matched active Buffer episode keys so full-episode disk buffer progress stays visible.
- **Buffer Seek Reset Fixed:** Stopped seeking from re-triggering Buffer and resetting the progress ring backward; progress now tracks true full-episode cache completion.
- **Faster 2nd Audio & Site Loading:** Sped up secondary audio track downloads up to full configured workers with in-memory AES-128 decryption, bypassed unnecessary image/cover interception, and gated heavy DOM patches off `/home`.

### UI / Polish
- **Circular Buffer Ring:** Fixed-width Buffer button with a smooth circular SVG progress ring so the player toolbar never shifts while buffering.
- **Collapsed Downloaded Anime Groups:** Anime groups in the Downloads tab now start collapsed by default for a cleaner library overview.
