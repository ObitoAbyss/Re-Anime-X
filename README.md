<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_launcher_foreground.webp" alt="Re:anime X" width="84" height="84" />

<h1>RE:ANIME X</h1>

<p><strong>Re:ANIME as a real Android app.</strong><br/>
The site you already use, upgraded with FastStream disk buffering, True PiP with soft subtitles, instant stacked Back navigation, multi-account profiles, and built-in ad blocking.</p>

<p>
  <a href="https://github.com/ObitoAbyss/Re-Anime-X/releases/latest">
    <img src="https://img.shields.io/badge/DOWNLOAD-APK-84CC16?style=for-the-badge&logo=android&logoColor=08090D&labelColor=11131B" alt="Download APK" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-818CF8?style=flat&logo=kotlin&logoColor=white" alt="Kotlin Jetpack Compose" />
  <img src="https://img.shields.io/badge/Ads-Blocked-22D3EE?style=flat" alt="Ads Blocked" />
  <a href="https://github.com/ObitoAbyss/Re-Anime-X/releases/latest"><img src="https://img.shields.io/github/v/release/ObitoAbyss/Re-Anime-X?style=flat&color=38BDF8" alt="Latest Release" /></a>
  <a href="https://github.com/ObitoAbyss/Re-Anime-X/releases"><img src="https://img.shields.io/github/downloads/ObitoAbyss/Re-Anime-X/total?style=flat&color=A78BFA" alt="Total Downloads" /></a>
</p>

</div>

<!-- Drop portrait phone screenshots into art/screenshots/ to display the showcase row -->
<!--
| Home | Watch & Player | FastStream Cache | Settings & Accounts |
| :---: | :---: | :---: | :---: |
| <img src="art/screenshots/home.png" width="180" /> | <img src="art/screenshots/player.png" width="180" /> | <img src="art/screenshots/cache.png" width="180" /> | <img src="art/screenshots/settings.png" width="180" /> |
-->

## Why Re:anime X

* **Your real Re:ANIME account & XP stay intact:** Runs the real site directly inside an optimized Chromium WebView, so your watchlist, comments, AniList sync, and XP rewards work natively.
* **True PiP with working soft `.ass` subtitles:** Standard Android browser PiP strips `libass` soft subtitles because it only pops out `<video>`. Re:anime X uses native Android Activity PiP so both video and soft `.ass` subtitles stay crisp inside the floating window—with **CC** and **Play/Pause** controls right on the PiP overlay.
* **FastStream v2 persistent disk buffering:** Parallel 4-thread HLS segment pre-loader (`Manual`, `Half Ep`, or `Full Ep`) with disk persistence, episode pinning, and token-resilient cache hits across restarts.
* **Instant Back without losing Page 5:** Dynamic RAM-aware stacked WebViews keep Watchlist, Browse, Search, and Community pages frozen at your exact page number and scroll position when you open an anime.
* **Zero ads & tiny footprint:** Host-level ad & popup blocking with an ~1.8 MB R8-minified APK.

## Features

**Better mobile player**
Hooks Re:ANIME's native fullscreen PiP button into True Activity PiP (preserving `libass` soft subs + CC/Play-Pause overlay buttons), keeps the screen awake in fullscreen, collapses the giant *Watch More Seasons* grid by default, and includes an optional drag-and-drop customize bar (Silent Tap Pause, Screen Lock, Hold-Slide Speed, Double-Tap Seek—all toggleable gestures OFF by default).

**FastStream v2 HLS prefetcher**
Pre-downloads upcoming HLS segments on 4 parallel threads into persistent app storage with configurable `Manual` (seconds/minutes), `Half Ep`, or `Full Ep` preload modes, adjustable cache size limits (`250 MB`–`4 GB`), auto-clear retention (`1d`–`30d` / `Never`), and one-tap **Load All** / **Pin Cache** slots integrated into the native watch bar.

