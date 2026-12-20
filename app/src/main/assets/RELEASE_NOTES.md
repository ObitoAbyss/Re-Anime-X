## What's New in v1.2.0-nightly.3

### Features
- **Session-Only Unlimited Buffer Engine:** Episode buffering now runs in temporary app cache (auto-cleared on exit or episode switch) with no 250-segment cap, faster parallel fetching, and a circular progress ring around the ⚡ Buffer button.
- **Stronger Built-In Ad & Redirect Blocker:** Expanded ad/tracker blocklists and blocked click-jacked ad redirects inside the player.

### Bug Fixes
- **Helper (Extension) Downloads Fixed:** Fixed direct hoster `HTTP 429` rate-limiting (switched from 4-connection bursts to a clean single-stream transfer with smart backoff), fixed local extension proxy loopback URLs getting blocked or silently stalling on generation promotion, fixed exact-slug anime search matches (`100` vs `95`) falsely flagging as ambiguous, skipped duplicate search retries on fallback, added 15-second per-hoster timeouts to stop 60-second hangs, and improved quality matching so requested resolutions like 720p are preferred over lower tracks.
- **Online Player Grey Buffered Progress Bar:** Fixed ArtPlayer overwriting the grey buffered progress bar back down to the 30-second browser buffer, and matched active Buffer episode keys so full-episode disk buffer progress stays visible.
- **Buffer Seek Reset Fixed:** Stopped seeking from re-triggering Buffer and resetting the progress ring backward; progress now tracks true full-episode cache completion.
- **Faster 2nd Audio & Site Loading:** Sped up secondary audio track downloads up to full configured workers with in-memory AES-128 decryption, bypassed unnecessary image/cover interception, and gated heavy DOM patches off `/home`.

### UI / Polish
- **Circular Buffer Ring:** Fixed-width Buffer button with a smooth circular SVG progress ring so the player toolbar never shifts while buffering.
