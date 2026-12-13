# Re:anime X v1.0.3

### Features
- Connected Discord RPC **Exclude List** and **Allow List** directly to Re:ANIME's native live search (`/api/v1/search`) with cover art, format/year/episode details, and one-tap Add/Remove picking.
- Upgraded the **Batch Download** range picker with tap-and-hold continuous repeat (accelerating) on `−` / `+` buttons plus tap-the-number manual episode range typing.

### Bug Fixes
- Fixed Auto-PiP stopping after expanding a Picture-in-Picture window and minimizing again by cleanly re-arming `PictureInPictureParams` in `onResume()` and after PiP exit transitions settle.
- Fixed Discord RPC Exclude/Allow List missing matches across English/Romaji/short titles by matching exact Re:ANIME anime slugs (`anime_id`) with backward-compatible normalized title fallback.
- Fixed keyboard overlap/clipping globally across Discord RPC settings, Discord Login WebView, Offline Player episode search, App Lock PIN screen, and the Batch Download modal.

### UI / Polish
- Removed USB WebView Debugging completely from the app and Settings.
- Cleaned up public Settings by removing the unused Private Repo Token field in Updates and locking Discord RPC to the default Application ID.
- Replaced the public Developer menu with a clean **Diagnostics & Logs** page (`Full Debug Mode`, `Live Logs`, `Share .txt`, `Copy`, `Clear`) for easier bug reporting.
- Added an **App Version** row in `About` with an Android-style 7-tap rapid unlock (500ms window) for hidden Developer Options (`Floating SNAP Pill`, `DevTools`, `Force OkHttp Fallback`, and a one-tap `Hide Dev Options` reset).
