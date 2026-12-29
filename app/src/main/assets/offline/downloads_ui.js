/* Re:anime X Shared Downloads UI Renderer (Online DOM Injection + Offline Local Page)
 * Author: obito.abyss
 */
(function () {
  if (window.__REANIMEX_DOWNLOADS_UI_LOADED__) return;
  window.__REANIMEX_DOWNLOADS_UI_LOADED__ = true;

  const STYLE_ID = 'reanimex-downloads-ui-css';
  const CSS_TEXT = `
    html.rx-blur-on .rx-dl-sheet,
    html.rx-blur-on .rx-dl-card,
    html.rx-blur-on .rx-dl-seg,
    html.rx-blur-on .rx-dl-search {
      background: rgba(8, 10, 14, 0.62) !important;
      -webkit-backdrop-filter: blur(16px) saturate(140%) !important;
      backdrop-filter: blur(16px) saturate(140%) !important;
    }
    html.rx-blur-off .rx-dl-sheet {
      background: rgba(0, 0, 0, 0.80) !important;
      -webkit-backdrop-filter: none !important;
      backdrop-filter: none !important;
    }

    .rx-dl-root {
      background: #000000;
      color: #ffffff;
      font-family: "Inter Variable", Inter, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      min-height: 70vh;
      width: 100%;
      max-width: 100%;
      overflow-x: hidden;
      padding-bottom: 28px;
      box-sizing: border-box;
    }
    .rx-dl-root *, .rx-dl-root *::before, .rx-dl-root *::after {
      box-sizing: border-box;
    }
    .rx-dl-hero {
      background: transparent;
      border-bottom: none;
      padding: 20px 16px 14px;
      text-align: center;
      display: flex;
      flex-direction: column;
      align-items: center;
    }
    .rx-dl-title {
      margin: 0;
      font-size: 30px;
      line-height: 36px;
      font-weight: 800;
      letter-spacing: -0.75px;
      color: #ffffff;
    }
    .rx-dl-sub {
      margin: 4px 0 12px;
      font-size: 12px;
      line-height: 16px;
      font-weight: 500;
      color: #9ca3af;
    }
    .rx-dl-pillbar {
      display: inline-flex;
      width: 204px;
      height: 36px;
      padding: 3px;
      border-radius: 9px;
      background: #0a0b0e;
      border: 1px solid rgba(255, 255, 255, 0.12);
      gap: 3px;
      box-sizing: border-box;
    }
    .rx-dl-pillbtn {
      flex: 1;
      height: 100%;
      border: none;
      border-radius: 6px;
      background: transparent;
      color: #a1a1aa;
      font-size: 12px;
      font-weight: 600;
      cursor: pointer;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 0;
      transition: background 140ms ease, color 140ms ease;
    }
    .rx-dl-pillbtn.active {
      background: #18181b;
      color: #84cc16;
      font-weight: 700;
    }
    .rx-dl-body {
      max-width: 1200px;
      margin: 0 auto;
      padding: 14px 16px 0;
    }
    .rx-dl-toolbar {
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
      align-items: center;
      width: 100%;
      max-width: 100%;
      margin-bottom: 10px;
    }
    .rx-dl-searchwrap {
      flex: 1 1 160px;
      min-width: 0;
      height: 40px;
      background: #141414;
      border: 1px solid rgba(255, 255, 255, 0.05);
      border-radius: 6px;
      display: flex;
      align-items: center;
      padding: 0 12px;
      gap: 8px;
    }
    .rx-dl-searchwrap input {
      flex: 1;
      min-width: 0;
      border: none;
      outline: none;
      background: transparent;
      color: #d1d5db;
      font-size: 14px;
      font-weight: 500;
      font-family: inherit;
    }
    .rx-dl-searchwrap input::placeholder {
      color: #6b7280;
    }
    .rx-dl-clearbtn {
      border: none;
      background: transparent;
      color: #9ca3af;
      padding: 2px;
      cursor: pointer;
      display: flex;
      align-items: center;
    }
    .rx-dl-langbar {
      display: inline-flex;
      width: 136px;
      height: 40px;
      padding: 3px;
      border-radius: 10px;
      background: #0a0b0e;
      border: 1px solid rgba(255, 255, 255, 0.1);
      gap: 2px;
      flex-shrink: 0;
    }
    .rx-dl-langbtn {
      flex: 1;
      border: 1px solid transparent;
      border-radius: 7px;
      background: transparent;
      color: #a1a1aa;
      font-size: 11px;
      font-weight: 500;
      cursor: pointer;
    }
    .rx-dl-langbtn.active {
      background: rgba(132, 204, 22, 0.18);
      border-color: rgba(132, 204, 22, 0.55);
      color: #84cc16;
      font-weight: 700;
    }
    .rx-dl-meta-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      margin-bottom: 12px;
      font-size: 12.5px;
      color: #a1a1aa;
    }
    .rx-dl-meta-row strong {
      color: #ffffff;
      font-weight: 700;
    }
    .rx-dl-queue-pill {
      border: none;
      border-radius: 6px;
      background: rgba(132, 204, 22, 0.14);
      color: #84cc16;
      font-size: 11.5px;
      font-weight: 600;
      padding: 4px 8px;
      cursor: pointer;
    }
    .rx-dl-grid {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 18px 14px;
      overflow: visible;
    }
    @media (min-width: 640px) {
      .rx-dl-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
    }
    @media (min-width: 960px) {
      .rx-dl-grid { grid-template-columns: repeat(5, minmax(0, 1fr)); }
    }
    .rx-dl-card {
      display: flex;
      flex-direction: column;
      gap: 8px;
      background: transparent !important;
      -webkit-backdrop-filter: none !important;
      backdrop-filter: none !important;
      overflow: visible;
    }
    .rx-dl-flip-scene {
      position: relative;
      width: 100%;
      aspect-ratio: 2 / 3;
      perspective: 850px;
      overflow: visible;
    }
    .rx-dl-flip-inner {
      position: relative;
      width: 100%;
      height: 100%;
      transform-style: preserve-3d;
      transition: transform 460ms cubic-bezier(0.22, 1, 0.36, 1);
    }
    .rx-dl-card.flipped .rx-dl-flip-inner {
      will-change: transform;
      transform: rotateY(180deg);
    }
    .rx-dl-face {
      position: absolute;
      inset: 0;
      border-radius: 12px;
      overflow: hidden;
      backface-visibility: hidden;
      -webkit-backface-visibility: hidden;
      border: 1px solid rgba(255, 255, 255, 0.08);
      background: #0c0d10;
    }
    .rx-dl-front {
      cursor: pointer;
    }
    .rx-dl-front img {
      width: 100%;
      height: 100%;
      object-fit: cover;
      display: block;
    }
    .rx-dl-poster-fallback {
      width: 100%;
      height: 100%;
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: 20px;
      font-weight: 700;
      color: #71717a;
      background: #18181b;
    }
    .rx-dl-vignette {
      position: absolute;
      inset: 0;
      background: linear-gradient(180deg, rgba(0,0,0,0.30) 0%, rgba(0,0,0,0.02) 32%, rgba(0,0,0,0.08) 65%, rgba(0,0,0,0.62) 100%);
      pointer-events: none;
    }
    .rx-dl-status-pill {
      position: absolute;
      top: 8px;
      left: 8px;
      z-index: 4;
      padding: 4px 9px;
      border-radius: 999px;
      background: rgba(12, 14, 18, 0.86);
      border: 1px solid rgba(255, 255, 255, 0.12);
      font-size: 9.5px;
      font-weight: 800;
      letter-spacing: 0.55px;
      text-transform: uppercase;
      pointer-events: none;
      max-width: calc(100% - 54px);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .rx-dl-pencil-btn {
      position: absolute;
      top: 8px;
      right: 8px;
      z-index: 6;
      width: 30px;
      height: 30px;
      border-radius: 50%;
      border: 1px solid rgba(255, 255, 255, 0.13);
      background: rgba(12, 14, 18, 0.86);
      color: #ffffff;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      padding: 0;
      transition: transform 120ms ease, background 140ms ease;
    }
    .rx-dl-pencil-btn:active {
      transform: scale(0.90);
    }
    .rx-dl-ep-pill {
      position: absolute;
      left: 7px;
      bottom: 7px;
      z-index: 4;
      display: inline-flex;
      align-items: center;
      gap: 5px;
      padding: 4px 8px;
      border-radius: 8px;
      background: rgba(10, 12, 16, 0.88);
      border: 1px solid rgba(255, 255, 255, 0.10);
      font-size: 10.5px;
      font-weight: 700;
      color: #ffffff;
      font-variant-numeric: tabular-nums;
      pointer-events: none;
    }
    .rx-dl-ep-seg {
      display: inline-flex;
      align-items: center;
      gap: 3px;
    }
    .rx-dl-ep-seg.dim {
      opacity: 0.42;
    }
    .rx-dl-ep-div {
      color: rgba(255, 255, 255, 0.24);
      font-weight: 400;
    }
    /* Back face — 1:1 native deep dark frosted card menu */
    .rx-dl-back {
      transform: rotateY(180deg);
      display: flex;
      flex-direction: column;
      padding: 10px 8px 8px;
    }
    .rx-dl-back-blur {
      display: none;
      position: absolute;
      inset: -16px;
      background-size: cover;
      background-position: center;
      filter: blur(26px) saturate(125%);
      opacity: 0.22;
      transform: scale(1.12);
      pointer-events: none;
    }
    .rx-dl-card.flipped .rx-dl-back-blur {
      display: block;
    }
    .rx-dl-back-scrim {
      position: absolute;
      inset: 0;
      background: linear-gradient(180deg, rgba(14,14,16,0.88) 0%, rgba(11,11,13,0.90) 60%, rgba(10,9,10,0.93) 100%);
      pointer-events: none;
    }
    .rx-dl-back-content {
      position: relative;
      z-index: 2;
      display: flex;
      flex-direction: column;
      height: 100%;
      gap: 4px;
    }
    .rx-dl-back-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 0 2px 2px 4px;
    }
    .rx-dl-back-lbl {
      font-size: 9.5px;
      font-weight: 700;
      letter-spacing: 1.1px;
      color: #8b8d94;
      text-transform: uppercase;
    }
    .rx-dl-close-btn {
      width: 26px;
      height: 26px;
      border-radius: 50%;
      border: 1px solid rgba(255, 255, 255, 0.09);
      background: rgba(255, 255, 255, 0.08);
      color: #a1a1aa;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      padding: 0;
    }
    .rx-dl-back-menu {
      display: flex;
      flex-direction: column;
      gap: 3px;
      flex: 1;
      justify-content: center;
    }
    .rx-dl-mrow {
      position: relative;
      width: 100%;
      border: none;
      background: transparent;
      color: #a1a1aa;
      display: flex;
      align-items: center;
      gap: 8px;
      padding: 8px 8px 8px 10px;
      border-radius: 8px;
      font-size: 11.5px;
      font-weight: 500;
      cursor: pointer;
      text-align: left;
      transition: background 120ms ease, color 120ms ease;
    }
    .rx-dl-mrow.primary {
      background: rgba(255, 255, 255, 0.09);
      color: #ffffff;
      font-weight: 600;
    }
    .rx-dl-mrow.primary::before {
      content: "";
      position: absolute;
      left: 0;
      top: 7px;
      bottom: 7px;
      width: 2.5px;
      border-radius: 0 3px 3px 0;
      background: #22c55e;
    }
    .rx-dl-mrow.danger {
      color: #fca5a5;
    }
    .rx-dl-mrow.danger.confirming {
      background: rgba(239, 68, 68, 0.18);
      color: #fecaca;
      font-weight: 600;
    }
    .rx-dl-mrow.danger.confirming::before {
      content: "";
      position: absolute;
      left: 0;
      top: 7px;
      bottom: 7px;
      width: 2.5px;
      border-radius: 0 3px 3px 0;
      background: #ef4444;
    }
    .rx-dl-back-meta {
      margin-top: auto;
      padding: 5px 4px 0;
      border-top: 1px solid rgba(255, 255, 255, 0.07);
      display: flex;
      justify-content: space-between;
      font-size: 9.5px;
      color: #71717a;
    }
    .rx-dl-iconbtn {
      width: 26px;
      height: 26px;
      border-radius: 6px;
      border: 1px solid rgba(255, 255, 255, 0.14);
      background: rgba(10, 10, 12, 0.82);
      color: #e4e4e7;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      padding: 0;
    }
    .rx-dl-iconbtn.danger {
      color: #f87171;
    }
    .rx-dl-card-footer {
      display: flex;
      flex-direction: column;
      gap: 2px;
      padding: 0 2px;
    }
    .rx-dl-card-title {
      font-size: 13px;
      line-height: 17px;
      font-weight: 600;
      color: #f4f4f5;
      display: flex;
      align-items: center;
      gap: 6px;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .rx-dl-status-dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      flex-shrink: 0;
    }
    .rx-dl-card-sub {
      font-size: 11px;
      color: #9ca3af;
      display: flex;
      align-items: center;
      justify-content: space-between;
    }
    html.rx-blur-off .rx-dl-status-pill,
    html.rx-blur-off .rx-dl-pencil-btn,
    html.rx-blur-off .rx-dl-ep-pill {
      background: rgba(0, 0, 0, 0.86) !important;
      -webkit-backdrop-filter: none !important;
      backdrop-filter: none !important;
    }
    html.rx-blur-off .rx-dl-back-blur {
      display: none !important;
    }
    html.rx-blur-off .rx-dl-confirm-backdrop {
      -webkit-backdrop-filter: none !important;
      backdrop-filter: none !important;
    }
    html.rx-blur-off .rx-dl-back-scrim {
      background: #0c0d10 !important;
    }
    .rx-dl-empty {
      padding: 56px 16px;
      text-align: center;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 8px;
    }
    .rx-dl-empty-title {
      font-size: 14px;
      font-weight: 600;
      color: #ffffff;
    }
    .rx-dl-empty-sub {
      font-size: 11.5px;
      color: #a1a1aa;
    }
    .rx-dl-sheet-backdrop {
      position: fixed;
      inset: 0;
      background: rgba(0, 0, 0, 0.68);
      z-index: 99990;
      display: flex;
      align-items: flex-end;
      justify-content: center;
      overscroll-behavior: contain;
      touch-action: none;
    }
    .rx-dl-sheet {
      width: 100%;
      max-width: 560px;
      max-height: 78vh;
      background: #0b0c10;
      border-top: 1px solid rgba(255, 255, 255, 0.12);
      border-radius: 20px 20px 0 0;
      padding: 12px 16px 20px;
      display: flex;
      flex-direction: column;
      gap: 12px;
      overflow: hidden;
    }
    .rx-dl-sheet-handle {
      width: 40px;
      height: 4px;
      border-radius: 99px;
      background: rgba(255, 255, 255, 0.28);
      align-self: center;
      cursor: grab;
      touch-action: none;
    }
    .rx-dl-sheet.rx-expanded {
      max-height: 92vh !important;
      min-height: 82vh;
    }
    .rx-dl-confirm-backdrop {
      position: fixed;
      inset: 0;
      z-index: 2147483647;
      background: rgba(0, 0, 0, 0.76);
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 20px;
      backdrop-filter: blur(4px);
    }
    .rx-dl-confirm-box {
      width: 100%;
      max-width: 330px;
      background: #0b0c10;
      border: 1px solid rgba(255, 255, 255, 0.14);
      border-radius: 14px;
      padding: 16px;
      color: #ffffff;
      box-shadow: 0 18px 40px rgba(0, 0, 0, 0.85);
    }
    .rx-dl-confirm-title {
      font-size: 15px;
      font-weight: 700;
      margin: 0 0 6px;
      color: #ffffff;
    }
    .rx-dl-confirm-msg {
      font-size: 12.5px;
      line-height: 1.45;
      color: #9ca3af;
      margin: 0 0 14px;
    }
    .rx-dl-confirm-actions {
      display: flex;
      justify-content: flex-end;
      gap: 8px;
    }
    .rx-dl-btn.danger {
      background: rgba(239, 68, 68, 0.18);
      border: 1px solid rgba(239, 68, 68, 0.45);
      color: #fca5a5;
    }
    .rx-dl-sheet-head {
      display: flex;
      align-items: center;
      gap: 12px;
    }
    .rx-dl-sheet-poster {
      width: 44px;
      height: 60px;
      border-radius: 6px;
      object-fit: cover;
      background: #18181b;
      flex-shrink: 0;
    }
    .rx-dl-sheet-list {
      overflow-y: auto;
      display: flex;
      flex-direction: column;
      gap: 8px;
      padding-bottom: 8px;
    }
    .rx-dl-ep-row {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 10px 12px;
      border-radius: 10px;
      background: #141418;
      border: 1px solid rgba(255, 255, 255, 0.07);
    }
    .rx-dl-ep-play {
      width: 32px;
      height: 32px;
      border-radius: 8px;
      border: none;
      background: rgba(132, 204, 22, 0.16);
      color: #84cc16;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      flex-shrink: 0;
    }
    .rx-dl-btn {
      border: 1px solid rgba(255, 255, 255, 0.14);
      border-radius: 7px;
      background: #18181b;
      color: #f4f4f5;
      font-size: 11px;
      font-weight: 600;
      padding: 6px 10px;
      cursor: pointer;
    }
    .rx-dl-btn.primary {
      background: #84cc16;
      border-color: #84cc16;
      color: #052e16;
    }
    .rx-dl-toast {
      position: fixed;
      left: 50%;
      bottom: 84px;
      transform: translateX(-50%);
      background: #141418;
      border: 1px solid rgba(132, 204, 22, 0.45);
      color: #ffffff;
      font-size: 12px;
      font-weight: 600;
      padding: 8px 14px;
      border-radius: 8px;
      z-index: 99999;
      box-shadow: 0 8px 24px rgba(0, 0, 0, 0.6);
      pointer-events: none;
    }
    .reanimex-wl-hidden {
      display: none !important;
    }
  `;

  function ensureStyles() {
    if (!document.getElementById(STYLE_ID)) {
      const st = document.createElement('style');
      st.id = STYLE_ID;
      st.textContent = CSS_TEXT;
      (document.head || document.documentElement).appendChild(st);
    }
  }

  function escapeHtml(s) {
    return String(s || '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function postBridge(action, payload) {
    try {
      if (window.ReAnimeXBridge && typeof window.ReAnimeXBridge.postMessage === 'function') {
        window.ReAnimeXBridge.postMessage(JSON.stringify(Object.assign({ action }, payload || {})));
        return true;
      }
    } catch (_) {}
    return false;
  }

  function showToast(msg) {
    const old = document.getElementById('rx-dl-toast-el');
    if (old) old.remove();
    const el = document.createElement('div');
    el.id = 'rx-dl-toast-el';
    el.className = 'rx-dl-toast';
    el.textContent = String(msg || '');
    document.body.appendChild(el);
    setTimeout(() => { try { el.remove(); } catch (_) {} }, 2500);
  }

  function resolvePosterSrc(posterUrl, isOffline) {
    const raw = String(posterUrl || '').trim();
    if (!raw) return '';
    if (isOffline) {
      return 'https://offline.reanimex.local/poster?url=' + encodeURIComponent(raw);
    }
    return raw;
  }

  function formatMb(bytes) {
    const mb = (Number(bytes) || 0) / (1024 * 1024);
    return mb >= 100 ? Math.round(mb) + ' MB' : mb.toFixed(1) + ' MB';
  }

  function normalizeSnapshot(raw) {
    if (!raw) return { episodes: [], queueCount: 0, queuePaused: false };
    let obj = raw;
    if (typeof raw === 'string') {
      try { obj = JSON.parse(raw); } catch (_) { obj = {}; }
    }
    if (Array.isArray(obj)) {
      return { episodes: obj, queueCount: 0, queuePaused: false };
    }
    const eps = Array.isArray(obj.episodes) ? obj.episodes
      : (Array.isArray(obj.downloads) ? obj.downloads : []);
    return {
      episodes: eps,
      queueCount: Number(obj.queueCount || 0),
      queuePaused: Boolean(obj.queuePaused)
    };
  }

  function getWatchlistStatusMap() {
    if (window.__REANIMEX_WATCHLIST_STATUSES__ && typeof window.__REANIMEX_WATCHLIST_STATUSES__ === 'object') {
      return window.__REANIMEX_WATCHLIST_STATUSES__;
    }
    try {
      if (window.ReAnimeXNative && typeof window.ReAnimeXNative.getWatchlistStatusesJson === 'function') {
        const parsed = JSON.parse(window.ReAnimeXNative.getWatchlistStatusesJson() || '{}');
        if (parsed && typeof parsed === 'object') {
          window.__REANIMEX_WATCHLIST_STATUSES__ = parsed;
          return parsed;
        }
      }
    } catch (_) {}
    return {};
  }

  function resolveCardStatus(slug, title, isSaving) {
    if (isSaving) return { text: 'SAVING...', color: '#38bdf8' };
    const map = getWatchlistStatusMap();
    const sKey = String(slug || '').trim().toLowerCase();
    const tKey = 't:' + String(title || '').trim().toLowerCase().replace(/\s+/g, ' ');
    const raw = (sKey && map[sKey]) || map[tKey] || '';
    const st = String(raw || '').trim().toUpperCase();
    const colorMap = {
      COMPLETED: '#22c55e',
      WATCHING: '#84cc16',
      PLANNING: '#f59e0b',
      PAUSED: '#eab308',
      REWATCHING: '#38bdf8',
      DROPPED: '#f87171'
    };
    if (st && colorMap[st]) {
      return { text: st, color: colorMap[st] };
    }
    return { text: 'SAVED', color: '#84cc16' };
  }

  const state = {
    query: '',
    lang: 'ALL',
    selectedTitle: null,
    lastData: null,
    lastContainer: null,
    lastOpts: null
  };

  function render(container, rawData, opts) {
    if (!container) return;
    ensureStyles();
    state.lastContainer = container;
    if (rawData !== undefined) state.lastData = rawData;
    if (opts) state.lastOpts = opts;
    const cfg = state.lastOpts || {};
    const isOffline = Boolean(cfg.isOffline);
    const snap = normalizeSnapshot(state.lastData);

    const q = state.query.trim().toLowerCase();
    const filtered = snap.episodes.filter((ep) => {
      const lang = String(ep.lang || '').toUpperCase();
      const okLang = state.lang === 'ALL' || lang === state.lang;
      const t = String(ep.title || '').toLowerCase();
      const sl = String(ep.slug || '').toLowerCase();
      const okQ = !q || t.includes(q) || sl.includes(q);
      return okLang && okQ;
    });

    const groupsMap = new Map();
    for (const ep of filtered) {
      const key = String(ep.slug || String(ep.episodeKey || '').split(':')[0] || ep.title || 'Anime').trim();
      if (!groupsMap.has(key)) groupsMap.set(key, []);
      groupsMap.get(key).push(ep);
    }
    const groups = Array.from(groupsMap.entries());

    const iconSearch = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="#6b7280" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="8"/><path d="m21 21-4.3-4.3"/></svg>';
    const iconClose = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M18 6 6 18M6 6l12 12"/></svg>';
    const iconDownload = '<svg width="30" height="30" viewBox="0 0 24 24" fill="none" stroke="#a1a1aa" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>';
    const iconWifiOff = '<svg width="30" height="30" viewBox="0 0 24 24" fill="none" stroke="#a1a1aa" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><line x1="2" y1="2" x2="22" y2="22"/><path d="M8.5 16.5a5 5 0 0 1 7 0"/><path d="M2 8.82a15 15 0 0 1 4.17-2.65"/><path d="M10.66 5c4.01-.36 8.14.9 11.34 3.76"/><path d="M16.85 11.25a10 10 0 0 1 2.22 1.68"/><path d="M5 13a10 10 0 0 1 5.24-2.76"/><line x1="12" y1="20" x2="12.01" y2="20"/></svg>';
    const iconExport = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>';
    const iconTrash = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 6h18"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6"/><path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/></svg>';
    const iconPlay = '<svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor"><polygon points="6 4 20 12 6 20 6 4"/></svg>';

    let gridHtml = '';
    if (groups.length === 0) {
      gridHtml = `
        <div class="rx-dl-empty">
          ${isOffline ? iconWifiOff : iconDownload}
          <div class="rx-dl-empty-title">No downloaded anime found</div>
          <div class="rx-dl-empty-sub">${isOffline ? 'Connect to the internet to download episodes.' : 'Tap Download on any episode to watch offline.'}</div>
        </div>
      `;
    } else {
      const iconPencil = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><path d="M17 3a2.85 2.83 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z"/></svg>';
      const iconCc = '<svg width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="5" width="20" height="14" rx="2"/><path d="M10 10a2 2 0 1 0 0 4M16 10a2 2 0 1 0 0 4"/></svg>';
      const iconMic = '<svg width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><rect x="9" y="2" width="6" height="12" rx="3"/><path d="M5 10v2a7 7 0 0 0 14 0v-2M12 19v3"/></svg>';
      const iconList = '<svg width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><path d="M3 6h14M3 12h10M3 18h7M17 15l4 2.5-4 2.5v-5Z"/></svg>';
      const iconPlayOutline = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="#22c55e" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polygon points="6 4 20 12 6 20 6 4"/></svg>';
      const iconEps = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><line x1="8" y1="6" x2="21" y2="6"/><line x1="8" y1="12" x2="21" y2="12"/><line x1="8" y1="18" x2="21" y2="18"/><line x1="3" y1="6" x2="3.01" y2="6"/><line x1="3" y1="12" x2="3.01" y2="12"/><line x1="3" y1="18" x2="3.01" y2="18"/></svg>';

      gridHtml = '<div class="rx-dl-grid">' + groups.map(([groupKey, eps]) => {
        const sortedEps = eps.slice().sort((a, b) => (parseFloat(a.ep) || 9999) - (parseFloat(b.ep) || 9999));
        const first = sortedEps[0] || {};
        const slug = String(first.slug || String(first.episodeKey || '').split(':')[0] || '');
        const title = String(first.title || slug || groupKey || 'Anime').trim();
        const posterRaw = (eps.find((e) => e.posterUrl) || {}).posterUrl || '';
        const posterSrc = resolvePosterSrc(posterRaw, isOffline);
        const totalBytes = eps.reduce((acc, e) => acc + (Number(e.totalBytes) || 0), 0);
        const initials = title.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0].toUpperCase()).join('') || 'R';
        const isSaving = eps.some((e) => Boolean(e.isDownloading));
        const badge = resolveCardStatus(slug, title, isSaving);

        // Count downloaded Sub & Dub episodes (multi-audio episodes count into BOTH Sub and Dub)
        let subCount = 0;
        let dubCount = 0;
        let totalAnimeEps = 0;
        for (const e of eps) {
          const langL = String(e.lang || '').toLowerCase();
          const hasSub = e.hasSub !== undefined ? Boolean(e.hasSub) : (langL.includes('multi') || langL.includes('sub') || !langL.includes('dub'));
          const hasDub = e.hasDub !== undefined ? Boolean(e.hasDub) : (langL.includes('multi') || langL.includes('dub'));
          if (hasSub) subCount++;
          if (hasDub) dubCount++;
          const tEps = Number(e.totalAnimeEps || 0);
          if (tEps > totalAnimeEps) totalAnimeEps = tEps;
        }
        const totalDisplay = totalAnimeEps > 0 ? totalAnimeEps : eps.length;
        const backBgStyle = posterSrc ? `background-image:url('${escapeHtml(posterSrc).replace(/'/g, '%27')}');` : '';
        const resumeKey = String(first.episodeKey || '');

        return `
          <div class="rx-dl-card" data-rx-card-key="${escapeHtml(groupKey)}">
            <div class="rx-dl-flip-scene">
              <div class="rx-dl-flip-inner">
                <!-- FRONT FACE -->
                <div class="rx-dl-face rx-dl-front" data-rx-open-group="${escapeHtml(groupKey)}">
                  ${posterSrc
                    ? `<img src="${escapeHtml(posterSrc)}" alt="${escapeHtml(title)}" loading="lazy" onerror="this.style.display='none';this.nextElementSibling.style.display='flex'" /><div class="rx-dl-poster-fallback" style="display:none">${escapeHtml(initials)}</div>`
                    : `<div class="rx-dl-poster-fallback">${escapeHtml(initials)}</div>`}
                  <div class="rx-dl-vignette"></div>
                  <span class="rx-dl-status-pill" style="color:${badge.color};">${escapeHtml(badge.text)}</span>
                  <button class="rx-dl-pencil-btn" type="button" title="Manage" data-rx-flip-card="${escapeHtml(groupKey)}">${iconPencil}</button>
                  <div class="rx-dl-ep-pill">
                    <span class="rx-dl-ep-seg ${subCount === 0 ? 'dim' : ''}">${iconCc}<span>${subCount}</span></span>
                    <span class="rx-dl-ep-div">/</span>
                    <span class="rx-dl-ep-seg ${dubCount === 0 ? 'dim' : ''}">${iconMic}<span>${dubCount}</span></span>
                    <span class="rx-dl-ep-div">/</span>
                    <span class="rx-dl-ep-seg">${iconList}<span>${totalDisplay}</span></span>
                  </div>
                </div>
                <!-- BACK FACE (Native 3D flipped menu) -->
                <div class="rx-dl-face rx-dl-back">
                  <div class="rx-dl-back-blur" style="${backBgStyle}"></div>
                  <div class="rx-dl-back-scrim"></div>
                  <div class="rx-dl-back-content">
                    <div class="rx-dl-back-head">
                      <span class="rx-dl-back-lbl">MANAGE</span>
                      <button class="rx-dl-close-btn" type="button" title="Close" data-rx-unflip-card="${escapeHtml(groupKey)}">${iconClose}</button>
                    </div>
                    <div class="rx-dl-back-menu">
                      <button class="rx-dl-mrow primary" type="button" data-rx-resume-ep="${escapeHtml(resumeKey)}" data-rx-series-title="${escapeHtml(title)}">${iconPlayOutline}<span>Resume</span></button>
                      <button class="rx-dl-mrow" type="button" data-rx-open-episodes="${escapeHtml(groupKey)}">${iconEps}<span>Episodes (${eps.length})</span></button>
                      <button class="rx-dl-mrow" type="button" data-rx-export-series="${escapeHtml(slug)}" data-rx-series-title="${escapeHtml(title)}">${iconExport}<span>Export MKV</span></button>
                      <button class="rx-dl-mrow danger" type="button" data-rx-delete-series="${escapeHtml(title)}">${iconTrash}<span class="rx-del-lbl">Delete All</span></button>
                    </div>
                    <div class="rx-dl-back-meta">
                      <span>Ep ${escapeHtml(first.ep || '1')}</span>
                      <span>${formatMb(totalBytes)}</span>
                    </div>
                  </div>
                </div>
              </div>
            </div>
            <div class="rx-dl-card-footer">
              <div class="rx-dl-card-title">
                <span class="rx-dl-status-dot" style="background:${badge.color};"></span>
                <span style="overflow:hidden;text-overflow:ellipsis;">${escapeHtml(title)}</span>
              </div>
              <div class="rx-dl-card-sub">
                <span>${eps.length} saved</span>
                <span>${formatMb(totalBytes)}</span>
              </div>
            </div>
          </div>
        `;
      }).join('') + '</div>';
    }

    const queueBtnHtml = snap.queueCount > 0
      ? `<button class="rx-dl-queue-pill" data-rx-toggle-queue="1">${snap.queuePaused ? 'Queue paused' : 'Downloading'} (${snap.queueCount})</button>`
      : '';

    let shell = container.querySelector('.rx-dl-root');
    if (!shell) {
      container.innerHTML = `
        <div class="rx-dl-root">
          <div class="rx-dl-hero">
            <h1 class="rx-dl-title">Downloads</h1>
            <p class="rx-dl-sub" id="rx-dl-sub-el"></p>
            <div class="rx-dl-pillbar">
              <button class="rx-dl-pillbtn" data-rx-tab="watchlist">Watchlist</button>
              <button class="rx-dl-pillbtn active" data-rx-tab="downloads">Downloads</button>
            </div>
          </div>
          <div class="rx-dl-body">
            <div class="rx-dl-toolbar">
              <div class="rx-dl-searchwrap">
                ${iconSearch}
                <input id="rx-dl-search-input" type="text" placeholder="Type to search..." value="${escapeHtml(state.query)}" />
                <button class="rx-dl-clearbtn" id="rx-dl-clear-btn" style="display:none;">${iconClose}</button>
              </div>
              <div class="rx-dl-langbar">
                <button class="rx-dl-langbtn" data-rx-lang="ALL">All</button>
                <button class="rx-dl-langbtn" data-rx-lang="SUB">SUB</button>
                <button class="rx-dl-langbtn" data-rx-lang="DUB">DUB</button>
              </div>
            </div>
            <div class="rx-dl-meta-row" id="rx-dl-meta-slot"></div>
            <div id="rx-dl-grid-slot"></div>
          </div>
        </div>
      `;
      const searchEl = container.querySelector('#rx-dl-search-input');
      if (searchEl) {
        searchEl.addEventListener('input', (e) => {
          state.query = e.target.value;
          render(container, state.lastData, state.lastOpts);
        });
      }
      const clearBtn = container.querySelector('#rx-dl-clear-btn');
      if (clearBtn) {
        clearBtn.addEventListener('click', () => {
          state.query = '';
          const inp = container.querySelector('#rx-dl-search-input');
          if (inp) inp.value = '';
          render(container, state.lastData, state.lastOpts);
        });
      }
      container.querySelectorAll('[data-rx-lang]').forEach((btn) => {
        btn.addEventListener('click', () => {
          state.lang = btn.getAttribute('data-rx-lang') || 'ALL';
          render(container, state.lastData, state.lastOpts);
        });
      });
      const wlBtn = container.querySelector('[data-rx-tab="watchlist"]');
      if (wlBtn) {
        wlBtn.addEventListener('click', () => {
          const liveCfg = state.lastOpts || {};
          const liveOff = (typeof window.__REANIMEX_IS_ONLINE__ === 'boolean')
            ? !window.__REANIMEX_IS_ONLINE__
            : (Boolean(liveCfg.isOffline) && !navigator.onLine);
          if (liveOff) {
            showToast("You're offline — connect to the internet to browse");
          } else if (typeof liveCfg.onCloseToWatchlist === 'function') {
            liveCfg.onCloseToWatchlist();
          } else {
            postBridge('navigateOnlinePath', { path: '/watchlist' });
          }
        });
      }
    }

    const subEl = container.querySelector('#rx-dl-sub-el');
    if (subEl) subEl.textContent = isOffline ? 'Offline mode · Watch your saved anime' : 'Manage and watch your offline anime';
    const clearBtnLive = container.querySelector('#rx-dl-clear-btn');
    if (clearBtnLive) clearBtnLive.style.display = state.query ? 'inline-flex' : 'none';
    const searchLive = container.querySelector('#rx-dl-search-input');
    if (searchLive && document.activeElement !== searchLive && searchLive.value !== state.query) {
      searchLive.value = state.query;
    }
    container.querySelectorAll('[data-rx-lang]').forEach((btn) => {
      btn.classList.toggle('active', (btn.getAttribute('data-rx-lang') || 'ALL') === state.lang);
    });
    const metaSlot = container.querySelector('#rx-dl-meta-slot');
    if (metaSlot) {
      metaSlot.innerHTML = `<div><strong>${groups.length}</strong> anime in downloads</div>${queueBtnHtml}`;
    }
    const gridSlot = container.querySelector('#rx-dl-grid-slot');
    if (gridSlot) {
      gridSlot.innerHTML = gridHtml;
    }

    // Wire dynamic buttons inside meta/grid
    const qBtn = container.querySelector('[data-rx-toggle-queue]');
    if (qBtn) {
      qBtn.addEventListener('click', () => postBridge('toggleDownloadQueuePause', {}));
    }
    const closeAllFlipped = (exceptCard) => {
      container.querySelectorAll('.rx-dl-card.flipped').forEach((el) => {
        if (el !== exceptCard) el.classList.remove('flipped');
      });
      container.querySelectorAll('.rx-dl-mrow.danger.confirming').forEach((btn) => {
        btn.classList.remove('confirming');
        const lbl = btn.querySelector('.rx-del-lbl');
        if (lbl) lbl.textContent = 'Delete All';
      });
    };

    container.querySelectorAll('[data-rx-flip-card]').forEach((btn) => {
      btn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        const card = btn.closest('.rx-dl-card');
        if (!card) return;
        const willFlip = !card.classList.contains('flipped');
        closeAllFlipped(willFlip ? card : null);
        card.classList.toggle('flipped', willFlip);
      });
    });

    container.querySelectorAll('[data-rx-unflip-card]').forEach((btn) => {
      btn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        closeAllFlipped(null);
      });
    });

    container.querySelectorAll('[data-rx-resume-ep]').forEach((btn) => {
      btn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        const epKey = btn.getAttribute('data-rx-resume-ep') || '';
        closeAllFlipped(null);
        if (epKey) {
          postBridge('openOfflinePlayer', { episodeKey: epKey });
        }
      });
    });

    container.querySelectorAll('[data-rx-open-episodes]').forEach((btn) => {
      btn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        const title = btn.getAttribute('data-rx-open-episodes') || '';
        closeAllFlipped(null);
        state.selectedTitle = title;
        renderEpisodeSheet(snap.episodes, isOffline, iconPlay, iconExport, iconTrash);
      });
    });

    container.querySelectorAll('[data-rx-export-series]').forEach((btn) => {
      btn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        const slug = btn.getAttribute('data-rx-export-series') || '';
        const title = btn.getAttribute('data-rx-series-title') || '';
        closeAllFlipped(null);
        postBridge('exportSeriesDownload', { slug, title });
        showToast('Exporting ' + (title || 'series') + '...');
      });
    });

    container.querySelectorAll('[data-rx-delete-series]').forEach((btn) => {
      btn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        const title = btn.getAttribute('data-rx-delete-series') || '';
        if (!btn.classList.contains('confirming')) {
          btn.classList.add('confirming');
          const lbl = btn.querySelector('.rx-del-lbl');
          if (lbl) lbl.textContent = 'Tap to Confirm';
          showToast('Tap "Tap to Confirm" to delete ' + title);
          return;
        }
        closeAllFlipped(null);
        postBridge('deleteSeriesDownload', { title });
        showToast('Deleted ' + title);
      });
    });

    container.querySelectorAll('[data-rx-open-group]').forEach((front) => {
      front.addEventListener('click', () => {
        const card = front.closest('.rx-dl-card');
        if (card && card.classList.contains('flipped')) return;
        state.selectedTitle = front.getAttribute('data-rx-open-group');
        renderEpisodeSheet(snap.episodes, isOffline, iconPlay, iconExport, iconTrash);
      });
    });

    if (state.selectedTitle) {
      renderEpisodeSheet(snap.episodes, isOffline, iconPlay, iconExport, iconTrash);
    }
  }

  function renderEpisodeSheet(allEpisodes, isOffline, iconPlay, iconExport, iconTrash) {
    const existing = document.getElementById('rx-dl-sheet-backdrop');
    if (existing) existing.remove();
    if (!state.selectedTitle) return;
    const chosen = allEpisodes
      .filter((e) => String(e.slug || String(e.episodeKey || '').split(':')[0] || e.title || 'Anime').trim() === state.selectedTitle)
      .sort((a, b) => (parseFloat(a.ep) || 9999) - (parseFloat(b.ep) || 9999));
    if (!chosen.length) {
      state.selectedTitle = null;
      return;
    }
    const first = chosen[0];
    const displayTitle = String(first.title || first.slug || state.selectedTitle || 'Anime').trim();
    const slug = String(first.slug || String(first.episodeKey || '').split(':')[0] || '');
    const posterRaw = (chosen.find((e) => e.posterUrl) || {}).posterUrl || '';
    const posterSrc = resolvePosterSrc(posterRaw, isOffline);
    const totalBytes = chosen.reduce((acc, e) => acc + (Number(e.totalBytes) || 0), 0);

    const backdrop = document.createElement('div');
    backdrop.id = 'rx-dl-sheet-backdrop';
    backdrop.className = 'rx-dl-sheet-backdrop';
    backdrop.innerHTML = `
      <div class="rx-dl-sheet">
        <div class="rx-dl-sheet-handle"></div>
        <div class="rx-dl-sheet-head">
          ${posterSrc ? `<img class="rx-dl-sheet-poster" src="${escapeHtml(posterSrc)}" alt="" />` : ''}
          <div style="flex:1;min-width:0;">
            <div style="font-size:15px;font-weight:700;color:#fff;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">${escapeHtml(displayTitle)}</div>
            <div style="font-size:11.5px;color:#9ca3af;margin-top:2px;">${chosen.length} episode${chosen.length === 1 ? '' : 's'} · ${formatMb(totalBytes)}</div>
          </div>
          <button class="rx-dl-btn primary" id="rx-sheet-export-all">Export All</button>
        </div>
        <div class="rx-dl-sheet-list">
          ${chosen.map((ep) => `
            <div class="rx-dl-ep-row">
              <button class="rx-dl-ep-play" data-rx-play="${escapeHtml(ep.episodeKey)}">${iconPlay}</button>
              <div style="flex:1;min-width:0;cursor:pointer;" data-rx-play="${escapeHtml(ep.episodeKey)}">
                <div style="font-size:13px;font-weight:600;color:#f4f4f5;">Episode ${escapeHtml(ep.ep || '1')}</div>
                <div style="font-size:11px;color:#9ca3af;">${escapeHtml(String(ep.lang || 'sub').toUpperCase())} · ${formatMb(ep.totalBytes)}</div>
              </div>
              <button class="rx-dl-iconbtn" title="Export episode" data-rx-export-ep="${escapeHtml(ep.episodeKey)}">${iconExport}</button>
              <button class="rx-dl-iconbtn danger" title="Delete episode" data-rx-delete-ep="${escapeHtml(ep.episodeKey)}">${iconTrash}</button>
            </div>
          `).join('')}
        </div>
      </div>
    `;
    backdrop.addEventListener('click', (ev) => {
      if (ev.target === backdrop) {
        state.selectedTitle = null;
        backdrop.remove();
      }
    });
    const expAll = backdrop.querySelector('#rx-sheet-export-all');
    if (expAll) {
      expAll.addEventListener('click', () => {
        postBridge('exportSeriesDownload', { slug, title: state.selectedTitle });
        showToast('Exporting all episodes...');
      });
    }
    backdrop.querySelectorAll('[data-rx-play]').forEach((el) => {
      el.addEventListener('click', () => {
        const ek = el.getAttribute('data-rx-play') || '';
        state.selectedTitle = null;
        backdrop.remove();
        postBridge('openOfflinePlayer', { episodeKey: ek });
      });
    });
    backdrop.querySelectorAll('[data-rx-export-ep]').forEach((el) => {
      el.addEventListener('click', (ev) => {
        ev.stopPropagation();
        const ek = el.getAttribute('data-rx-export-ep') || '';
        postBridge('exportEpisodeDownload', { episodeKey: ek });
        showToast('Exporting episode...');
      });
    });
    backdrop.querySelectorAll('[data-rx-delete-ep]').forEach((el) => {
      el.addEventListener('click', (ev) => {
        ev.stopPropagation();
        const ek = el.getAttribute('data-rx-delete-ep') || '';
        const epObj = chosen.find((x) => x.episodeKey === ek);
        const epLabel = epObj ? ('Episode ' + (epObj.ep || '1')) : 'this episode';
        const epSize = epObj ? (' (' + formatMb(epObj.totalBytes) + ')') : '';
        showDeleteConfirm(
          'Delete ' + epLabel + '?',
          'Remove ' + state.selectedTitle + ' · ' + epLabel + epSize + ' from offline storage?',
          () => {
            postBridge('deleteEpisodeDownload', { episodeKey: ek });
            showToast('Deleted ' + epLabel);
          }
        );
      });
    });

    // Slide-down-to-dismiss & slide-up-to-expand + background scroll lock
    const sheetEl = backdrop.querySelector('.rx-dl-sheet');
    const listEl = backdrop.querySelector('.rx-dl-sheet-list');
    if (listEl) {
      listEl.style.overscrollBehavior = 'contain';
      listEl.style.touchAction = 'pan-y';
    }
    backdrop.addEventListener('touchmove', (ev) => {
      if (!listEl || !listEl.contains(ev.target)) {
        if (ev.cancelable) ev.preventDefault();
      }
    }, { passive: false });
    if (sheetEl) {
      let startY = null;
      let startX = null;
      let deltaY = 0;
      let draggingSheet = false;
      let startedInHeader = false;
      const onStart = (ev) => {
        if (!ev.touches || ev.touches.length !== 1) return;
        const tgt = ev.target instanceof Element ? ev.target : null;
        startedInHeader = !!(tgt && tgt.closest('.rx-dl-sheet-handle, .rx-dl-sheet-head'));
        const atListTop = !listEl || listEl.scrollTop <= 1;
        if (!startedInHeader && !atListTop) {
          startY = null;
          draggingSheet = false;
          return;
        }
        startY = ev.touches[0].clientY;
        startX = ev.touches[0].clientX;
        deltaY = 0;
        draggingSheet = false;
        sheetEl.style.transition = 'none';
      };
      const onMove = (ev) => {
        if (startY === null || !ev.touches || ev.touches.length !== 1) return;
        const curY = ev.touches[0].clientY;
        const curX = ev.touches[0].clientX;
        const dy = curY - startY;
        const dx = curX - startX;
        if (!draggingSheet) {
          if (Math.abs(dy) < 6) return;
          if (Math.abs(dx) > Math.abs(dy) * 1.3) {
            startY = null;
            return;
          }
          if (startedInHeader || (dy > 0 && (!listEl || listEl.scrollTop <= 1))) {
            draggingSheet = true;
          } else {
            startY = null;
            return;
          }
        }
        deltaY = dy;
        if (ev.cancelable) ev.preventDefault();
        if (deltaY > 0) {
          sheetEl.style.transform = 'translateY(' + Math.min(deltaY, 480) + 'px)';
        } else {
          const lift = Math.max(deltaY * 0.25, -36);
          sheetEl.style.transform = 'translateY(' + lift + 'px)';
        }
      };
      const onEnd = () => {
        if (startY === null) return;
        sheetEl.style.transition = 'transform 180ms ease';
        if (draggingSheet && deltaY > 75) {
          if (sheetEl.classList.contains('rx-expanded') && deltaY < 160) {
            sheetEl.classList.remove('rx-expanded');
            sheetEl.style.transform = '';
          } else {
            sheetEl.style.transform = 'translateY(100%)';
            setTimeout(() => {
              state.selectedTitle = null;
              backdrop.remove();
            }, 170);
          }
        } else if (draggingSheet && deltaY < -40) {
          sheetEl.classList.add('rx-expanded');
          sheetEl.style.transform = '';
        } else {
          sheetEl.style.transform = '';
        }
        startY = null;
        startX = null;
        draggingSheet = false;
      };
      sheetEl.addEventListener('touchstart', onStart, { passive: true });
      sheetEl.addEventListener('touchmove', onMove, { passive: false });
      sheetEl.addEventListener('touchend', onEnd, { passive: true });
      sheetEl.addEventListener('touchcancel', onEnd, { passive: true });
    }

    document.body.appendChild(backdrop);
  }

  function showDeleteConfirm(title, message, onConfirm) {
    const prev = document.getElementById('rx-dl-confirm-backdrop');
    if (prev) prev.remove();
    const wrap = document.createElement('div');
    wrap.id = 'rx-dl-confirm-backdrop';
    wrap.className = 'rx-dl-confirm-backdrop';
    wrap.innerHTML = `
      <div class="rx-dl-confirm-box">
        <div class="rx-dl-confirm-title">${escapeHtml(title)}</div>
        <div class="rx-dl-confirm-msg">${escapeHtml(message)}</div>
        <div class="rx-dl-confirm-actions">
          <button class="rx-dl-btn" id="rx-confirm-cancel">Cancel</button>
          <button class="rx-dl-btn danger" id="rx-confirm-delete">Delete</button>
        </div>
      </div>
    `;
    const close = () => wrap.remove();
    wrap.addEventListener('click', (ev) => { if (ev.target === wrap) close(); });
    wrap.querySelector('#rx-confirm-cancel').addEventListener('click', close);
    wrap.querySelector('#rx-confirm-delete').addEventListener('click', () => {
      close();
      if (typeof onConfirm === 'function') onConfirm();
    });
    document.body.appendChild(wrap);
  }

  window.__REANIMEX_RENDER_DOWNLOADS__ = render;
  window.__REANIMEX_DOWNLOADS_TOAST__ = showToast;
})();
