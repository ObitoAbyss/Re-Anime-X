## What's New in v1.2.0-nightly.3

### Features
- **Session-Only Unlimited Buffer Engine:** Episode buffering now runs in temporary app cache (auto-cleared on exit or episode switch) with no 250-segment cap, faster parallel fetching, and a circular progress ring around the ⚡ Buffer button.
- **Stronger Built-In Ad & Redirect Blocker:** Expanded ad/tracker blocklists and blocked click-jacked ad redirects inside the player.

### Bug Fixes
- **Helper (Extension) Downloads Fixed:** Fixed hoster language/server matching so Helper stops probing all 10 hosters (cutting resolution from ~3.5 minutes to ~2 seconds), made OkHttp coroutine timeouts genuinely cancellable so hung hosters abort at 15s instead of freezing, added a 60-second DNS cache to extension networking to prevent Cellular `UnknownHostException` drops, added patient `HTTP 429` rate-limit backoff so single-segment bursts don't abort episodes, fixed local extension proxy loopback URLs and stale lease promotion, fixed exact-slug anime search ambiguity (`100` vs `95`), and skipped duplicate `EXT_HLS` retries on search/DNS errors.
- **Online Player Grey Buffered Progress Bar:** Fixed ArtPlayer overwriting the grey buffered progress bar back down to the 30-second browser buffer, and matched active Buffer episode keys so full-episode disk buffer progress stays visible.
- **Buffer Seek Reset Fixed:** Stopped seeking from re-triggering Buffer and resetting the progress ring backward; progress now tracks true full-episode cache completion.
- **Faster 2nd Audio & Site Loading:** Sped up secondary audio track downloads up to full configured workers with in-memory AES-128 decryption, bypassed unnecessary image/cover interception, and gated heavy DOM patches off `/home`.

### UI / Polish
- **Circular Buffer Ring:** Fixed-width Buffer button with a smooth circular SVG progress ring so the player toolbar never shifts while buffering.
