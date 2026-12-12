# Re:anime X v1.0.1

### Bug Fixes
- **Picture-in-Picture Video Isolation**: Fixed an issue where Auto-PiP on Android 12–16 could display the site header and breadcrumb above the player instead of filling the floating window with only the video. Ancestor stacking contexts are now unwrapped cleanly, page chrome is hidden during PiP, and scroll position is restored on exit.
- **Android 16 Auto-PiP Sync**: Added a follow-up PiP layout dispatch after `onPictureInPictureModeChanged` so rapid auto-enter transitions never race WebView relayout.

### UI / Polish
- **Native Process Exit Diagnostics**: Added Android 11+ `ApplicationExitInfo` startup reporting to the Debug Log so native/OS-level process kills (e.g., `CRASH_NATIVE`, `ANR`, `LOW_MEMORY`) are surfaced alongside Kotlin crash logs.
