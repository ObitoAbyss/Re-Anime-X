# Re:ANIME Living Site Map (`reanime.cz` / `reanime.to`)

Verified from live Android WebView DevTools captures. Use this as the ground-truth reference for Re:anime X.

## 1. Framework & Rendering Architecture
- **Frontend:** SvelteKit (`appkit`) SPA + Tailwind CSS v4 + `svelte-sonner` toasts + Lucide outline icons.
- **Data Fetching:** Route transitions fetch `/<route>/__data.json?x-appkit-invalidated=...`.
- **Player:** Cross-origin iframe `iframe#video-player` hosted on `https://flixcloud.cc/e/<id>?...` running ArtPlayer (`.art-video-player`) + `hls.js` + `libass` soft `.ass` subtitles (`<canvas class="libassjs-canvas">`).

## 2. Core Routes & Navigation Mechanics
| Route | Purpose | Navigation Notes |
|---|---|---|
| `/home` | Landing, hero banner, Continue Watching, carousels | Bottom nav `HOME`. Profile dropdown lives in top-right header. |
| `/watchlist` | User library (`All Folders`, `Watching`, `Completed`, etc.) | Pagination (`?limit=24&offset=24`, `48`) & folder filters use `history.replaceState` natively; Re:anime X upgrades query changes to `pushState` so Android Back steps page-by-page. |
| `/anime/<slug>` | Anime details, seasons, episode list/grid | Cross-route `<a>` links push live stacked WebView layers. |
| `/watch/<slug>?ep=N&lang=sub\|dub&server=HD-1` | Episode player, `.tb-group` toolbar, episode cards/boxes, comments | Same-path episode switches stay in-place; cross-path links (e.g., user profile) push a stacked layer. |
| `/search` | Search & genre/status filters | Bottom nav `SEARCH`. |
| `/schedule` | Airing schedule | Bottom nav `SCHEDULE`. |
| `/community` | Community feed & threads | Bottom nav `COMMUNITY` (unread badge). |
| `/profile` | Account profile & website settings | Linked as `Profile` in top-right dropdown (renamed `Profile / Settings` by Re:anime X). |
| `/@<username>` | Public user profile | Linked as `Public Profile` in dropdown. |
| `/xp`, `/activity`, `/friends`, `/notifications`, `/lists`, `/leaderboard`, `/shop`, `/random`, `/requests`, `/guides/*`, `/support`, `/news` | Secondary user & info routes | Standard cross-route SvelteKit links. |

## 3. Verified Core API Endpoints
- **Watchlist:** `GET /api/v1/watchlist?limit=24&offset=0`, `DELETE /api/v1/watchlist/<slug>`
- **Streams & Thumbnails:** `GET /api/flix/<numericId>/<ep>?mal=<mal>`, `GET /api/thumbnails/<numericId>?mal=<mal>`
- **Playback Progress & XP:** `POST /api/v1/watch/progress` (fires every ~5s while playing; skipped when paused)
- **User & Profile:**
  - `GET /api/v1/user/settings` (`PATCH` to update)
  - `GET /api/v1/user/ws-ticket` (contains base64 `username|role|avatarUrl`)
  - `GET /api/v1/user/xp/history?before=<iso>`, `GET /api/v1/user/level-ups`
  - `GET /api/v1/notifications/count`, `GET /api/v1/community/unread-count`, `GET /api/v1/friends/requests`, `GET /api/v1/friends/presence-grant`
- **Anime Metadata:** `GET /api/v1/anime/<slug>/rating`, `GET /api/v1/anime/<slug>/recommendations`, `GET /api/v1/anime/comments/<slug>/<ep>?page=1&sort=new`

## 4. Exact `:root` Design Tokens
- `--background`: `#000` (pure OLED black)
- `--card` / `--popover` / `--sidebar`: `#0a0a0a`
- `--secondary` / `--muted` / `--accent`: `#141414`
- `--border`: `#ffffff1a` (`rgba(255, 255, 255, 0.10)`)
- `--input`: `#ffffff26`
- `--foreground`: `#fff` · `--muted-foreground`: `#a1a1aa`
- `--primary`: `oklch(76.8% .233 130.85)` (`#84cc16`)
- `--radius`: `.45rem` (`~7–10px` on cards/inputs) · Font: `"Inter Variable", Inter, sans-serif`

## 5. Stable DOM Anchors vs Fragile Selectors
- **Stable (safe to target):** `ol[data-sonner-toaster="true"]`, `li.app-toast`, `.tb-group`, `a.ep-card[data-episode]`, `iframe#video-player`, `.art-video-player`, `.art-progress-loaded`, `.libassjs-canvas`.
- **Fragile (never hardcode):** Hashed Svelte scope classes (`c-5ic65a`, `c-tppj9g`, `c-to1ht1`) and hashed CSS bundle filenames (`nodes_52.*.css`).

## 6. Known Android WebView Constraints
- `window.Notification` is undefined in Android WebView (shimmed safely in `reanimex_player.js`).
- `onTrimMemory(TRIM_MEMORY_UI_HIDDEN = 20)` fires on every app switch/screenshot; must be ignored so stacked WebViews stay live.
- Android SystemUI PiP enforces a hard maximum of **3** bottom `RemoteAction` buttons (`[ CC | Play/Pause | +10s/-10s ]`).
- `flixcloud.cc` is cross-origin; all player/PiP/cache sync must use `postMessage`.