**Instant Back (Dynamic Stacked WebViews)**
Automatically scales the stacked page cache to your phone's RAM (`3` on ≤4 GB, `4` on 6 GB, `5` on 8 GB, `7` on ≥12 GB, or manual `Off` / `2`–`8` in Settings), pauses hidden layers, reuses a single video decoder, and evicts oldest hidden pages under `onTrimMemory()` pressure.

**Multi-Account quick switching**
Uses native Chromium `ProfileStore` isolated profiles right at the top of Settings (`Main` + custom accounts). Switch accounts in one tap without re-logging in, while sharing your FastStream disk cache and offline downloads across profiles.

**Built-in ad blocker & in-app updates**
Blocks ad/tracker hosts and gestureless redirects while keeping Cloudflare and media CDNs working, paired with a built-in GitHub Releases updater.

## Install

1. Download the latest `ReAnimeX-v*.apk` from [GitHub Releases](https://github.com/ObitoAbyss/Re-Anime-X/releases).
2. Allow **"Install unknown apps"** when prompted by Android and install the APK.
3. Open **Re:anime X** and sign in to your Re:ANIME account.

* **Updating:** Open **Settings → Site & App → App Updates** and tap **Check Now** (for private repos, paste a Fine-Grained Read-Only GitHub token scoped only to `Contents: Read-only` for this repo).
* **Requirements:** Android 8.0 (API 26) or newer.

## FAQ

<details>
<summary><b>Is this an official Re:ANIME app?</b></summary>
<br/>
No. Re:anime X is an independent, unofficial Android companion app and is not affiliated with Re:ANIME.
</details>

<details>
<summary><b>Why do soft subtitles work in Re:anime X PiP when Chrome loses them?</b></summary>
<br/>
Chrome's browser PiP only extracts the raw <code>&lt;video&gt;</code> element, leaving Re:ANIME's <code>libassjs-canvas</code> subtitle layer behind. Re:anime X hooks the player's PiP button into Android's native Activity PiP, which keeps both the video and the subtitle canvas together—and adds a native <b>CC</b> toggle button directly inside the PiP window.
</details>

<details>
<summary><b>Does Instant Back (Stacked WebViews) use a lot of RAM?</b></summary>
<br/>
Hidden pages underneath are paused immediately (<code>WebView.onPause()</code>), video pages reuse a single decoder layer, and the stack cap auto-scales to your device's RAM (3 on 4 GB phones up to 7 on 12 GB phones) with automatic low-memory eviction. You can also set a manual limit or turn it off in <b>Settings → Site & App</b>.
</details>

<details>
<summary><b>Where are my settings and tokens stored?</b></summary>
<br/>
Everything stays strictly on your device (<code>android:allowBackup="false"</code>). No analytics, no telemetry, and no tokens are ever baked into the APK.
</details>

<details>
<summary><b>Can I switch Re:ANIME mirror domains?</b></summary>
<br/>
Yes—open <b>Settings → Site & App → Site Domain</b> to switch between <code>reanime.to</code>, <code>reanime.cz</code>, or add any custom mirror domain.
</details>

## What's New

See [GitHub Releases](https://github.com/ObitoAbyss/Re-Anime-X/releases) and [`CHANGELOG.md`](CHANGELOG.md) for full release history.

## Building & Contributing

* **Developers:** See [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md) for architecture, Gradle builds, signing, and the GitHub Actions release pipeline.
* **AI Agents & Vibe Coders:** Read [`AGENTS.md`](AGENTS.md) first for the file map, design tokens, and **"Do Not Break" Workarounds Registry**.

## Credits & Disclaimer

* Built with **Kotlin**, **Jetpack Compose**, **AndroidX WebKit**, and **Lucide** outline SVG icons.
* **Disclaimer:** Re:anime X is not affiliated with Re:ANIME (`reanime.to` / `reanime.cz`). All site names, logos, and content belong to their respective owners.
