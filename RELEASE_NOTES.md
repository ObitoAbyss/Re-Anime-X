# Re:anime X v1.0.2

### Bug Fixes
- Fixed Picture-in-Picture (PiP) freezing on the page header instead of showing the video player on Android 12–16 by preventing `onPause()` from pausing the WebView while PiP is active or armed to auto-enter.
- Explicitly resume WebView timers and rendering upon entering PiP so the video-only PiP layout repaints immediately, while still pausing the WebView in `onStop()` when backgrounded without PiP.
