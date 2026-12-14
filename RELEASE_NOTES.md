# Re:anime X v1.0.4

### Bug Fixes
- Fixed secondary audio download cache reusing stale segments across manifest changes by fingerprinting each `tmp_audio_<renditionId>` directory (preserving valid cached segments across CDN edge rotations while wiping stale caches on real manifest/key/duration changes) and cleaning `tmp_audio_*` during Smart Retry.
- Hardened legacy audio fallback downloaders to keep bounded retries, require 100% segment completion instead of accepting incomplete tracks, reject unsupported encryption methods (such as `SAMPLE-AES`), and remove cross-track `key_a.bin`/`key_v.bin` fallback.
- Migrated direct-file downloads to `MediaHttpClient` for immediate cancellation and validated DNS/redirect handling while preserving HTTP 206 resume, HTTP 200 full restart, and HTTP 416 recovery.
- Added strict HTTP 206 `Content-Range` start/end/total validation on direct-file resumes so mismatched range responses restart cleanly instead of corrupting partial files.
- Fixed a per-navigation single-thread executor leak in `ReAnimeWebView.onPageFinished()` by reusing the lifecycle-aware `onRequestDownloadsJson()` callback.
- Parsed real H.264 SPS video width and height in `MkvPacker` instead of hardcoding `1920 × 1080` track dimensions.
- Streamed MKV font attachments directly to disk with a combined 24 MB memory cap instead of buffering multiple copies in RAM.
- Guarded `MainActivity.onResume()` Aniyomi extension scanning with `lifecycleScope` and an in-flight `AtomicBoolean` lock to prevent overlapping scans.
- Hardened the GitHub Actions release workflow (`build-apk.yml`) to fail release builds if permanent signing keystore secrets are missing rather than publishing a debug-signed APK.
- Added JVM regression tests covering CDN edge rotation cache preservation, secondary audio manifest invalidation, HTTP 206 `Content-Range` validation, and H.264 SPS dimension parsing.
