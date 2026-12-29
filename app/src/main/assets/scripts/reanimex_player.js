(function () {
  'use strict';
  // Safe window.Notification shim for Android WebView (prevents ReferenceError on Re:ANIME watchlist updates)
  try {
    if (typeof window.Notification === 'undefined') {
      window.Notification = { permission: 'denied', requestPermission: () => Promise.resolve('denied') };
    }
  } catch (_) {}

  // =========================================================================
  // PASSIVE BROWSER-DEVTOOLS COLLECTOR (Network / Console / DOM / CSS / Storage / Perf)
  // =========================================================================
  if (!window.__reanimexDevTools) {
    const netLog = [];
    const conLog = [];
    const timelineLog = [];
    let isRecording = false;
    let recStartMs = 0;
    const MAX_TIMELINE = 180;
    const pushTimeline = (type, detail) => {
      const active = isRecording || Boolean(window.__reanimexRecordingActive);
      if (!active) return;
      const entry = { tMs: Math.round(performance.now() - (recStartMs || performance.timeOrigin)), type, detail, page: location.pathname + location.search };
      timelineLog.push(entry);
      if (timelineLog.length > MAX_TIMELINE) timelineLog.shift();
      try {
        if (typeof window.__reanimexForwardTimeline === 'function') {
          window.__reanimexForwardTimeline(entry);
        }
      } catch (_) {}
    };
    // Hook SPA history changes & clicks for timeline recording
    try {
      const origPush = history.pushState;
      const origRepl = history.replaceState;
      history.pushState = function(st, title, url) {
        pushTimeline('pushState', { from: location.href, to: String(url || '') });
        return origPush.apply(this, arguments);
      };
      history.replaceState = function(st, title, url) {
        pushTimeline('replaceState', { from: location.href, to: String(url || '') });
        return origRepl.apply(this, arguments);
      };
      window.addEventListener('popstate', () => pushTimeline('popstate', { url: location.href }));
      document.addEventListener('click', (ev) => {
        if (!isRecording) return;
        const el = ev.target instanceof Element ? ev.target.closest('a, button, [role="button"]') || ev.target : null;
        if (!el) return;
        pushTimeline('click', {
          tag: el.tagName,
          cls: String(el.className || '').slice(0, 80),
          href: el.getAttribute && el.getAttribute('href') || undefined,
          text: (el.textContent || '').trim().slice(0, 50)
        });
      }, true);
    } catch (_) {}
    const MAX_NET = 60;
    const MAX_CON = 80;
    const pushNet = (entry) => {
      netLog.push(entry);
      if (netLog.length > MAX_NET) netLog.shift();
    };
    const pushCon = (level, args) => {
      try {
        const msg = Array.from(args).map((a) => {
          if (typeof a === 'string') return a;
          try { return JSON.stringify(a); } catch (_) { return String(a); }
        }).join(' ').slice(0, 400);
        conLog.push({ t: Date.now(), level, msg });
        if (conLog.length > MAX_CON) conLog.shift();
      } catch (_) {}
    };

    // Hook fetch
    try {
      const origFetch = window.fetch;
      if (typeof origFetch === 'function') {
        window.fetch = function(input, init) {
          try {
            const reqUrl = typeof input === 'string' ? input : (input && input.url) || '';
            if (/\.(vtt|ass|srt|sup)(\?|#|$)/i.test(reqUrl) && !/thumb|sprite|storyboard/i.test(reqUrl)) {
              const absSub = new URL(reqUrl, location.href).href;
              if (window.top && window.top !== window) {
                window.top.postMessage({ type: 'REANIMEX_SUBTITLE_URL', url: absSub, referer: location.href }, '*');
              } else {
                sendOriginScopedBridge('saveEpisodeSubtitleUrl', { episodeKey: getWatchEpisodeKey(), url: absSub, referer: location.href });
              }
            }
          } catch (_) {}
          const started = performance.now();
          const url = typeof input === 'string' ? input : (input && input.url) || '';
          const method = (init && init.method) || (input && input.method) || 'GET';
          return origFetch.apply(this, arguments).then((res) => {
            const ms = Math.round(performance.now() - started);
            const ct = (res.headers && res.headers.get('content-type')) || '';
            const rec = { t: Date.now(), kind: 'fetch', method, url: String(url).slice(0, 300), status: res.status, ms, contentType: ct.slice(0, 80) };
            pushNet(rec);
            pushTimeline('fetch', { method, url: String(url).slice(0, 160), status: res.status, ms });
            const isJsonCt = /json/i.test(ct);
            const isWsTicket = String(url).includes('/api/v1/user/ws-ticket') && !String(url).includes('scope=watch');
            const shouldReadBody = (isRecording ? /json|text|javascript|xml/i.test(ct) : (isJsonCt || isWsTicket)) && !/\.m3u8|\.ts/i.test(url);
            if (shouldReadBody) {
              try {
                res.clone().text().then((body) => {
                  if (isRecording) rec.preview = String(body || '').slice(0, 260);
                  // Sniff ALL subtitle tracks + intro/outro {start, end} from stream source JSON
                  if (/json/i.test(ct) && body && (body.includes('"tracks"') || body.includes('"subtitles"') || body.includes('"intro"') || body.includes('"available_fonts"'))) {
                    try {
                      const j = JSON.parse(body);
                      const root = (j && (j.data || j)) || null;
                      if (root && typeof root === 'object') {
                        const rawTracks = Array.isArray(root.tracks) ? root.tracks : (Array.isArray(root.subtitles) ? root.subtitles : []);
                        const captionTracks = rawTracks
                          .filter((t) => t && (t.file || t.url) && !/thumb|sprite|storyboard/i.test(String(t.kind || t.label || t.file || t.url)))
                          .map((t) => ({
                            url: new URL(String(t.file || t.url), location.href).href,
                            label: String(t.label || t.lang || 'Subtitles').slice(0, 40)
                          }));
                        const introObj = root.intro && typeof root.intro === 'object' ? root.intro : null;
                        const outroObj = root.outro && typeof root.outro === 'object' ? root.outro : null;
                        const introStart = introObj && Number.isFinite(Number(introObj.start)) ? Number(introObj.start) : -1;
                        const introEnd = introObj && Number.isFinite(Number(introObj.end)) ? Number(introObj.end) : -1;
                        const outroStart = outroObj && Number.isFinite(Number(outroObj.start)) ? Number(outroObj.start) : -1;
                        const outroEnd = outroObj && Number.isFinite(Number(outroObj.end)) ? Number(outroObj.end) : -1;
                        const rawFonts = Array.isArray(root.available_fonts) ? root.available_fonts
                          : (Array.isArray(root.fonts) ? root.fonts : (Array.isArray(j && j.fonts) ? j.fonts : []));
                        const fontUrls = [];
                        for (const f of rawFonts) {
                          const fu = typeof f === 'string' ? f : (f && (f.url || f.file || f.src));
                          if (typeof fu === 'string') {
                            try {
                              const absFont = new URL(fu, location.href).href;
                              if (/^https?:\/\//i.test(absFont) && /\.(ttf|otf|woff2?)(\?|$)/i.test(absFont) && !fontUrls.includes(absFont)) {
                                fontUrls.push(absFont);
                              }
                            } catch (_) {}
                          }
                        }
                        if (captionTracks.length || fontUrls.length || introStart >= 0 || outroStart >= 0) {
                          const msg = { type: 'REANIMEX_STREAM_EXTRAS', tracks: captionTracks, fonts: fontUrls, introStart, introEnd, outroStart, outroEnd, referer: location.href };
                          if (window.top && window.top !== window) {
                            window.top.postMessage(msg, '*');
                          } else {
                            sendOriginScopedBridge('saveEpisodeStreamExtras', Object.assign({ episodeKey: getWatchEpisodeKey() }, msg));
                          }
                        }
                      }
                    } catch (_) {}
                  }
                  // Passively detect logged-in Re:ANIME user profile (username + avatar) from ws-ticket
                  if (String(url).includes('/api/v1/user/ws-ticket') && !String(url).includes('scope=watch')) {
                    try {
                      const j = JSON.parse(body);
                      const tk = String(j && j.ticket || '');
                      const parts = tk.split('|');
                      if (parts.length >= 3 && parts[0]) {
                        const uname = atob(parts[0].replace(/-/g, '+').replace(/_/g, '/'));
                        const avUrl = parts[2] ? atob(parts[2].replace(/-/g, '+').replace(/_/g, '/')) : '';
                        if (uname && typeof window.__reanimexReportProfile === 'function') {
                          window.__reanimexReportProfile(uname, avUrl);
                        }
                      }
                    } catch (_) {}
                  }
                }).catch(() => {});
              } catch (_) {}
            }
            return res;
          }).catch((err) => {
            pushNet({ t: Date.now(), kind: 'fetch', method, url: String(url).slice(0, 300), status: 0, ms: Math.round(performance.now() - started), error: String(err && err.message || err).slice(0, 120) });
            throw err;
          });
        };
      }
    } catch (_) {}

    // Hook XMLHttpRequest
    try {
      const origOpen = XMLHttpRequest.prototype.open;
      const origSend = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open = function(method, url) {
        this.__rxNet = { method: String(method || 'GET'), url: String(url || '').slice(0, 300) };
        return origOpen.apply(this, arguments);
      };
      XMLHttpRequest.prototype.send = function() {
        const started = performance.now();
        this.addEventListener('loadend', () => {
          try {
            const info = this.__rxNet || { method: 'GET', url: '' };
            const ct = this.getResponseHeader('content-type') || '';
            const preview = isRecording && (this.responseType === '' || this.responseType === 'text') && /json|text/i.test(ct)
              ? String(this.responseText || '').slice(0, 220) : '';
            pushNet({ t: Date.now(), kind: 'xhr', method: info.method, url: info.url, status: this.status, ms: Math.round(performance.now() - started), contentType: ct.slice(0, 80), preview });
          } catch (_) {}
        }, { once: true });
        return origSend.apply(this, arguments);
      };
    } catch (_) {}

    // Hook console & errors
    ['log', 'warn', 'error'].forEach((lvl) => {
      try {
        const orig = console[lvl];
        if (typeof orig === 'function') {
          console[lvl] = function() {
            pushCon(lvl, arguments);
            return orig.apply(this, arguments);
          };
        }
      } catch (_) {}
    });
    window.addEventListener('error', (ev) => {
      pushCon('uncaught', [ev.message || 'Error', ev.filename ? `${ev.filename}:${ev.lineno}` : '']);
    });
    window.addEventListener('unhandledrejection', (ev) => {
      pushCon('rejection', [ev.reason && ev.reason.message ? ev.reason.message : String(ev.reason)]);
    });

    const inspectEl = (el) => {
      if (!el) return null;
      const r = el.getBoundingClientRect();
      const cs = getComputedStyle(el);
      return {
        tag: el.tagName,
        id: el.id || undefined,
        cls: String(el.className || '').slice(0, 140),
        x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height),
        bg: cs.backgroundColor, color: cs.color, border: cs.border, radius: cs.borderRadius,
        font: `${cs.fontWeight} ${cs.fontSize} ${cs.fontFamily.split(',')[0]}`,
        zIndex: cs.zIndex, position: cs.position
      };
    };

    const captureCategories = (catsSet) => {
      const wantAll = !catsSet || catsSet.size === 0 || catsSet.has('all');
      const has = (k) => wantAll || catsSet.has(k);
      const out = {
        url: location.href,
        isTop: window.top === window,
        capturedAt: new Date().toISOString(),
        viewport: { w: window.innerWidth, h: window.innerHeight, dpr: window.devicePixelRatio || 1 }
      };

      if (has('dom')) {
        const toasts = [];
        document.querySelectorAll('[data-sonner-toaster], [data-sonner-toast], [role="status"], [role="alert"], [aria-live], .toaster, .toast').forEach((el) => {
          if (toasts.length < 8) {
            toasts.push({ meta: inspectEl(el), html: (el.outerHTML || '').slice(0, 900) });
          }
        });
        // Also scan fixed elements near bottom-right (catches custom Svelte/Tailwind toasts)
        if (toasts.length === 0) {
          document.querySelectorAll('div, section, ol, aside').forEach((el) => {
            if (toasts.length >= 6) return;
            const cs = getComputedStyle(el);
            if (cs.position !== 'fixed') return;
            const r = el.getBoundingClientRect();
            if (r.width > 60 && r.height > 20 && r.height < 140 && r.bottom > window.innerHeight * 0.6) {
              toasts.push({ meta: inspectEl(el), html: (el.outerHTML || '').slice(0, 900) });
            }
          });
        }
        const tb = document.querySelector('.tb-group');
        const epCards = Array.from(document.querySelectorAll('a[href*="/watch/"]')).slice(0, 3).map((el) => ({
          meta: inspectEl(el),
          href: el.getAttribute('href'),
          html: (el.outerHTML || '').slice(0, 600)
        }));
        out.dom = {
          title: document.title,
          toasts,
          watchActionRow: inspectEl(tb),
          watchActionHtml: tb ? tb.outerHTML.slice(0, 1200) : '',
          sampleEpisodeNodes: epCards,
          iframes: Array.from(document.querySelectorAll('iframe')).map((f) => ({ src: f.src, rect: inspectEl(f) }))
        };
      }

      if (has('css')) {
        const rootVars = {};
        try {
          const rs = getComputedStyle(document.documentElement);
          for (let i = 0; i < document.styleSheets.length; i++) {
            try {
              const rules = document.styleSheets[i].cssRules || [];
              for (let j = 0; j < rules.length; j++) {
                const st = rules[j].style;
                if (!st) continue;
                for (let k = 0; k < st.length; k++) {
                  const prop = st[k];
                  if (prop && prop.startsWith('--') && !(prop in rootVars) && Object.keys(rootVars).length < 80) {
                    const v = rs.getPropertyValue(prop).trim();
                    if (v) rootVars[prop] = v;
                  }
                }
              }
            } catch (_) {}
          }
        } catch (_) {}
        const sheets = Array.from(document.styleSheets || []).map((s) => s.href || '(inline)').slice(0, 20);
        out.css = {
          bodyBg: getComputedStyle(document.body).backgroundColor,
          bodyColor: getComputedStyle(document.body).color,
          bodyFont: getComputedStyle(document.body).fontFamily,
          rootVariables: rootVars,
          stylesheets: sheets
        };
      }

      if (has('network')) {
        const resources = (performance.getEntriesByType && performance.getEntriesByType('resource') || [])
          .slice(-30)
          .map((e) => ({ name: String(e.name).slice(0, 220), type: e.initiatorType, ms: Math.round(e.duration) }));
        out.network = {
          apiCalls: netLog.slice(-40),
          recentResources: resources
        };
      }

      if (has('console')) {
        out.console = conLog.slice(-60);
      }

      if (has('storage')) {
        const redactKey = (k) => /token|auth|session|cookie|pass|secret|jwt|key/i.test(k);
        const ls = {};
        try {
          for (let i = 0; i < Math.min(localStorage.length, 40); i++) {
            const k = localStorage.key(i);
            const v = localStorage.getItem(k) || '';
            ls[k] = redactKey(k) ? `[REDACTED len=${v.length}]` : v.slice(0, 120);
          }
        } catch (_) {}
        const ss = {};
        try {
          for (let i = 0; i < Math.min(sessionStorage.length, 25); i++) {
            const k = sessionStorage.key(i);
            const v = sessionStorage.getItem(k) || '';
            ss[k] = redactKey(k) ? `[REDACTED len=${v.length}]` : v.slice(0, 120);
          }
        } catch (_) {}
        const cookieNames = (document.cookie || '').split(';').map((c) => c.trim().split('=')[0]).filter(Boolean);
        out.storage = { localStorage: ls, sessionStorage: ss, cookieNames };
      }

      if (has('perf')) {
        const nav = (performance.getEntriesByType && performance.getEntriesByType('navigation') || [])[0];
        const mem = performance.memory ? {
          usedMB: Math.round(performance.memory.usedJSHeapSize / 1048576),
          totalMB: Math.round(performance.memory.totalJSHeapSize / 1048576)
        } : null;
        out.perf = {
          domNodes: document.querySelectorAll('*').length,
          domContentLoadedMs: nav ? Math.round(nav.domContentLoadedEventEnd) : null,
          loadEventMs: nav ? Math.round(nav.loadEventEnd) : null,
          jsHeap: mem
        };
      }

      if (has('timeline')) {
        out.timeline = {
          recordingActive: isRecording,
          eventCount: timelineLog.length,
          events: timelineLog.slice(-150)
        };
      }
      return out;
    };

    window.__reanimexDevTools = {
      netLog, conLog, timelineLog, captureCategories,
      startRecording: () => {
        timelineLog.length = 0;
        recStartMs = performance.now();
        isRecording = true;
        pushTimeline('record_start', { url: location.href });
        return true;
      },
      stopRecording: () => {
        pushTimeline('record_stop', { url: location.href });
        isRecording = false;
        return timelineLog.length;
      }
    };
    window.__reanimexCaptureDevTools = (catsCsv) => {
      const set = new Set(String(catsCsv || 'all').split(',').map((s) => s.trim().toLowerCase()).filter(Boolean));
      return JSON.stringify(captureCategories(set));
    };
  }

  if (window.__REANIMEX_PLAYER_READY__) return;
  window.__REANIMEX_PLAYER_READY__ = true;

  const log = (msg) => { try { window.ReAnimeXLog?.log('PLAYER', String(msg)); } catch (_) {} };
  const logErr = (msg) => { try { window.ReAnimeXLog?.error('PLAYER', String(msg)); } catch (_) {} };

  const baseCfg = window.__REANIMEX_CONFIG__ || { bufferBoost: true, preloadMode: 'manual', manualMinutes: 5 };

  // Hook JSON.parse so decrypted flixcloud / embed player payloads expose ALL subtitle tracks & intro/outro
  (function installDecryptedSubtitleHook() {
    try {
      if (window.__REANIMEX_JSON_SUB_HOOK__) return;
      window.__REANIMEX_JSON_SUB_HOOK__ = true;
      const origJsonParse = JSON.parse;
      let lastSubSig = '';
      const collectSubsFromObj = (node, depth, out, seenUrls, meta) => {
        if (!node || typeof node !== 'object' || depth > 4) return;
        if (Array.isArray(node)) {
          for (let i = 0; i < node.length; i++) {
            const item = node[i];
            if (item && typeof item === 'object' && !Array.isArray(item)) {
              const rawUrl = String(item.file || item.url || item.src || '').trim();
              const kindStr = String(item.kind || item.type || item.label || '').toLowerCase();
              if (rawUrl && /^https?:\/\//i.test(rawUrl) &&
                  !/thumb|sprite|storyboard|\.bif(\?|$)/i.test(kindStr + ' ' + rawUrl) &&
                  (/\.(ass|vtt|srt|sup)(\?|$)/i.test(rawUrl) || /\/subtitles?\//i.test(rawUrl) || /caption|subtitle/i.test(kindStr))) {
                if (!seenUrls.has(rawUrl)) {
                  seenUrls.add(rawUrl);
                  const lbl = String(item.label || item.name || item.lang || item.language || ('Subtitles ' + (out.length + 1))).trim().slice(0, 40);
                  out.push({ url: rawUrl, label: lbl || ('Subtitles ' + (out.length + 1)) });
                }
              }
            }
            if (depth < 3) collectSubsFromObj(item, depth + 1, out, seenUrls, meta);
          }
          return;
        }
        const readRange = (obj) => {
          if (!obj || typeof obj !== 'object') return null;
          const s = Number(obj.start ?? obj.from ?? obj.startTime ?? obj.begin ?? obj.at);
          const e = Number(obj.end ?? obj.to ?? obj.endTime ?? obj.stop);
          if (Number.isFinite(s) && s >= 0 && Number.isFinite(e) && e > s) return { s, e };
          return null;
        };
        const introObj = (node.intro && typeof node.intro === 'object') ? node.intro
          : ((node.opening && typeof node.opening === 'object') ? node.opening
            : ((node.op && typeof node.op === 'object') ? node.op : null));
        const introR = readRange(introObj);
        if (introR) {
          meta.introStart = introR.s;
          meta.introEnd = introR.e;
        }
        const outroObj = (node.outro && typeof node.outro === 'object') ? node.outro
          : ((node.ending && typeof node.ending === 'object') ? node.ending
            : ((node.ed && typeof node.ed === 'object') ? node.ed : null));
        const outroR = readRange(outroObj);
        if (outroR) {
          meta.outroStart = outroR.s;
          meta.outroEnd = outroR.e;
        }
        if (Number.isFinite(Number(node.introStart)) && Number(node.introStart) >= 0 && Number.isFinite(Number(node.introEnd)) && Number(node.introEnd) > Number(node.introStart)) {
          meta.introStart = Number(node.introStart);
          meta.introEnd = Number(node.introEnd);
        }
        if (Number.isFinite(Number(node.outroStart)) && Number(node.outroStart) >= 0 && Number.isFinite(Number(node.outroEnd)) && Number(node.outroEnd) > Number(node.outroStart)) {
          meta.outroStart = Number(node.outroStart);
          meta.outroEnd = Number(node.outroEnd);
        }
        const skipLists = [node.timestamps, node.skipTimes, node.chapters, node.highlights, node.skips];
        for (let si = 0; si < skipLists.length; si++) {
          const arr = skipLists[si];
          if (!Array.isArray(arr)) continue;
          for (let ai = 0; ai < arr.length; ai++) {
            const it = arr[ai];
            if (!it || typeof it !== 'object') continue;
            const kind = String(it.type || it.skipType || it.name || it.title || it.label || it.text || '').toLowerCase();
            const r = readRange(it) || readRange(it.interval);
            if (!r) continue;
            if (/\b(op|opening|intro)\b/.test(kind) || kind === 'op' || kind === 'intro') {
              meta.introStart = r.s;
              meta.introEnd = r.e;
            } else if (/\b(ed|ending|outro)\b/.test(kind) || kind === 'ed' || kind === 'outro') {
              meta.outroStart = r.s;
              meta.outroEnd = r.e;
            }
          }
        }
        const keys = Object.keys(node);
        for (let k = 0; k < keys.length; k++) {
          const v = node[keys[k]];
          if (v && typeof v === 'object') collectSubsFromObj(v, depth + 1, out, seenUrls, meta);
        }
      };
      JSON.parse = function (text, reviver) {
        const parsed = origJsonParse.apply(this, arguments);
        try {
          if (typeof text === 'string' && text.length > 20 &&
              (text.includes('.ass') || text.includes('.vtt') || text.includes('.srt') || text.includes('.sup') || text.includes('.woff') || text.includes('/subtitles') || text.includes('"tracks"') || text.includes('"subtitles"') || text.includes('"available_fonts"') || text.includes('"intro"') || text.includes('"outro"') || text.includes('"opening"') || text.includes('"ending"') || text.includes('"skipTimes"') || text.includes('"timestamps"') || text.includes('"chapters"') || text.includes('"highlights"'))) {
            const out = [];
            const seenUrls = new Set();
            const meta = { introStart: -1, introEnd: -1, outroStart: -1, outroEnd: -1 };
            collectSubsFromObj(parsed, 0, out, seenUrls, meta);
            const mayHaveFont = text.includes('.ttf') || text.includes('.otf') || text.includes('.woff');
            const fontMatches = mayHaveFont ? (text.match(/https?:\/\/[^"'\s<>]+?\.(?:ttf|otf|woff2?)(?:\?[^"'\s<>]*)?/gi) || []) : [];
            const fontUrls = fontMatches.length > 0 ? Array.from(new Set(fontMatches)).slice(0, 16) : [];
            if (out.length > 0 || fontUrls.length > 0 || meta.introStart >= 0 || meta.outroStart >= 0) {
              const sig = out.map(x => x.url).join('|') + '#' + fontUrls.join('|') + '#' + meta.introStart + ':' + meta.outroStart;
              if (sig !== lastSubSig) {
                lastSubSig = sig;
                const msg = {
                  type: 'REANIMEX_STREAM_EXTRAS',
                  tracks: out,
                  fonts: fontUrls,
                  introStart: meta.introStart,
                  introEnd: meta.introEnd,
                  outroStart: meta.outroStart,
                  outroEnd: meta.outroEnd,
                  referer: location.href
                };
                if (window.top && window.top !== window) {
                  window.top.postMessage(msg, '*');
                } else if (window.ReAnimeXBridge && typeof window.ReAnimeXBridge.postMessage === 'function') {
                  window.ReAnimeXBridge.postMessage(JSON.stringify(Object.assign({ action: 'saveEpisodeStreamExtras', episodeKey: '' }, msg)));
                }
              }
            }
          }
        } catch (_) {}
        return parsed;
      };
    } catch (_) {}
  })();

  // =========================================================================
  // 1. WATCH-PAGE ACTION BAR (Main frame on /watch/...):
  //    Mounts "Load Full Ep" + "Keep in Cache (Pin)" right to the left of the
  //    native watch-page action icons row below the player.
  // =========================================================================
  const getWatchEpisodeKey = () => {
    try {
      const m = location.pathname.match(/\/watch\/([^/?#]+)/i);
      if (!m) return '';
      const sp = new URLSearchParams(location.search);
      const ep = String(sp.get('ep') || '1').replace(/^ep/i, '').trim() || '1';
      const lang = (sp.get('lang') || 'sub').toLowerCase();
      const srv = (sp.get('server') || 'HD-1').trim();
      return `${m[1]}:${ep}:${lang}:${srv}`;
    } catch (_) {
      return '';
    }
  };

  const isTrustedSiteOrigin = (origin) => {
    if (!origin || typeof origin !== 'string') return false;
    try {
      const u = new URL(origin);
      if (u.protocol !== 'https:') return false;
      const h = u.hostname.toLowerCase();
      const active = String(baseCfg.activeDomain || '').toLowerCase();
      return h === 'reanime.to' || h.endsWith('.reanime.to') ||
        h === 'reanime.cz' || h.endsWith('.reanime.cz') ||
        (active && (h === active || h.endsWith('.' + active)));
    } catch (_) {
      return false;
    }
  };

  const sendOriginScopedBridge = (action, payload) => {
    try {
      if (window.ReAnimeXBridge && typeof window.ReAnimeXBridge.postMessage === 'function') {
        window.ReAnimeXBridge.postMessage(JSON.stringify(Object.assign({ action }, payload || {})));
        return true;
      }
    } catch (_) {}
    return false;
  };

  if (window.top === window.self) {
    let lastEpKey = '';
    let fullEpQueuedFor = '';
    let cachedPinEp = '';
    let cachedPinState = false;
    let watchMutating = false;
    let watchDebounceTimer = null;

    const WATCH_SVGS = {
      loadFull: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 17V3"/><path d="m6 11 6 6 6-6"/><path d="M19 21H5"/></svg>',
      pin: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 17v5"/><path d="M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z"/></svg>'
    };

    const WATCH_HIDDEN_KEY = 'reanimex_watch_bar_hidden_v1';
    const getHiddenWatchBtns = () => {
      try { return new Set(JSON.parse(localStorage.getItem(WATCH_HIDDEN_KEY) || '[]')); } catch (_) { return new Set(); }
    };
    const saveHiddenWatchBtns = (set) => {
      try { localStorage.setItem(WATCH_HIDDEN_KEY, JSON.stringify(Array.from(set))); } catch (_) {}
    };

    const getCachedPinned = (epKey) => {
      if (!epKey) return false;
      if (epKey !== cachedPinEp) {
        cachedPinEp = epKey;
        try {
          cachedPinState = Boolean(window.ReAnimeXNative?.isEpisodePinned?.(epKey));
        } catch (_) {
          cachedPinState = false;
        }
      }
      return cachedPinState;
    };

    const extractSvelteScopeClass = (tbGroup) => {
      const ref =
        tbGroup.querySelector('.tb-slot:not([data-tb-id^="reanimex-"]) .tb-jig') ||
        tbGroup.querySelector('.tb-slot:not([data-tb-id^="reanimex-"])') ||
        tbGroup;
      const cls = ref && typeof ref.className === 'string' ? ref.className : '';
      const m = cls.match(/\bc-[a-z0-9]+\b/i);
      return m ? m[0] : '';
    };

    // #3: Top-frame listener for player iframe prefetch, V2 multi-audio capture & ACK routing (strictly verified against mounted <iframe> + exact origin!)
    const pendingIframeRequests = new Map();
    let pendingIframePruneTimer = null;
    const prunePendingIframeRequests = () => {
      const now = Date.now();
      for (const [reqId, entry] of pendingIframeRequests.entries()) {
        if (!entry || !entry.iframe || !entry.iframe.isConnected || (now - entry.createdAt) > 30000) {
          pendingIframeRequests.delete(reqId);
        }
      }
      if (pendingIframeRequests.size === 0 && pendingIframePruneTimer !== null) {
        clearInterval(pendingIframePruneTimer);
        pendingIframePruneTimer = null;
      }
    };
    const trackIframeAckRequest = (reqId, iframeEl, origin, hlsInstanceId) => {
      if (!reqId || !iframeEl || !origin) return;
      prunePendingIframeRequests();
      pendingIframeRequests.set(String(reqId), {
        iframe: iframeEl,
        origin: String(origin),
        hlsInstanceId: String(hlsInstanceId || ''),
        createdAt: Date.now()
      });
      if (pendingIframePruneTimer === null) {
        pendingIframePruneTimer = setInterval(prunePendingIframeRequests, 15000);
      }
    };
    try {
      if (window.ReAnimeXBridge && !window.__REANIMEX_BRIDGE_ACK_HOOKED__) {
        window.__REANIMEX_BRIDGE_ACK_HOOKED__ = true;
        const dispatchBridgeAckEvent = (event) => {
          try {
            const raw = event && typeof event.data === 'string' ? event.data : '';
            if (!raw) return;
            const ack = JSON.parse(raw);
            if (!ack || ack.type !== 'REANIMEX_BRIDGE_ACK' || !ack.requestId) return;
            const reqId = String(ack.requestId);
            if (typeof window.__reanimexHandleBridgeAck === 'function') {
              try { window.__reanimexHandleBridgeAck(ack); } catch (_) {}
            }
            const entry = pendingIframeRequests.get(reqId);
            if (entry) {
              pendingIframeRequests.delete(reqId);
              if (entry.iframe && entry.iframe.isConnected && entry.iframe.contentWindow) {
                if (!entry.hlsInstanceId || !ack.hlsInstanceId || entry.hlsInstanceId === String(ack.hlsInstanceId)) {
                  entry.iframe.contentWindow.postMessage(ack, entry.origin);
                }
              }
            }
          } catch (_) {}
        };
        if (typeof window.ReAnimeXBridge.addEventListener === 'function') {
          window.ReAnimeXBridge.addEventListener('message', dispatchBridgeAckEvent);
        } else {
          const prevOnMsg = window.ReAnimeXBridge.onmessage;
          window.ReAnimeXBridge.onmessage = (event) => {
            try { if (typeof prevOnMsg === 'function') prevOnMsg(event); } catch (_) {}
            dispatchBridgeAckEvent(event);
          };
        }
      }
    } catch (_) {}

    window.addEventListener('message', (ev) => {
      const d = ev && ev.data;
      if (!d || typeof d !== 'object') return;
      if (!ev.origin || !ev.origin.startsWith('https://')) return;
      const iframes = Array.from(document.querySelectorAll('iframe'));
      const matchedIframe = iframes.find((f) => {
        try { return f.isConnected && f.contentWindow === ev.source; } catch (_) { return false; }
      });
      if (!matchedIframe) return;
      try {
        if (matchedIframe.src) {
          const expectedOrigin = new URL(matchedIframe.src, location.href).origin;
          if (expectedOrigin && expectedOrigin !== ev.origin) return;
        }
      } catch (_) {}

      if (d.type === 'REANIMEX_AUDIO_INVENTORY') {
        const reqId = String(d.requestId || '');
        const hlsId = String(d.hlsInstanceId || '');
        if (reqId) trackIframeAckRequest(reqId, matchedIframe, ev.origin, hlsId);
        sendOriginScopedBridge('reportAudioInventory', {
          requestId: reqId,
          episodeKey: String(d.episodeKey || '') || getWatchEpisodeKey(),
          hlsInstanceId: hlsId,
          inventoryFinalized: Boolean(d.inventoryFinalized),
          explicitArrayPresent: Boolean(d.explicitArrayPresent),
          selectedTrackId: Number.isFinite(Number(d.selectedTrackId)) ? Number(d.selectedTrackId) : -1,
          tracks: Array.isArray(d.tracks) ? d.tracks : [],
          stageTimeoutMs: Number(d.stageTimeoutMs || 10000),
          referer: String(d.referer || location.href)
        });
        return;
      }
      if (d.type === 'REANIMEX_AUDIO_HARVEST_COMPLETE') {
        const reqId = String(d.requestId || '');
        const hlsId = String(d.hlsInstanceId || '');
        if (reqId) trackIframeAckRequest(reqId, matchedIframe, ev.origin, hlsId);
        sendOriginScopedBridge('reportAudioHarvestComplete', {
          requestId: reqId,
          episodeKey: String(d.episodeKey || '') || getWatchEpisodeKey(),
          hlsInstanceId: hlsId,
          allCaptured: Boolean(d.allCaptured),
          failedReasons: (d.failedReasons && typeof d.failedReasons === 'object') ? d.failedReasons : {}
        });
        return;
      }
      if (d.type === 'REANIMEX_CAPTURE_PROGRESS') {
        sendOriginScopedBridge('reportCaptureProgress', {
          episodeKey: String(d.episodeKey || '') || getWatchEpisodeKey(),
          hlsInstanceId: String(d.hlsInstanceId || ''),
          stageTimeoutMs: Number(d.stageTimeoutMs || 10000),
          detail: String(d.detail || '')
        });
        return;
      }
      if (d.type === 'REANIMEX_AUDIO_TRACKS' && Array.isArray(d.tracks) && d.tracks.length >= 2) {
        sendOriginScopedBridge('saveEpisodeAudioTracks', {
          episodeKey: getWatchEpisodeKey(),
          tracks: d.tracks,
          referer: String(d.referer || location.href)
        });
        return;
      }
      if (d.type === 'REANIMEX_EXTRA_AUDIO_MANIFEST' && ((Array.isArray(d.segments) && d.segments.length > 0) || (Array.isArray(d.urls) && d.urls.length > 0))) {
        const reqId = String(d.requestId || '');
        const hlsId = String(d.hlsInstanceId || '');
        if (reqId) trackIframeAckRequest(reqId, matchedIframe, ev.origin, hlsId);
        sendOriginScopedBridge('saveExtraAudioManifest', {
          requestId: reqId,
          episodeKey: String(d.episodeKey || '') || getWatchEpisodeKey(),
          hlsInstanceId: hlsId,
          renditionId: String(d.renditionId || ''),
          name: String(d.name || 'Audio'),
          lang: String(d.lang || 'und'),
          url: String(d.url || ''),
          audioCodec: String(d.audioCodec || ''),
          isDefault: Boolean(d.isDefault),
          isSelected: Boolean(d.isSelected),
          segments: Array.isArray(d.segments) ? d.segments : [],
          keysByUri: (d.keysByUri && typeof d.keysByUri === 'object') ? d.keysByUri : {},
          urls: Array.isArray(d.urls) ? d.urls : [],
          keyUrl: String(d.keyUrl || ''),
          keyIvHex: String(d.keyIvHex || ''),
          keyB64: String(d.keyB64 || ''),
          mediaSequence: Number(d.mediaSequence || 0),
          stageTimeoutMs: Number(d.stageTimeoutMs || 10000),
          referer: String(d.referer || location.href)
        });
        return;
      }
      if (d.type === 'REANIMEX_STREAM_EXTRAS') {
        sendOriginScopedBridge('saveEpisodeStreamExtras', {
          episodeKey: getWatchEpisodeKey(),
          tracks: Array.isArray(d.tracks) ? d.tracks : [],
          fonts: Array.isArray(d.fonts) ? d.fonts : [],
          introStart: typeof d.introStart === 'number' ? d.introStart : -1,
          introEnd: typeof d.introEnd === 'number' ? d.introEnd : -1,
          outroStart: typeof d.outroStart === 'number' ? d.outroStart : -1,
          outroEnd: typeof d.outroEnd === 'number' ? d.outroEnd : -1,
          referer: String(d.referer || location.href)
        });
        return;
      }
      if (d.type === 'REANIMEX_SUBTITLE_URL' && typeof d.url === 'string' && d.url.startsWith('http')) {
        sendOriginScopedBridge('saveEpisodeSubtitleUrl', {
          episodeKey: getWatchEpisodeKey(),
          url: d.url,
          referer: String(d.referer || location.href)
        });
        return;
      }
      if (d.type === 'REANIMEX_HLS_KEY' && typeof d.keyB64 === 'string' && d.keyB64.length > 0) {
        const epKey = String(d.episodeKey || getWatchEpisodeKey() || '');
        sendOriginScopedBridge('saveHlsKey', {
          episodeKey: epKey,
          isAudioTrack: Boolean(d.isAudioTrack),
          keyB64: d.keyB64,
          keyIvHex: String(d.keyIvHex || '')
        });
        return;
      }
      if (d.type === 'REANIMEX_BG_QUALITY_UNAVAILABLE' && Array.isArray(d.levels) && d.levels.length) {
        const epKey = String(d.episodeKey || getWatchEpisodeKey() || '');
        sendOriginScopedBridge('builtInQualityUnavailable', {
          episodeKey: epKey,
          requestedQuality: String(d.requestedQuality || ''),
          levels: d.levels
        });
        return;
      }
      if (d.type === 'REANIMEX_HLS_PREFETCH' && Array.isArray(d.urls) && d.urls.length) {
        const epKey = String(d.episodeKey || getWatchEpisodeKey() || '');
        if (!sendOriginScopedBridge('prefetchHls', Object.assign({
          urls: d.urls,
          durations: Array.isArray(d.durations) ? d.durations : [],
          referer: String(d.referer || ''),
          episodeKey: epKey,
          startIndex: Number(d.startIndex || 0),
          forceFull: Boolean(d.forceFull),
          userExplicitBuffer: Boolean(d.userExplicitBuffer),
          isAudioTrack: Boolean(d.isAudioTrack),
          keyUrl: String(d.keyUrl || ''),
          keyIvHex: String(d.keyIvHex || ''),
          mediaSequence: Number(d.mediaSequence || 0),
          hasDiscontinuity: Boolean(d.hasDiscontinuity),
          segmentsMeta: Array.isArray(d.segmentsMeta) ? d.segmentsMeta : null
        }, (typeof d.expectsSeparateAudio === 'boolean') ? { expectsSeparateAudio: d.expectsSeparateAudio } : {}))) {
          try {
            window.ReAnimeXNative?.prefetchHlsUrlsEx?.(
              JSON.stringify(d.urls),
              JSON.stringify(Array.isArray(d.durations) ? d.durations : []),
              String(d.referer || ''),
              epKey,
              Number(d.startIndex || 0),
              Boolean(d.forceFull)
            );
          } catch (_) {}
        }
      } else if (d.type === 'REANIMEX_SNAPSHOT_RES' && typeof d.snapshot === 'string') {
        if (!sendOriginScopedBridge('reportUiSnapshot', { snapshot: d.snapshot })) {
          try { window.ReAnimeXNative?.reportUiSnapshot?.(d.snapshot); } catch (_) {}
        }
      } else if (d.type === 'REANIMEX_REQUEST_PIP') {
        if (!sendOriginScopedBridge('requestPip', {})) {
          try { window.ReAnimeXNative?.requestPip?.(); } catch (_) {}
        }
      } else if (d.type === 'REANIMEX_PIP_STATE') {
        const playing = Boolean(d.playing);
        const subsVisible = d.subsVisible !== false;
        const muted = Boolean(d.muted);
        if (!sendOriginScopedBridge('pipState', { playing, subsVisible, muted })) {
          try { window.ReAnimeXNative?.updatePipState?.(playing, subsVisible, muted); } catch (_) {}
        }
      } else if (d.type === 'REANIMEX_SWIPE_GET_LEVELS') {
        let levels = { brightness: 0.5, volume: 0.5 };
        try {
          if (window.ReAnimeXNative && typeof window.ReAnimeXNative.getDeviceLevelsJson === 'function') {
            const parsed = JSON.parse(window.ReAnimeXNative.getDeviceLevelsJson() || '{}');
            if (typeof parsed.brightness === 'number') levels.brightness = parsed.brightness;
            if (typeof parsed.volume === 'number') levels.volume = parsed.volume;
          }
        } catch (_) {}
        let hudStyle = 'vertical';
        try {
          const s = window.__REANIMEX_SWIPE_HUD_STYLE__ || localStorage.getItem('reanimex_swipe_hud_style') || 'vertical';
          hudStyle = s === 'horizontal' ? 'horizontal' : 'vertical';
        } catch (_) {}
        try {
          if (ev.source && typeof ev.source.postMessage === 'function') {
            ev.source.postMessage({ type: 'REANIMEX_SWIPE_LEVELS', brightness: levels.brightness, volume: levels.volume, hudStyle }, '*');
          }
        } catch (_) {}
      } else if (d.type === 'REANIMEX_SWIPE_SET_HUD_STYLE') {
        const nextStyle = d.style === 'horizontal' ? 'horizontal' : 'vertical';
        window.__REANIMEX_SWIPE_HUD_STYLE__ = nextStyle;
        try { localStorage.setItem('reanimex_swipe_hud_style', nextStyle); } catch (_) {}
        sendOriginScopedBridge('setSwipeHudStyle', { style: nextStyle });
      } else if (d.type === 'REANIMEX_SWIPE_SET_BRIGHTNESS') {
        const val = Number(d.value);
        if (!Number.isNaN(val)) sendOriginScopedBridge('setWindowBrightness', { value: val });
      } else if (d.type === 'REANIMEX_SWIPE_SET_VOLUME') {
        const val = Number(d.value);
        if (!Number.isNaN(val)) sendOriginScopedBridge('setMediaVolume', { value: val });
      } else if (d.type === 'REANIMEX_SET_AUTO_PIP') {
        const enabled = Boolean(d.enabled);
        try { localStorage.setItem('reanimex_auto_pip', enabled ? '1' : '0'); } catch (_) {}
        sendOriginScopedBridge('setAutoPipEnabled', { enabled });
      }
    });

    // Sync Swipe HUD Style preference from Kotlin -> Native Player iframes
    window.__REANIMEX_SYNC_SWIPE_HUD_STYLE__ = (style) => {
      const normalized = style === 'horizontal' ? 'horizontal' : 'vertical';
      window.__REANIMEX_SWIPE_HUD_STYLE__ = normalized;
      try { localStorage.setItem('reanimex_swipe_hud_style', normalized); } catch (_) {}
      try {
        document.querySelectorAll('iframe').forEach((ifr) => {
          try { ifr.contentWindow && ifr.contentWindow.postMessage({ type: 'REANIMEX_SWIPE_HUD_STYLE_SYNC', style: normalized }, '*'); } catch (_) {}
        });
      } catch (_) {}
    };

    // Sync Auto PiP preference from Kotlin -> Native Player iframes
    window.__reanimexSyncAutoPip = (enabled) => {
      try { localStorage.setItem('reanimex_auto_pip', enabled ? '1' : '0'); } catch (_) {}
      try {
        document.querySelectorAll('iframe').forEach((f) => {
          try { f.contentWindow.postMessage({ type: 'REANIMEX_SYNC_AUTO_PIP', enabled: Boolean(enabled) }, '*'); } catch (_) {}
        });
      } catch (_) {}
    };

    // Ensure full-viewport PiP CSS exists on top document so Native Player Auto PiP shows ONLY the video
    const ensureTopPipStyle = () => {
      if (document.getElementById('reanimex-top-pip-style')) return;
      const st = document.createElement('style');
      st.id = 'reanimex-top-pip-style';
      st.textContent =
        'html.reanimex-page-pip, html.reanimex-page-pip body { overflow: hidden !important; background: #000 !important; margin: 0 !important; padding: 0 !important; width: 100vw !important; height: 100vh !important; }' +
        'html.reanimex-page-pip header, html.reanimex-page-pip nav, html.reanimex-page-pip footer, html.reanimex-page-pip aside { display: none !important; }' +
        'html.reanimex-page-pip body > :not(.reanimex-pip-ancestor):not(.reanimex-pip-target), html.reanimex-page-pip .reanimex-pip-ancestor > :not(.reanimex-pip-ancestor):not(.reanimex-pip-target) { display: none !important; }' +
        'html.reanimex-page-pip .reanimex-pip-ancestor { position: static !important; transform: none !important; filter: none !important; backdrop-filter: none !important; -webkit-backdrop-filter: none !important; contain: none !important; will-change: auto !important; overflow: visible !important; margin: 0 !important; padding: 0 !important; border: 0 !important; width: 100vw !important; height: 100vh !important; max-width: none !important; max-height: none !important; background: #000 !important; z-index: auto !important; }' +
        'html.reanimex-page-pip iframe.reanimex-pip-target { display: block !important; visibility: visible !important; opacity: 1 !important; position: fixed !important; inset: 0 !important; top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important; width: 100vw !important; height: 100vh !important; max-width: none !important; max-height: none !important; z-index: 2147483647 !important; background: #000 !important; border: 0 !important; border-radius: 0 !important; margin: 0 !important; padding: 0 !important; }';
      (document.head || document.documentElement).appendChild(st);
    };
    let savedPrePipScrollY = null;

    // Report live native video iframe bounds to Kotlin for YouTube-style smooth Android 12+ PiP sourceRectHint
    let lastPipRectKey = '';
    const reportNativeVideoBounds = () => {
      try {
        if (!/\/watch\//i.test(location.pathname) || document.documentElement.classList.contains('reanimex-page-pip')) return;
        const iframes = Array.from(document.querySelectorAll('iframe'));
        const vidFrame = iframes.find((f) => {
          const r = f.getBoundingClientRect();
          return r.width > 160 && r.height > 90;
        });
        if (!vidFrame) return;
        const r = vidFrame.getBoundingClientRect();
        const dpr = window.devicePixelRatio || 1;
        const left = Math.max(0, Math.round(r.left * dpr));
        const top = Math.max(0, Math.round(r.top * dpr));
        const right = Math.round(r.right * dpr);
        const bottom = Math.round(r.bottom * dpr);
        if (right - left < 40 || bottom - top < 40) return;
        const key = left + ',' + top + ',' + right + ',' + bottom;
        if (key === lastPipRectKey) return;
        lastPipRectKey = key;
        sendOriginScopedBridge('videoBounds', { left, top, right, bottom });
      } catch (_) {}
    };
    let pipBoundsTimer = null;
    const scheduleNativeVideoBounds = () => {
      if (pipBoundsTimer) clearTimeout(pipBoundsTimer);
      pipBoundsTimer = setTimeout(() => { pipBoundsTimer = null; reportNativeVideoBounds(); }, 280);
    };
    window.addEventListener('scroll', scheduleNativeVideoBounds, { passive: true });
    window.addEventListener('resize', scheduleNativeVideoBounds, { passive: true });
    setTimeout(reportNativeVideoBounds, 1600);

    // Helper called by Kotlin to forward PiP commands (mode, play/pause, CC toggle) into player iframes
    window.__reanimexDispatchPip = (cmd, active) => {
      try {
        if (cmd === 'REANIMEX_PIP_MODE') {
          ensureTopPipStyle();
          const on = Boolean(active);
          document.querySelectorAll('.reanimex-pip-ancestor').forEach((el) => el.classList.remove('reanimex-pip-ancestor'));
          const iframes = Array.from(document.querySelectorAll('iframe'));
          iframes.forEach((f) => f.classList.remove('reanimex-pip-target'));
          if (on) {
            if (savedPrePipScrollY === null) {
              savedPrePipScrollY = window.scrollY || document.documentElement.scrollTop || 0;
            }
            const target = iframes.find((f) => {
              const r = f.getBoundingClientRect();
              return r.width > 120 && r.height > 70;
            }) || iframes.find((f) => /embed|player|watch|vid|stream/i.test(f.src || '')) || iframes[0];
            if (target) {
              target.classList.add('reanimex-pip-target');
              let cur = target.parentElement;
              while (cur && cur !== document.body && cur !== document.documentElement) {
                cur.classList.add('reanimex-pip-ancestor');
                cur = cur.parentElement;
              }
              document.documentElement.classList.add('reanimex-page-pip');
              window.scrollTo(0, 0);
            } else {
              document.documentElement.classList.remove('reanimex-page-pip');
            }
          } else {
            document.documentElement.classList.remove('reanimex-page-pip');
            if (savedPrePipScrollY !== null) {
              const sy = savedPrePipScrollY;
              savedPrePipScrollY = null;
              setTimeout(() => { try { window.scrollTo(0, sy); } catch (_) {} }, 60);
            }
            lastPipRectKey = '';
            setTimeout(reportNativeVideoBounds, 250);
          }
        }
        document.querySelectorAll('iframe').forEach((f) => {
          try { f.contentWindow.postMessage({ type: cmd, active: Boolean(active) }, '*'); } catch (_) {}
        });
      } catch (_) {}
    };


  // Live Chrome Bounds, Offline Avatar/Frame/Logo Cache & Modal/SPA Downloads-Dismiss Observer (v4.24.0)
  (function installChromeAndNavObserver() {
    try {
      if (window.top !== window || window.__REANIMEX_CHROME_OBS__) return;
      window.__REANIMEX_CHROME_OBS__ = true;
      let lastHeaderBottom = -1;
      let lastBottomNavH = -1;
      let lastAssetSig = '';

      const reportChromeMetrics = () => {
        try {
          const hdr = document.querySelector('header');
          const bn = document.querySelector('.bn, nav[class*="bottom"], nav.fixed.bottom-0');
          const hRect = hdr ? hdr.getBoundingClientRect() : null;
          const bRect = bn ? bn.getBoundingClientRect() : null;
          const hBottom = (hRect && hRect.height >= 40 && hRect.height <= 120) ? Math.round(hRect.bottom) : 65;
          const bHeight = (bRect && bRect.height >= 44 && bRect.height <= 120) ? Math.round(window.innerHeight - bRect.top) : 68;
          if (Math.abs(hBottom - lastHeaderBottom) >= 1 || Math.abs(bHeight - lastBottomNavH) >= 1) {
            lastHeaderBottom = hBottom;
            lastBottomNavH = bHeight;
            sendOriginScopedBridge('reportChromeMetrics', { headerBottom: hBottom, bottomNavHeight: bHeight });
          }
        } catch (_) {}
      };

      const reportOfflineAssets = () => {
        try {
          const hdr = document.querySelector('header');
          if (!hdr) return;
          let avatarUrl = '';
          let frameUrl = '';
          let logoUrl = '';
          const imgs = hdr.querySelectorAll('img');
          for (let i = 0; i < imgs.length; i++) {
            const img = imgs[i];
            const src = String(img.currentSrc || img.src || '').trim();
            if (!src || !/^https?:\/\//i.test(src)) continue;
            const cls = String(img.className || '');
            const alt = String(img.alt || '');
            if (/logo/i.test(src) || /logo/i.test(alt)) {
              if (!logoUrl) logoUrl = src;
            } else if (/avatar-frame-overlay|frame/i.test(cls)) {
              frameUrl = src;
            } else if (/avatar|uploads\//i.test(src + ' ' + cls + ' ' + alt) || (img.closest('a,button') && img.width <= 48 && img.height <= 48)) {
              if (!avatarUrl) avatarUrl = src;
            }
          }
          const sig = avatarUrl + '|' + frameUrl + '|' + logoUrl;
          if (sig !== '||' && sig !== lastAssetSig) {
            lastAssetSig = sig;
            sendOriginScopedBridge('reportOfflineChromeAssets', { avatarUrl, frameUrl, logoUrl });
          }
        } catch (_) {}
      };

      const dismissDownloads = (reason) => {
        try {
          if (String(reason || '').startsWith('spa_') || reason === 'popstate' || reason === 'bottom_nav_click') {
            if (typeof window.__reanimexCloseInlineDownloads === 'function') {
              window.__reanimexCloseInlineDownloads();
            }
          }
          sendOriginScopedBridge('dismissNativeDownloadsTab', { reason: String(reason || 'nav') });
        } catch (_) {}
      };

      // Capture-phase listener: tapping any header button (Search, Menu, Bell, Avatar, Snowflake),
      // bottom nav item, or Global Chat trigger immediately dismisses the Compose Downloads overlay
      document.addEventListener('click', (ev) => {
        try {
          const t = ev.target && ev.target.closest ? ev.target : null;
          if (!t) return;
          if (t.closest('header button, header a, .hud-menu-btn')) {
            dismissDownloads('header_click');
          } else if (t.closest('.bn a, .bn button, .bn-item')) {
            dismissDownloads('bottom_nav_click');
          } else if (t.closest('[class*="global-chat"], [class*="chat-bar"], [class*="gc-"], [aria-label*="chat" i]')) {
            dismissDownloads('chat_click');
          }
        } catch (_) {}
      }, true);

      // Hook SvelteKit SPA history transitions so Downloads never lingers on route changes
      const wrapHistory = (fnName) => {
        const orig = history[fnName];
        if (typeof orig !== 'function') return;
        history[fnName] = function () {
          const res = orig.apply(this, arguments);
          try {
            if (!/\/watchlist/i.test(location.pathname || '')) {
              dismissDownloads('spa_' + fnName);
            }
            setTimeout(() => { reportChromeMetrics(); reportOfflineAssets(); }, 180);
          } catch (_) {}
          return res;
        };
      };
      wrapHistory('pushState');
      wrapHistory('replaceState');
      window.addEventListener('popstate', () => {
        if (!/\/watchlist/i.test(location.pathname || '')) dismissDownloads('popstate');
        setTimeout(() => { reportChromeMetrics(); reportOfflineAssets(); }, 180);
      });
      window.addEventListener('resize', () => { reportChromeMetrics(); }, { passive: true });

      const runSync = () => {
        reportChromeMetrics();
        reportOfflineAssets();
      };
      if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', () => setTimeout(runSync, 250), { once: true });
      } else {
        setTimeout(runSync, 250);
      }
      setInterval(() => { if (!document.hidden) runSync(); }, 15000);
    } catch (_) {}
  })();

    // Passive user profile reporter -> Kotlin AccountProfile auto-name & avatar
    let lastReportedProfileKey = '';
    window.__reanimexReportProfile = (username, avatarUrl) => {
      try {
        const u = String(username || '').trim().slice(0, 32);
        const av = String(avatarUrl || '').trim();
        const k = u + '|' + av;
        if (!u || k === lastReportedProfileKey) return;
        lastReportedProfileKey = k;
        sendOriginScopedBridge('reportActiveUserProfile', { username: u, avatarUrl: av });
      } catch (_) {}
    };

    // 1:1 Native svelte-sonner Toast (exact li.app-toast DOM captured from Re:ANIME)
    let toastTimer = null;
    const showWatchToast = (msg, isSuccess = true) => {
      try {
        const checkSvg =
          `<svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="${isSuccess ? '#84cc16' : '#a1a1aa'}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" class="lucide-icon lucide lucide-circle-check size-4 text-primary" style="width:16px;height:16px;flex-shrink:0;">` +
          `<circle cx="12" cy="12" r="10"/><path d="m9 12 2 2 4-4"/></svg>`;

        let ol = document.querySelector('ol[data-sonner-toaster="true"]');
        if (ol) {
          const prev = ol.querySelector('li[data-reanimex-toast="1"]');
          if (prev) prev.remove();
          const li = document.createElement('li');
          li.setAttribute('aria-atomic', 'true');
          li.setAttribute('data-sonner-toast', '');
          li.setAttribute('data-reanimex-toast', '1');
          li.setAttribute('tabindex', '0');
          li.className = 'app-toast';
          li.setAttribute('aria-live', 'polite');
          li.setAttribute('data-rich-colors', 'false');
          li.setAttribute('data-styled', 'true');
          li.setAttribute('data-mounted', 'true');
          li.setAttribute('data-visible', 'true');
          li.setAttribute('data-y-position', 'bottom');
          li.setAttribute('data-x-position', 'right');
          li.setAttribute('data-index', '0');
          li.setAttribute('data-front', 'true');
          li.setAttribute('data-type', isSuccess ? 'success' : 'info');
          li.style.cssText = '--index:0;--toasts-before:0;--z-index:1;--offset:0px;--initial-height:34px;';
          li.innerHTML = `<div data-icon="">${checkSvg}</div><div data-content=""><div data-title=""></div></div>`;
          const titleEl = li.querySelector('[data-title]');
          if (titleEl) titleEl.textContent = String(msg);
          ol.appendChild(li);
          if (toastTimer) clearTimeout(toastTimer);
          toastTimer = setTimeout(() => { try { li.remove(); } catch (_) {} }, 2400);
          return;
        }

        // Identical pixel-matched fallback (matches li.app-toast: #0c0d12, 1px rgba(255,255,255,0.09), 8px radius, 34px height, 13px text)
        let el = document.getElementById('reanimex-corner-toast');
        if (!el) {
          el = document.createElement('div');
          el.id = 'reanimex-corner-toast';
          el.style.cssText =
            'position:fixed;right:16px;bottom:calc(96px + env(safe-area-inset-bottom, 0px));z-index:2147483645;height:34px;padding:0 12px;' +
            'display:inline-flex;align-items:center;gap:8px;border-radius:8px;' +
            'background:rgba(12,13,18,0.86);border:1px solid rgba(255,255,255,0.10);color:#ffffff;' +
            'box-shadow:0 4px 16px rgba(0,0,0,0.45);font:400 13px/1 ui-sans-serif,system-ui,sans-serif;' +
            'pointer-events:none;white-space:nowrap;opacity:0;transform:translateY(6px);transition:opacity 150ms ease,transform 150ms ease;';
          document.body.appendChild(el);
        }
        el.innerHTML = `${checkSvg}<span>${String(msg)}</span>`;
        requestAnimationFrame(() => {
          el.style.opacity = '1';
          el.style.transform = 'translateY(0)';
        });
        if (toastTimer) clearTimeout(toastTimer);
        toastTimer = setTimeout(() => {
          if (el) { el.style.opacity = '0'; el.style.transform = 'translateY(6px)'; }
        }, 2400);
      } catch (_) {}
    };

  // Unified Blur UI CSS bridge (rx-blur-on = live backdrop-filter, rx-blur-off = 95% black)
  (function installReAnimeXBlurUiCss() {
    try {
      const id = 'reanimex-blur-ui-css';
      if (!document.getElementById(id)) {
        const st = document.createElement('style');
        st.id = id;
        st.textContent = `
          html.rx-blur-on .rx-blur-surface,
          html.rx-blur-on #reanimex-batch-modal > div,
          html.rx-blur-on .art-control-reanimex,
          html.rx-blur-on [data-reanimex-player-btn="1"],
          html.rx-blur-on .reanimex-custom-ctrl,
          html.rx-blur-on .art-setting-panel,
          html.rx-blur-on .art-contextmenus {
            background: rgba(6, 8, 12, 0.64) !important;
            -webkit-backdrop-filter: blur(10px) saturate(125%) !important;
            backdrop-filter: blur(10px) saturate(125%) !important;
          }
          html.rx-blur-off .rx-blur-surface,
          html.rx-blur-off #reanimex-batch-modal > div,
          html.rx-blur-off .art-setting-panel,
          html.rx-blur-off .art-contextmenus {
            background: rgba(0, 0, 0, 0.95) !important;
            -webkit-backdrop-filter: none !important;
            backdrop-filter: none !important;
          }
          html.rx-blur-off .reanimex-top-btn {
            -webkit-backdrop-filter: none !important;
            backdrop-filter: none !important;
          }
        `;
        (document.head || document.documentElement).appendChild(st);
      }
      window.__REANIMEX_SYNC_BLUR_UI__ = (on) => {
        try {
          const isOn = Boolean(on);
          const r = document.documentElement;
          r.classList.toggle('rx-blur-on', isOn);
          r.classList.toggle('rx-blur-off', !isOn);
          const fabHost = document.getElementById('reanimex-frosted-fabs');
          if (fabHost) {
            fabHost.classList.toggle('rx-blur-on', isOn);
            fabHost.classList.toggle('rx-blur-off', !isOn);
          }
        } catch (_) {}
      };
      if (typeof window.__REANIMEX_BLUR_UI__ === 'boolean') {
        window.__REANIMEX_SYNC_BLUR_UI__(window.__REANIMEX_BLUR_UI__);
      }
    } catch (_) {}
  })();

    // Native-styled Re:ANIME Download Confirmation Popup (#0a0a0a, rgba(255,255,255,0.10), 10px radius)
    const showDownloadConfirmModal = (epNum, animeName, onConfirm, defaultLang) => {
      try {
        const old = document.getElementById('reanimex-dl-confirm');
        if (old) old.remove();
        let chosenLang = (String(defaultLang || new URLSearchParams(location.search).get('lang') || 'sub').toLowerCase() === 'dub') ? 'dub' : 'sub';
        let chosenAllAudio = (typeof window.__rxDownloadAllAudio === 'boolean') ? window.__rxDownloadAllAudio : true;
        const ccIco = '<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect width="18" height="14" x="3" y="5" rx="2" ry="2"/><path d="M7 15h4M15 15h2M7 11h2M13 11h4"/></svg>';
        const micIco = '<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 19v3"/><path d="M19 10v2a7 7 0 0 1-14 0v-2"/><rect x="9" y="2" width="6" height="13" rx="3"/></svg>';
        const backdrop = document.createElement('div');
        backdrop.id = 'reanimex-dl-confirm';
        backdrop.style.cssText =
          'position:fixed;inset:0;z-index:2147483646;background:rgba(0,0,0,0.62);' +
          'display:flex;align-items:center;justify-content:center;padding:20px;' +
          'overscroll-behavior:contain;touch-action:none;' +
          'font-family:"Inter Variable",Inter,system-ui,sans-serif;';
        backdrop.addEventListener('touchmove', (ev) => { if (ev.cancelable) ev.preventDefault(); }, { passive: false });
        const escHtml = (v) => String(v || '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;');
        backdrop.innerHTML =
          `<div style="width:100%;max-width:328px;background:rgba(10,10,10,0.92);border:1px solid rgba(255,255,255,0.12);border-radius:10px;padding:16px;color:#fff;box-shadow:0 16px 40px rgba(0,0,0,0.75);">` +
          `  <div style="font-size:15px;font-weight:600;color:#fff;margin-bottom:4px;">Download Episode ${escHtml(epNum)}?</div>` +
          `  <div style="font-size:12px;color:#a1a1aa;margin-bottom:10px;line-height:1.4;">${animeName ? escHtml(animeName) + ' · ' : ''}Saves video, all subtitles, anime info &amp; comments offline.</div>` +
          `  <button type="button" data-all-audio="1" style="width:100%;display:flex;align-items:center;justify-content:space-between;padding:8px 10px;border-radius:8px;background:rgba(255,255,255,0.04);border:1px solid rgba(255,255,255,0.10);color:#fff;cursor:pointer;margin-bottom:8px;">` +
          `    <span style="font-size:12px;font-weight:600;">Download All Audio Tracks</span>` +
          `    <span id="rx-dl-aa-pill" style="font-size:10.5px;font-weight:800;padding:2px 8px;border-radius:999px;"></span>` +
          `  </button>` +
          `  <div id="rx-dl-aa-hint" style="font-size:11px;color:#a3e635;margin-bottom:6px;line-height:1.35;">All audio tracks will be saved — pick which one plays by default:</div>` +
          `  <div style="display:flex;gap:6px;margin-bottom:10px;">` +
          `    <button type="button" data-lang="sub" style="flex:1;height:34px;border-radius:7px;display:inline-flex;align-items:center;justify-content:center;gap:6px;font-size:12px;font-weight:700;cursor:pointer;">${ccIco}<span>SUB</span></button>` +
          `    <button type="button" data-lang="dub" style="flex:1;height:34px;border-radius:7px;display:inline-flex;align-items:center;justify-content:center;gap:6px;font-size:12px;font-weight:700;cursor:pointer;">${micIco}<span>DUB</span></button>` +
          `  </div>` +
          `  <div style="display:flex;gap:4px;margin-bottom:14px;">` +
          `    ${['auto','1080p','720p','480p','360p'].map((q) => `<button type="button" data-qual="${q}" style="flex:1;height:28px;border-radius:6px;font-size:10.5px;font-weight:700;cursor:pointer;">${q === 'auto' ? 'Auto' : q}</button>`).join('')}` +
          `  </div>` +
          `  <div style="display:flex;justify-content:flex-end;gap:8px;">` +
          `    <button type="button" data-act="cancel" style="height:34px;padding:0 14px;border-radius:7px;background:#141414;border:1px solid rgba(255,255,255,0.10);color:#d4d4d8;font-size:12.5px;font-weight:500;cursor:pointer;">Cancel</button>` +
          `    <button type="button" data-act="confirm" style="height:34px;padding:0 14px;border-radius:7px;background:#84cc16;border:none;color:#050802;font-size:12.5px;font-weight:700;cursor:pointer;">Download</button>` +
          `  </div>` +
          `</div>`;
        let rawQ = (localStorage.getItem('reanimex_dl_quality') || 'auto').toLowerCase();
        let chosenQual = (rawQ !== 'auto' && /^\d+$/.test(rawQ)) ? (rawQ + 'p') : rawQ;
        const paintQual = () => {
          backdrop.querySelectorAll('button[data-qual]').forEach((b) => {
            const on = b.getAttribute('data-qual') === chosenQual;
            b.style.background = on ? 'rgba(132,204,22,0.16)' : '#141414';
            b.style.border = on ? '1px solid rgba(132,204,22,0.65)' : '1px solid rgba(255,255,255,0.10)';
            b.style.color = on ? '#84cc16' : '#a1a1aa';
          });
        };
        backdrop.querySelectorAll('button[data-qual]').forEach((b) => {
          b.addEventListener('click', () => {
            chosenQual = b.getAttribute('data-qual') || 'auto';
            try { localStorage.setItem('reanimex_dl_quality', chosenQual); } catch (_) {}
            sendOriginScopedBridge('setDownloadQuality', { quality: chosenQual });
            paintQual();
          });
        });
        paintQual();
        const paintLang = () => {
          backdrop.querySelectorAll('button[data-lang]').forEach((b) => {
            const active = b.getAttribute('data-lang') === chosenLang;
            b.style.background = active ? '#84cc16' : '#141414';
            b.style.color = active ? '#050802' : '#a1a1aa';
            b.style.border = active ? '1px solid #84cc16' : '1px solid rgba(255,255,255,0.10)';
          });
        };
        const paintAllAudio = () => {
          const pill = backdrop.querySelector('#rx-dl-aa-pill');
          const hint = backdrop.querySelector('#rx-dl-aa-hint');
          if (pill) {
            pill.textContent = chosenAllAudio ? 'ON' : 'OFF';
            pill.style.background = chosenAllAudio ? '#84cc16' : 'rgba(255,255,255,0.12)';
            pill.style.color = chosenAllAudio ? '#050802' : '#a1a1aa';
          }
          if (hint) hint.style.display = chosenAllAudio ? 'block' : 'none';
        };
        paintAllAudio();
        paintLang();
        const close = () => { try { backdrop.remove(); } catch (_) {} if (typeof window.__rxSyncOverlayState === 'function') window.__rxSyncOverlayState(); };
        backdrop.addEventListener('click', (ev) => {
          ev.preventDefault();
          ev.stopPropagation();
          if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
          const aaBtn = ev.target instanceof Element ? ev.target.closest('button[data-all-audio]') : null;
          if (aaBtn) {
            chosenAllAudio = !chosenAllAudio;
            paintAllAudio();
            return;
          }
          const qualBtn = ev.target instanceof Element ? ev.target.closest('button[data-qual]') : null;
          if (qualBtn) {
            chosenQual = qualBtn.getAttribute('data-qual') || 'auto';
            try { localStorage.setItem('reanimex_dl_quality', chosenQual); } catch (_) {}
            sendOriginScopedBridge('setDownloadQuality', { quality: chosenQual });
            paintQual();
            return;
          }
          const langBtn = ev.target instanceof Element ? ev.target.closest('button[data-lang]') : null;
          if (langBtn) {
            chosenLang = langBtn.getAttribute('data-lang') || 'sub';
            paintLang();
            return;
          }
          const btn = ev.target instanceof Element ? ev.target.closest('button[data-act]') : null;
          if (!btn) {
            if (ev.target === backdrop) close();
            return;
          }
          const act = btn.getAttribute('data-act');
          close();
          if (act === 'confirm' && typeof onConfirm === 'function') onConfirm(chosenLang, { downloadAllAudio: chosenAllAudio, defaultAudioLang: chosenLang, quality: chosenQual });
        }, true);
        document.body.appendChild(backdrop);
        if (typeof window.__rxSyncOverlayState === 'function') window.__rxSyncOverlayState();
      } catch (_) {}
    };

    const cleanAnimeTitle = (raw, slugFallback) => {
      let t = String(raw || '').trim();
      t = t.replace(/^watch\s+/i, '');
      t = t.replace(/\s+episode\s+\d+.*$/i, '');
      t = t.replace(/\s*[-|·]\s*re:?anime.*$/i, '');
      t = t.replace(/\s+online\s+free.*$/i, '').trim();
      if (!t && slugFallback) {
        t = slugFallback.replace(/-[a-z0-9]{5,7}$/i, '').replace(/-/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase());
      }
      return t.slice(0, 80);
    };

    const extractPosterUrl = () => {
      try {
        const og = document.querySelector('meta[property="og:image"], meta[name="twitter:image"]');
        if (og && og.content && og.content.startsWith('http')) return og.content;
        const imgs = Array.from(document.querySelectorAll('img[src]'));
        for (const img of imgs) {
          const srcAttr = img.currentSrc || img.src || '';
          if (!srcAttr.startsWith('http')) continue;
          if (/avatar|logo|icon|badge|emoji|thumbnail/i.test(srcAttr + ' ' + (img.alt || ''))) continue;
          const r = img.getBoundingClientRect();
          if (r.width >= 60 && r.height >= 80) return srcAttr;
        }
      } catch (_) {}
      return '';
    };

    const getWatchEpisodeMeta = () => {
      try {
        const m = location.pathname.match(/\/watch\/([^/?#]+)/i);
        if (!m) return null;
        const sp = new URLSearchParams(location.search);
        const ep = sp.get('ep') || '1';
        const lang = (sp.get('lang') || 'sub').toLowerCase();
        const server = (sp.get('server') || 'HD-1');
        const h1 = document.querySelector('h1, h2');
        const raw = (h1 && h1.textContent ? h1.textContent.trim() : '') || document.title;
        return {
          episodeKey: getWatchEpisodeKey(),
          slug: m[1],
          title: cleanAnimeTitle(raw, m[1]),
          ep,
          lang,
          server,
          watchUrl: location.href,
          posterUrl: extractPosterUrl()
        };
      } catch (_) {
        return null;
      }
    };

    // Auto-trigger pending download if user confirmed Download on another episode in List/Box
    // Shared Phase 1A same-episode download helper with active player iframe selection & ACK verification
    const pendingFullDlAcks = new Map();
    if (!window.__reanimexFullDlAckBound) {
      window.__reanimexFullDlAckBound = true;
      window.addEventListener('message', (ev) => {
        const d = ev && ev.data;
        if (!d || typeof d !== 'object' || d.type !== 'REANIMEX_LOAD_FULL_EP_ACK') return;
        const reqId = String(d.requestId || '');
        const entry = pendingFullDlAcks.get(reqId);
        if (!entry) return;
        if (d.accepted) {
          clearTimeout(entry.timer);
          pendingFullDlAcks.delete(reqId);
          entry.onResult(true, d);
        }
      });
    }

    const triggerCurrentEpisodeFullDownload = (episodeKey, toastLabel, onResult) => {
      const epKey = String(episodeKey || getWatchEpisodeKey() || '').trim();
      if (!epKey) return false;
      try {
        if (localStorage.getItem('reanimex_dl_method') === 'extension') {
          const meta = getWatchEpisodeMeta();
          if (meta && meta.watchUrl && meta.watchUrl.startsWith('https://')) {
            const extMeta = Object.assign({}, meta, { episodeKey: epKey });
            captureOfflineMetadata(extMeta.slug, extMeta.ep, extMeta.episodeKey);
            sendOriginScopedBridge('queueBackgroundEpisodeDownload', extMeta);
            showWatchToast(toastLabel || `Downloading Ep ${extMeta.ep} (Extension)`, true);
            if (onResult) onResult(true, { viaExtension: true });
            return true;
          }
        }
      } catch (_) {}
      const reqId = 'dl_' + Date.now() + '_' + Math.random().toString(36).slice(2, 7);
      const iframes = Array.from(document.querySelectorAll('iframe'));
      const activePlayer = iframes.find((f) => {
        try {
          const r = f.getBoundingClientRect();
          return r.width >= 200 && r.height >= 120;
        } catch (_) { return false; }
      });
      const targets = activePlayer ? [activePlayer] : iframes;
      if (!targets.length) {
        showWatchToast('Player not ready yet — wait a moment', false);
        if (onResult) onResult(false, null);
        return false;
      }
      const timer = setTimeout(() => {
        if (!pendingFullDlAcks.has(reqId)) return;
        pendingFullDlAcks.delete(reqId);
        showWatchToast('Stream still loading — tap Download again in a second', false);
        if (onResult) onResult(false, null);
      }, 1400);
      pendingFullDlAcks.set(reqId, {
        timer,
        onResult: (ok, ack) => {
          if (ok) showWatchToast(toastLabel || 'Downloading episode', true);
          if (onResult) onResult(ok, ack);
        }
      });
      targets.forEach((f) => {
        try {
          f.contentWindow.postMessage({ type: 'REANIMEX_LOAD_FULL_EP', requestId: reqId, episodeKey: epKey, quality: (localStorage.getItem('reanimex_dl_quality') || (baseCfg && baseCfg.downloadQuality) || 'auto') }, '*');
        } catch (_) {}
      });
      return true;
    };

    const checkPendingAutoDownload = () => {
      try {
        const pendingEp = sessionStorage.getItem('reanimex_auto_dl_ep');
        if (!pendingEp) return;
        const curSp = new URLSearchParams(location.search);
        const curEp = curSp.get('ep') || '1';
        if (pendingEp === curEp && /\/watch\//i.test(location.pathname)) {
          sessionStorage.removeItem('reanimex_auto_dl_ep');
          setTimeout(() => {
            const meta = getWatchEpisodeMeta();
            if (meta) sendOriginScopedBridge('registerEpisodeDownload', meta);
            triggerCurrentEpisodeFullDownload(getWatchEpisodeKey(), `Downloading Ep ${curEp}`);
          }, 900);
        }
      } catch (_) {}
    };

    // Lightweight (<5ms) Offline Watch/Info Metadata + Comments Capture (saves ~10KB per anime + ~4KB per ep)
    const captureOfflineMetadata = (slug, epNum, episodeKey) => {
      try {
        const cleanSlug = String(slug || '').trim();
        if (!cleanSlug) return;
        const txt = (el) => (el ? (el.textContent || '').replace(/\s+/g, ' ').trim() : '');

        // Extract anime info from current Watch/Info DOM
        const posterUrl = extractPosterUrl() || '';
        let bannerUrl = '';
        const bannerImg = document.querySelector('img[alt*="banner" i], img[src*="banner" i], .hero-banner img');
        if (bannerImg && bannerImg.src) bannerUrl = bannerImg.src;

        const h1 = document.querySelector('h1');
        const h2Anime = Array.from(document.querySelectorAll('h2, h3')).find((el) => {
          const t = txt(el);
          return t.length > 2 && !/^(episodes|comments|about anime|related|recommended|seasons)$/i.test(t);
        });
        const title = cleanAnimeTitle(txt(h1) || txt(h2Anime) || document.title, cleanSlug);

        // Romaji / subtitle (often italic lime text under title)
        let romaji = '';
        const italicEl = document.querySelector('p.italic, span.italic, [class*="italic"][class*="primary"]');
        if (italicEl) {
          const rt = txt(italicEl);
          if (rt && rt.length < 140 && rt !== title) romaji = rt;
        }

        // Synopsis: look for longest paragraph in About Anime / Overview section
        let synopsis = '';
        const pCandidates = Array.from(document.querySelectorAll('p')).map((p) => txt(p)).filter((t) => t.length >= 60 && t.length <= 2400 && !/cookie|copyright|disclaimer|sign in|log in/i.test(t));
        if (pCandidates.length) {
          pCandidates.sort((a, b) => b.length - a.length);
          synopsis = pCandidates[0];
        }

        // Key-value metadata labels (Studio, Aired, Status, Type, Duration, Season, Start Date)
        const kv = {};
        const labelKeys = ['studio', 'studios', 'aired', 'status', 'type', 'duration', 'season', 'start date', 'episodes', 'genres'];
        document.querySelectorAll('div, span, dt, p').forEach((el) => {
          if (el.children.length > 0) return;
          const t = txt(el).replace(/:$/, '').toLowerCase();
          if (!labelKeys.includes(t)) return;
          const sib = el.nextElementSibling || (el.parentElement ? el.parentElement.nextElementSibling : null);
          if (sib) {
            const v = txt(sib);
            if (v && v.length < 160 && !kv[t]) kv[t] = v;
          }
        });

        // Genres pills
        const genres = [];
        document.querySelectorAll('a[href*="/genre/"], a[href*="genre="], a[href*="genres="]').forEach((a) => {
          const g = txt(a);
          if (g && g.length <= 32 && !genres.includes(g)) genres.push(g);
        });
        if (!genres.length && kv['genres']) {
          kv['genres'].split(/[,•|]/).map((s) => s.trim()).filter(Boolean).forEach((g) => {
            if (!genres.includes(g)) genres.push(g);
          });
        }

        // Episode list from DOM links
        const epMap = new Map();
        document.querySelectorAll('a[href*="ep="]').forEach((a) => {
          const href = a.getAttribute('href') || '';
          const m = href.match(/[?&]ep=(\d+)/i);
          if (!m) return;
          const num = parseInt(m[1], 10);
          if (!Number.isFinite(num) || num <= 0) return;
          if (!epMap.has(num)) {
            let epTitle = a.getAttribute('title') || '';
            if (!epTitle) {
              const tEl = a.querySelector('span[class*="truncate"], p, h4');
              const cand = txt(tEl);
              if (cand && !/^\d+$/.test(cand) && !/^(SUB|DUB)$/i.test(cand)) epTitle = cand;
            }
            const cls = (a.className || '').toLowerCase();
            const isFiller = cls.includes('filler') || /filler/i.test(a.getAttribute('title') || '');
            epMap.set(num, { ep: num, title: epTitle.slice(0, 120), isFiller });
          }
        });
        const episodes = Array.from(epMap.values()).sort((a, b) => a.ep - b.ep).slice(0, 2000);

        // Total episode count badge (e.g. "500")
        let totalEpisodes = episodes.length;
        const epHeading = Array.from(document.querySelectorAll('h2, h3, h4, span')).find((el) => el.children.length === 0 && /^Episodes$/i.test(txt(el)));
        if (epHeading && epHeading.nextElementSibling) {
          const n = parseInt(txt(epHeading.nextElementSibling).replace(/[^\d]/g, ''), 10);
          if (Number.isFinite(n) && n > totalEpisodes) totalEpisodes = n;
        }

        // Intro/Outro chapter times if available from ArtPlayer / page state
        const chapters = {};
        try {
          const art = window.__reanimexLastArt;
          if (art && art.option && Array.isArray(art.option.highlight)) {
            art.option.highlight.forEach((h) => {
              const t = Number(h.time);
              const lbl = String(h.text || '').toLowerCase();
              if (Number.isFinite(t)) {
                if (lbl.includes('intro') && chapters.introStart === undefined) chapters.introStart = t;
                if (lbl.includes('outro') && chapters.outroStart === undefined) chapters.outroStart = t;
              }
            });
          }
        } catch (_) {}

        const animePayload = {
          slug: cleanSlug,
          title,
          romaji,
          posterUrl,
          bannerUrl,
          synopsis,
          studio: kv['studio'] || kv['studios'] || '',
          aired: kv['aired'] || kv['start date'] || '',
          status: kv['status'] || '',
          type: kv['type'] || 'TV',
          duration: kv['duration'] || '24 min',
          season: kv['season'] || '',
          totalEpisodes,
          genres: genres.slice(0, 12),
          episodes,
          updatedAt: Date.now()
        };

        // Send anime metadata immediately (<5ms)
        sendOriginScopedBridge('saveOfflineMetadata', {
          slug: cleanSlug,
          episodeKey: String(episodeKey || ''),
          ep: String(epNum || '1'),
          animeJson: JSON.stringify(animePayload),
          commentsJson: ''
        });

        // Enrich anime info + full episode list (titles, synopses, thumbnails, air dates) via SvelteKit __data.json
        const unpackDevalue = (arr) => {
          if (!Array.isArray(arr) || !arr.length) return null;
          const memo = new Map();
          const resolve = (idx) => {
            if (typeof idx !== 'number' || idx < 0 || idx >= arr.length) return idx;
            if (memo.has(idx)) return memo.get(idx);
            const raw = arr[idx];
            if (raw === null || typeof raw !== 'object') return raw;
            if (Array.isArray(raw)) {
              const out = [];
              memo.set(idx, out);
              for (let i = 0; i < raw.length; i++) out.push(resolve(raw[i]));
              return out;
            }
            const obj = {};
            memo.set(idx, obj);
            for (const [k, v] of Object.entries(raw)) obj[k] = resolve(v);
            return obj;
          };
          return resolve(0);
        };

        fetch(`${location.origin}/watch/${encodeURIComponent(cleanSlug)}/__data.json?x-appkit-invalidated=001`, {
          credentials: 'include',
          headers: { 'Accept': 'application/json' }
        })
          .then((r) => (r.ok ? r.json() : null))
          .then((dj) => {
            if (!dj || !Array.isArray(dj.nodes)) return;
            const decoded = dj.nodes.map((n) => (n && n.type === 'data' && Array.isArray(n.data) ? unpackDevalue(n.data) : null)).filter(Boolean);
            let animeObj = null;
            let epList = null;
            decoded.forEach((node) => {
              if (!animeObj && node.anime && typeof node.anime === 'object') animeObj = node.anime;
              if (!animeObj && node.info && typeof node.info === 'object') animeObj = node.info;
              if (!epList && Array.isArray(node.episodes)) epList = node.episodes;
              if (!epList && node.anime && Array.isArray(node.anime.episodes)) epList = node.anime.episodes;
            });
            if (!animeObj && !epList) return;
            const pickStr = (...vals) => {
              for (const v of vals) {
                if (typeof v === 'string' && v.trim()) return v.trim();
              }
              return '';
            };
            const normGenres = (g) => Array.isArray(g) ? g.map((x) => (typeof x === 'string' ? x : (x && (x.name || x.title)))).filter(Boolean).slice(0, 12) : [];
            const normStudios = (s) => Array.isArray(s) ? s.map((x) => (typeof x === 'string' ? x : (x && x.name))).filter(Boolean).join(', ') : (typeof s === 'string' ? s : '');
            const richEps = Array.isArray(epList) ? epList.map((e, i) => {
              const num = Number(e.number || e.ep || e.episodeNumber || (i + 1)) || (i + 1);
              return {
                ep: num,
                title: pickStr(e.title, e.name, e.enTitle).slice(0, 120),
                synopsis: pickStr(e.description, e.synopsis, e.overview).replace(/<[^>]+>/g, '').slice(0, 240),
                airDate: pickStr(e.aired, e.airDate, e.releaseDate, e.createdAt).slice(0, 24),
                thumbnail: pickStr(e.image, e.thumbnail, e.poster, e.cover),
                isFiller: Boolean(e.isFiller || e.filler)
              };
            }).slice(0, 2000) : [];

            const richPayload = {
              slug: cleanSlug,
              title: pickStr(animeObj && (animeObj.title && (animeObj.title.english || animeObj.title.romaji || animeObj.title)), animeObj && animeObj.name, title),
              romaji: pickStr(animeObj && animeObj.title && animeObj.title.romaji, animeObj && animeObj.romaji, romaji),
              posterUrl: pickStr(animeObj && (animeObj.poster || animeObj.coverImage || animeObj.image), posterUrl),
              bannerUrl: pickStr(animeObj && (animeObj.bannerImage || animeObj.banner), bannerUrl),
              synopsis: pickStr(animeObj && (animeObj.description || animeObj.synopsis), synopsis).replace(/<[^>]+>/g, '').trim().slice(0, 2400),
              studio: normStudios(animeObj && (animeObj.studios || animeObj.studio)),
              aired: pickStr(animeObj && (animeObj.aired || animeObj.startDate || animeObj.releaseDate)),
              status: pickStr(animeObj && animeObj.status),
              type: pickStr(animeObj && (animeObj.type || animeObj.format), 'TV'),
              duration: pickStr(animeObj && (animeObj.duration ? String(animeObj.duration) + (String(animeObj.duration).includes('min') ? '' : ' min') : '')),
              season: pickStr(animeObj && (animeObj.season ? `${animeObj.season} ${animeObj.seasonYear || animeObj.year || ''}`.trim() : '')),
              totalEpisodes: Math.max(Number(animeObj && (animeObj.totalEpisodes || animeObj.episodesCount || animeObj.episodes)) || 0, richEps.length),
              genres: normGenres(animeObj && animeObj.genres),
              episodes: richEps,
              updatedAt: Date.now()
            };
            sendOriginScopedBridge('saveOfflineMetadata', {
              slug: cleanSlug,
              episodeKey: String(episodeKey || ''),
              ep: String(epNum || '1'),
              animeJson: JSON.stringify(richPayload),
              commentsJson: ''
            });
          })
          .catch(() => {});

        // Fetch episode comments using Re:ANIME's exact sort=best + Accept: application/json + credentials: include
        if (epNum && episodeKey) {
          const ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null;
          const timer = ctrl ? setTimeout(() => ctrl.abort(), 6000) : null;
          fetch(`${location.origin}/api/v1/anime/comments/${encodeURIComponent(cleanSlug)}/${encodeURIComponent(String(epNum))}?page=1&sort=best`, {
            headers: { 'Accept': 'application/json' },
            credentials: 'include',
            signal: ctrl ? ctrl.signal : undefined
          })
            .then((r) => (r.ok ? r.json() : null))
            .then((data) => {
              if (timer) clearTimeout(timer);
              const inner = (data && data.data && !Array.isArray(data.data)) ? data.data : data;
              const list = Array.isArray(inner) ? inner : (inner && (inner.comments || inner.items || inner.data)) || [];
              if (!Array.isArray(list) || !list.length) return;
              const trimmed = list.slice(0, 25).map((c) => ({
                author: String((c.user && (c.user.username || c.user.name)) || c.username || c.author || 'User').slice(0, 48),
                rank: String((c.user && (c.user.role || c.user.rank || c.user.badge)) || c.rank || '').slice(0, 24),
                timeAgo: String(c.createdAt || c.created_at || c.timeAgo || '').slice(0, 32),
                body: String(c.content || c.body || c.text || '').replace(/<[^>]+>/g, '').trim().slice(0, 600),
                likes: Number(c.likes || c.likesCount || c.upvotes || 0) || 0
              })).filter((c) => c.body.length > 0);
              if (trimmed.length || Object.keys(chapters).length) {
                sendOriginScopedBridge('saveOfflineMetadata', {
                  slug: cleanSlug,
                  episodeKey: String(episodeKey),
                  ep: String(epNum),
                  animeJson: '',
                  commentsJson: JSON.stringify({
                    totalCount: Number((inner && (inner.total || inner.totalCount || inner.count)) || trimmed.length) || trimmed.length,
                    chapters,
                    comments: trimmed
                  })
                });
              }
            })
            .catch(() => { if (timer) clearTimeout(timer); });
        }
      } catch (_) {}
    };

    // Capture-phase guard so clicking our injected .reanimex-ep-dl-pill NEVER triggers parent <a class="ep-card"> navigation!
    document.addEventListener('click', (ev) => {
      const pill = ev.target instanceof Element ? ev.target.closest('.reanimex-ep-dl-pill') : null;
      if (!pill) return;
      ev.preventDefault();
      ev.stopPropagation();
      if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
      const epNum = pill.getAttribute('data-rx-ep') || '1';
      const href = pill.getAttribute('data-rx-href') || '';
      const meta = getWatchEpisodeMeta();
      showDownloadConfirmModal(epNum, meta ? meta.title : '', (chosenLang, opts) => {
        const curSp = new URLSearchParams(location.search);
        const curEp = curSp.get('ep') || '1';
        const curLang = (curSp.get('lang') || (meta && meta.lang) || 'sub').toLowerCase();
        const langUse = (chosenLang || curLang || 'sub').toLowerCase();
        const ovAll = opts && typeof opts.downloadAllAudio === 'boolean' ? opts.downloadAllAudio : undefined;
        const ovDef = (opts && opts.defaultAudioLang) || langUse;
        if (/\/watch\//i.test(location.pathname) && String(epNum) === String(curEp) && langUse === curLang) {
          if (meta) sendOriginScopedBridge('registerEpisodeDownload', Object.assign({}, meta, ovAll !== undefined ? { downloadAllAudio: ovAll, defaultAudioLang: ovDef } : {}));
          captureOfflineMetadata(meta ? meta.slug : '', epNum, getWatchEpisodeKey());
          triggerCurrentEpisodeFullDownload(getWatchEpisodeKey(), `Downloading Ep ${epNum} (${langUse.toUpperCase()})`);
        } else {
          const baseHref = href || `/watch/${meta ? meta.slug : ''}?ep=${epNum}`;
          const u = new URL(baseHref, location.origin);
          u.searchParams.set('ep', String(epNum));
          u.searchParams.set('lang', langUse);
          const mSlug = u.pathname.match(/\/watch\/([^/?#]+)/i);
          const srv = u.searchParams.get('server') || (meta && meta.server) || 'HD-1';
          const bgMeta = {
            episodeKey: `${mSlug ? mSlug[1] : (meta && meta.slug || '')}:${epNum}:${langUse}:${srv}`,
            slug: mSlug ? mSlug[1] : (meta && meta.slug || ''),
            title: meta ? meta.title : cleanAnimeTitle(document.title, mSlug ? mSlug[1] : ''),
            ep: String(epNum),
            lang: langUse,
            server: srv,
            watchUrl: u.href,
            posterUrl: extractPosterUrl(),
            ...(ovAll !== undefined ? { downloadAllAudio: ovAll, defaultAudioLang: ovDef } : {})
          };
          captureOfflineMetadata(bgMeta.slug, bgMeta.ep, bgMeta.episodeKey);
          sendOriginScopedBridge('queueBackgroundEpisodeDownload', bgMeta);
          showWatchToast(`Downloading Ep ${epNum} (${langUse.toUpperCase()}) in background`, true);
        }
      }, meta ? meta.lang : 'sub');
    }, true);

    // Episode List (compact native pill matching SUB/DUB height) + Box Grid (Download Mode + long-press with confirmation)
    let epBoxDownloadMode = false;
    const injectEpisodeDownloadControls = () => {
      try {
        if (!/\/watch\/|\/anime\//i.test(location.pathname)) return;
        const dlSvg =
          '<svg xmlns="http://www.w3.org/2000/svg" width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round">' +
          '<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>';

        const requestEpDownload = (epNum, hrefUrl) => {
          const meta = getWatchEpisodeMeta();
          showDownloadConfirmModal(epNum, meta ? meta.title : '', (chosenLang, opts) => {
            const curSp = new URLSearchParams(location.search);
            const curEp = curSp.get('ep') || '1';
            const curLang = (curSp.get('lang') || (meta && meta.lang) || 'sub').toLowerCase();
            const langUse = (chosenLang || curLang || 'sub').toLowerCase();
            const ovAll = opts && typeof opts.downloadAllAudio === 'boolean' ? opts.downloadAllAudio : undefined;
            const ovDef = (opts && opts.defaultAudioLang) || langUse;
            if (/\/watch\//i.test(location.pathname) && String(epNum) === String(curEp) && langUse === curLang) {
              if (meta) sendOriginScopedBridge('registerEpisodeDownload', Object.assign({}, meta, ovAll !== undefined ? { downloadAllAudio: ovAll, defaultAudioLang: ovDef } : {}));
              captureOfflineMetadata(meta ? meta.slug : '', epNum, getWatchEpisodeKey());
              triggerCurrentEpisodeFullDownload(getWatchEpisodeKey(), `Downloading Ep ${epNum} (${langUse.toUpperCase()})`);
            } else {
              const baseHref = hrefUrl || `/watch/${meta ? meta.slug : ''}?ep=${epNum}`;
              const u = new URL(baseHref, location.origin);
              u.searchParams.set('ep', String(epNum));
              u.searchParams.set('lang', langUse);
              const mSlug = u.pathname.match(/\/watch\/([^/?#]+)/i);
              const srv = u.searchParams.get('server') || (meta && meta.server) || 'HD-1';
              const bgMeta = {
                episodeKey: `${mSlug ? mSlug[1] : (meta && meta.slug || '')}:${epNum}:${langUse}:${srv}`,
                slug: mSlug ? mSlug[1] : (meta && meta.slug || ''),
                title: meta ? meta.title : cleanAnimeTitle(document.title, mSlug ? mSlug[1] : ''),
                ep: String(epNum),
                lang: langUse,
                server: srv,
                watchUrl: u.href,
                posterUrl: extractPosterUrl(),
                ...(ovAll !== undefined ? { downloadAllAudio: ovAll, defaultAudioLang: ovDef } : {}),
                ...(opts && opts.quality ? { quality: opts.quality } : {})
              };
              captureOfflineMetadata(bgMeta.slug, bgMeta.ep, bgMeta.episodeKey);
              sendOriginScopedBridge('queueBackgroundEpisodeDownload', bgMeta);
              showWatchToast(`Downloading Ep ${epNum} (${langUse.toUpperCase()}) in background`, true);
            }
          }, meta ? meta.lang : 'sub');
        };

        // 1) Episode List Cards: compact native badge matching exact SUB/DUB height (~18px)
        document.querySelectorAll('a.ep-card[href*="ep="], a[href*="ep="]').forEach((card) => {
          if (card.dataset.rxEpCard === '1') return;
          const href = card.getAttribute('href') || '';
          const epMatch = href.match(/[?&]ep=(\d+)/i);
          if (!epMatch) return;
          const rect = card.getBoundingClientRect();
          if (rect.width < 180 || rect.height < 64) return;
          const tags = Array.from(card.querySelectorAll('span, div')).filter((el) => {
            const txt = (el.textContent || '').trim().toUpperCase();
            return (txt === 'SUB' || txt === 'DUB') && el.children.length <= 2;
          });
          if (!tags.length) return;
          const refTag = tags[tags.length - 1];
          const badgeParent = refTag.parentElement;
          if (!badgeParent || badgeParent.querySelector('.reanimex-ep-dl-pill')) return;
          card.dataset.rxEpCard = '1';
          const epNum = epMatch[1];
          const tagH = Math.max(17, Math.min(21, Math.round(refTag.getBoundingClientRect().height || 18)));
          const pill = document.createElement('button');
          pill.type = 'button';
          pill.className = 'reanimex-ep-dl-pill';
          pill.setAttribute('data-rx-ep', epNum);
          pill.setAttribute('data-rx-href', href);
          pill.title = `Download Ep ${epNum}`;
          pill.style.cssText =
            `display:inline-flex;align-items:center;justify-content:center;height:${tagH}px;padding:0 7px;` +
            'background:#1c1f26;color:#a3e635;border:none;' +
            'clip-path:polygon(4px 0,100% 0,100% calc(100% - 4px),calc(100% - 4px) 100%,0 100%,0 4px);' +
            'cursor:pointer;flex-shrink:0;vertical-align:middle;';
          pill.innerHTML = dlSvg;
          badgeParent.appendChild(pill);
        });

        // 2) Move [ALL | CC | Mic] filter pill into Search episodes... bar behind a 1px divider
        try {
          const searchInput = document.querySelector('input[placeholder*="Search episodes" i]');
          const searchWrap = searchInput ? searchInput.parentElement : null;
          const allBtnGlobal = document.querySelector('button[title="All episodes"]')
            || Array.from(document.querySelectorAll('button')).find((bt) => /^ALL$/i.test((bt.textContent || '').trim()));
          const filterPill = allBtnGlobal ? allBtnGlobal.parentElement : null;
          if (searchWrap && filterPill && filterPill.dataset.rxMovedFilter !== '1' && filterPill.parentElement !== searchWrap) {
            filterPill.dataset.rxMovedFilter = '1';
            searchWrap.style.display = 'flex';
            searchWrap.style.alignItems = 'center';
            searchWrap.style.gap = '0px';
            searchWrap.style.borderRadius = '8px';
            searchWrap.style.border = '1px solid rgba(255,255,255,0.08)';
            searchWrap.style.background = 'rgba(255,255,255,0.04)';
            searchWrap.style.padding = '2px 4px 2px 0';
            searchWrap.style.boxSizing = 'border-box';

            searchInput.style.border = 'none';
            searchInput.style.background = 'transparent';
            searchInput.style.boxShadow = 'none';
            searchInput.style.flex = '1';
            searchInput.style.minWidth = '0';
            searchInput.style.paddingRight = '6px';

            const iconOverlay = searchWrap.querySelector('div.pointer-events-none')
              || Array.from(searchWrap.children).find((ch) => ch !== searchInput && ch !== filterPill && ch.querySelector('svg'));
            if (iconOverlay) {
              iconOverlay.classList.remove('absolute', 'top-1/2', 'right-3', '-translate-y-1/2', 'transform');
              iconOverlay.style.cssText =
                'position:static !important;top:auto !important;right:auto !important;' +
                'transform:none !important;translate:none !important;margin:0 !important;' +
                'display:inline-flex !important;align-items:center !important;justify-content:center !important;' +
                'padding:0 7px 0 4px !important;flex-shrink:0 !important;pointer-events:none !important;';
            }

            if (!searchWrap.querySelector('[data-rx-search-div="1"]')) {
              const divLine = document.createElement('span');
              divLine.setAttribute('data-rx-search-div', '1');
              divLine.style.cssText = 'width:1px;height:18px;background:rgba(255,255,255,0.12);margin-right:6px;flex-shrink:0;';
              searchWrap.appendChild(divLine);
            }

            filterPill.style.marginRight = '0';
            filterPill.style.flexShrink = '0';
            filterPill.style.height = '26px';
            searchWrap.appendChild(filterPill);
          }
        } catch (_) {}

        // 2b) Normalize [500] episode count badge & [201-300 v] range pill to identical 28px height
        try {
          const epHeadingLeaf = Array.from(document.querySelectorAll('h2, h3, h4, span')).find((el) => el.children.length === 0 && /^Episodes$/i.test((el.textContent || '').trim()));
          if (epHeadingLeaf && epHeadingLeaf.parentElement) {
            const leftCluster = epHeadingLeaf.parentElement;
            Array.from(leftCluster.children).forEach((ch) => {
              if (ch === epHeadingLeaf || ch.dataset.rxNormPill === '1') return;
              const t = (ch.textContent || '').trim();
              if (/^\d{1,4}$/.test(t) || /^\d+\s*[-–]\s*\d+/.test(t) || ch.querySelector('button')) {
                ch.dataset.rxNormPill = '1';
                ch.style.height = '28px';
                ch.style.minHeight = '28px';
                ch.style.display = 'inline-flex';
                ch.style.alignItems = 'center';
                ch.style.boxSizing = 'border-box';
                const innerBtn = ch.tagName === 'BUTTON' ? ch : ch.querySelector('button');
                if (innerBtn) {
                  innerBtn.style.height = '28px';
                  innerBtn.style.minHeight = '28px';
                  innerBtn.style.display = 'inline-flex';
                  innerBtn.style.alignItems = 'center';
                  innerBtn.style.boxSizing = 'border-box';
                }
              }
            });
          }
        } catch (_) {}

        // 2c) Episode Box Grid: anchor [↓|⇊] permanently to View Toggle on Row 1 (never moves!)
        if (!document.getElementById('reanimex-ep-dl-group')) {
          const viewToggleBtn = document.querySelector('button[aria-label="Toggle episode view"]');
          let epHeaderRow = viewToggleBtn ? viewToggleBtn.parentElement : null;
          if (!epHeaderRow) {
            const epHeadingLeaf = Array.from(document.querySelectorAll('h2, h3, h4, span')).find((el) => el.children.length === 0 && /^Episodes$/i.test((el.textContent || '').trim()));
            if (epHeadingLeaf) epHeaderRow = epHeadingLeaf.parentElement;
          }
          if (epHeaderRow && !document.getElementById('reanimex-ep-dl-group')) {
            const grp = document.createElement('div');
            grp.id = 'reanimex-ep-dl-group';
            grp.style.cssText =
              'display:inline-flex;align-items:center;height:28px;border-radius:7px;overflow:hidden;flex-shrink:0;' +
              'background:#141414;border:1px solid rgba(255,255,255,0.10);margin-right:6px;';
            const modeBtn = document.createElement('button');
            modeBtn.id = 'reanimex-ep-dl-mode-btn';
            modeBtn.type = 'button';
            modeBtn.title = 'Download Mode for Episode Boxes';
            const paintMode = () => {
              modeBtn.style.cssText =
                'display:inline-flex;align-items:center;justify-content:center;width:28px;height:100%;border:none;cursor:pointer;flex-shrink:0;transition:background 140ms ease,color 140ms ease;' +
                (epBoxDownloadMode
                  ? 'background:#84cc16;color:#050802;'
                  : 'background:transparent;color:#a1a1aa;');
            };
            modeBtn.innerHTML =
              '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">' +
              '<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>';
            paintMode();
            modeBtn.addEventListener('click', (ev) => {
              ev.preventDefault();
              ev.stopPropagation();
              epBoxDownloadMode = !epBoxDownloadMode;
              paintMode();
              showWatchToast(epBoxDownloadMode ? 'Download mode enabled' : 'Download mode off', epBoxDownloadMode);
            });
            grp.appendChild(modeBtn);
            if (viewToggleBtn && viewToggleBtn.parentElement) {
              viewToggleBtn.insertAdjacentElement('beforebegin', grp);
            } else {
              epHeaderRow.appendChild(grp);
            }
          }
        }

        document.querySelectorAll('a[href*="ep="]').forEach((box) => {
          if (box.dataset.rxEpBox === '1') return;
          const href = box.getAttribute('href') || '';
          const epMatch = href.match(/[?&]ep=(\d+)/i);
          if (!epMatch) return;
          const r = box.getBoundingClientRect();
          if (r.width === 0 || r.width > 120 || r.height > 70) return;
          box.dataset.rxEpBox = '1';
          const epNum = epMatch[1];
          let lpTimer = null;
          let lpFired = false;
          box.addEventListener('touchstart', () => {
            lpFired = false;
            lpTimer = setTimeout(() => {
              lpFired = true;
              requestEpDownload(epNum, href);
            }, 520);
          }, { passive: true });
          const clearLp = () => { if (lpTimer) { clearTimeout(lpTimer); lpTimer = null; } };
          box.addEventListener('touchend', clearLp, { passive: true });
          box.addEventListener('touchmove', clearLp, { passive: true });
          box.addEventListener('click', (ev) => {
            if (lpFired || epBoxDownloadMode) {
              ev.preventDefault();
              ev.stopPropagation();
              if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
              if (!lpFired) requestEpDownload(epNum, href);
              lpFired = false;
            }
          }, true);
        });
      } catch (_) {}
    };

    // Triggered by debounced UI patch observer (no 1.4s polling lag!)

    // Forward DevTools timeline entries to Kotlin cross-WebView buffer
    window.__reanimexForwardTimeline = (entry) => {
      try {
        sendOriginScopedBridge('recordDevToolsEvent', { event: JSON.stringify(entry) });
      } catch (_) {}
    };

    // Kotlin calls this to deliver live saved episodes JSON to the /watchlist native Downloads view
    window.__reanimexDownloadsCache = [];
    window.__reanimexSetDownloadsJson = (jsonStr) => {
      try {
        const arr = JSON.parse(String(jsonStr || '[]'));
        if (Array.isArray(arr)) {
          window.__reanimexDownloadsCache = arr;
          syncEpisodeDownloadedBadges();
        }
      } catch (_) {}
    };

    // Helper: lookup downloaded state for (slug, ep) from Kotlin-pushed window.__reanimexDownloadsCache
    let requestedDlForPath = '';
    const findDownloadForEp = (slug, epNum) => {
      const arr = Array.isArray(window.__reanimexDownloadsCache) ? window.__reanimexDownloadsCache : [];
      return arr.find((d) => {
        const epMatch = String(d.ep) === String(epNum);
        if (!epMatch) return false;
        if (!slug) return true;
        return d.slug === slug || (d.episodeKey && d.episodeKey.startsWith(slug + ':'));
      }) || null;
    };

    const syncEpisodeDownloadedBadges = () => {
      try {
        if (/\/(?:watch|anime)\//i.test(location.pathname) && requestedDlForPath !== location.pathname) {
          requestedDlForPath = location.pathname;
          sendOriginScopedBridge('requestDownloadsSnapshot', {});
        }
        const mSlug = location.pathname.match(/\/(?:watch|anime)\/([^/?#]+)/i);
        const slug = mSlug ? mSlug[1] : '';
        const dlSvg =
          '<svg xmlns="http://www.w3.org/2000/svg" width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round">' +
          '<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>';
        const checkSvg =
          '<svg xmlns="http://www.w3.org/2000/svg" width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round">' +
          '<polyline points="20 6 9 17 4 12"/></svg>';

        document.querySelectorAll('.reanimex-ep-dl-pill').forEach((pill) => {
          const ep = pill.getAttribute('data-rx-ep') || '';
          const rec = findDownloadForEp(slug, ep);
          if (rec && rec.isDownloading) {
            const rawPct = Number.isFinite(Number(rec.progressPct))
              ? Number(rec.progressPct)
              : (rec.totalSegments > 0 ? Math.round((rec.downloadedSegments / rec.totalSegments) * 100) : 0);
            const pct = Math.max(0, Math.min(100, Math.round(rawPct)));
            pill.style.background = 'rgba(132,204,22,0.22)';
            pill.style.color = '#84cc16';
            pill.innerHTML = `<span style="font:700 9.5px/1 system-ui,sans-serif;">${pct}%</span>`;
          } else if (rec && (rec.downloadedSegments > 0 || rec.totalBytes > 0)) {
            pill.style.background = '#84cc16';
            pill.style.color = '#050802';
            pill.innerHTML = checkSvg;
          } else {
            pill.style.background = '#1c1f26';
            pill.style.color = '#a3e635';
            pill.innerHTML = dlSvg;
          }
        });

        document.querySelectorAll('a[data-rx-ep-box="1"]').forEach((box) => {
          const href = box.getAttribute('href') || '';
          const epM = href.match(/[?&]ep=(\d+)/i);
          if (!epM) return;
          const rec = findDownloadForEp(slug, epM[1]);
          let dot = box.querySelector('.reanimex-box-dl-dot');
          if (rec && (rec.downloadedSegments > 0 || rec.isDownloading || rec.totalBytes > 0)) {
            if (!dot) {
              if (getComputedStyle(box).position === 'static') box.style.position = 'relative';
              dot = document.createElement('span');
              dot.className = 'reanimex-box-dl-dot';
              dot.style.cssText =
                'position:absolute;top:4px;right:4px;width:6px;height:6px;border-radius:99px;pointer-events:none;z-index:4;';
              box.appendChild(dot);
            }
            dot.style.background = rec.isDownloading ? '#38bdf8' : '#84cc16';
          } else if (dot) {
            dot.remove();
          }
        });
      } catch (_) {}
    };

    // Native Batch Download Modal with - / + steppers & quick range presets (zero keyboard shift bugs!)
    const openBatchDownloadModal = () => {
      try {
        const old = document.getElementById('reanimex-batch-modal');
        if (old) old.remove();
        const links = Array.from(document.querySelectorAll('a[href*="ep="]')).map((a) => {
          const href = a.getAttribute('href') || '';
          const m = href.match(/[?&]ep=(\d+)/i);
          return m ? { ep: parseInt(m[1], 10), href } : null;
        }).filter(Boolean);
        const byEp = new Map();
        links.forEach((l) => { if (!byEp.has(l.ep)) byEp.set(l.ep, l.href); });
        const allEps = Array.from(byEp.keys()).sort((a, b) => a - b);
        const minEp = allEps[0] || 1;
        const maxEp = allEps[allEps.length - 1] || 12;
        const curSp = new URLSearchParams(location.search);
        let fromVal = Math.max(minEp, Math.min(maxEp, parseInt(curSp.get('ep') || String(minEp), 10) || minEp));
        let toVal = Math.min(maxEp, fromVal + 4);
        let batchLang = (String(curSp.get('lang') || 'sub').toLowerCase() === 'dub') ? 'dub' : 'sub';

        const backdrop = document.createElement('div');
        backdrop.id = 'reanimex-batch-modal';
        backdrop.style.cssText =
          'position:fixed;inset:0;z-index:2147483646;background:rgba(0,0,0,0.65);overflow-y:auto;' +
          'display:flex;align-items:center;justify-content:center;padding:16px;font-family:"Inter Variable",Inter,system-ui,sans-serif;';

        const card = document.createElement('div');
        card.className = 'rx-blur-surface';
        const blurNow = Boolean(window.__REANIMEX_BLUR_UI__ || document.documentElement.classList.contains('rx-blur-on'));
        card.style.cssText =
          'width:100%;max-width:340px;margin:auto;' +
          (blurNow
            ? 'background:rgba(8,10,14,0.62);-webkit-backdrop-filter:blur(10px) saturate(125%);backdrop-filter:blur(10px) saturate(125%);'
            : 'background:rgba(0,0,0,0.80);-webkit-backdrop-filter:none;backdrop-filter:none;') +
          'border:1px solid rgba(255,255,255,0.16);border-radius:12px;padding:16px;color:#fff;box-shadow:0 16px 40px rgba(0,0,0,0.65);';

        const pillWrapCss =
          'display:inline-flex;align-items:center;flex:1;height:34px;border-radius:8px;background:rgba(14,14,18,0.85);' +
          'border:1px solid rgba(255,255,255,0.12);overflow:hidden;';
        const segBtnCss =
          'width:34px;height:100%;background:transparent;border:none;color:#e4e4e7;font-size:15px;font-weight:600;' +
          'cursor:pointer;display:flex;align-items:center;justify-content:center;flex-shrink:0;' +
          'user-select:none;-webkit-user-select:none;touch-action:manipulation;';
        const segValCss =
          'width:0;min-width:0;flex:1;height:100%;background:transparent;border:none;outline:none;padding:0 4px;' +
          'text-align:center;font-size:13.5px;font-weight:700;color:#fff;font-family:inherit;' +
          'border-left:1px solid rgba(255,255,255,0.08);border-right:1px solid rgba(255,255,255,0.08);';
        const chipCss =
          'flex:1;height:28px;border-radius:6px;background:rgba(20,20,24,0.85);border:1px solid rgba(255,255,255,0.10);' +
          'color:#a1a1aa;font-size:11px;font-weight:600;cursor:pointer;';

        let batchAllAudio = (typeof window.__rxDownloadAllAudio === 'boolean') ? window.__rxDownloadAllAudio : true;
        card.innerHTML =
          `<div style="font-size:15px;font-weight:600;margin-bottom:3px;">Batch Download</div>` +
          `<div style="font-size:12px;color:#a1a1aa;margin-bottom:10px;">Downloads sequentially in the background (Ep ${minEp}–${maxEp}).</div>` +
          `<button type="button" data-ball-audio="1" style="width:100%;display:flex;align-items:center;justify-content:space-between;padding:7px 10px;border-radius:8px;background:rgba(255,255,255,0.04);border:1px solid rgba(255,255,255,0.10);color:#fff;cursor:pointer;margin-bottom:7px;">` +
          `  <span style="font-size:12px;font-weight:600;">Download All Audio Tracks</span>` +
          `  <span id="rx-b-aa-pill" style="font-size:10.5px;font-weight:800;padding:2px 8px;border-radius:999px;"></span>` +
          `</button>` +
          `<div id="rx-b-aa-hint" style="font-size:11px;color:#a3e635;margin-bottom:6px;line-height:1.35;">All audio tracks will be saved — pick which one plays by default:</div>` +
          `<div style="display:flex;gap:6px;margin-bottom:8px;">` +
          `  <button type="button" data-blang="sub" style="flex:1;height:30px;border-radius:7px;font-size:11.5px;font-weight:700;cursor:pointer;">SUB</button>` +
          `  <button type="button" data-blang="dub" style="flex:1;height:30px;border-radius:7px;font-size:11.5px;font-weight:700;cursor:pointer;">DUB</button>` +
          `</div>` +
          `<div style="display:flex;gap:4px;margin-bottom:10px;">` +
          `  ${['auto','1080p','720p','480p','360p'].map((q) => `<button type="button" data-bqual="${q}" style="flex:1;height:26px;border-radius:6px;font-size:10.5px;font-weight:700;cursor:pointer;">${q === 'auto' ? 'Auto' : q}</button>`).join('')}` +
          `</div>` +
          `<div style="display:flex;gap:6px;margin-bottom:12px;">` +
          `  <button type="button" data-preset="5" style="${chipCss}">Next 5</button>` +
          `  <button type="button" data-preset="10" style="${chipCss}">Next 10</button>` +
          `  <button type="button" data-preset="all" style="${chipCss}">All (${maxEp})</button>` +
          `</div>` +
          `<div style="display:flex;align-items:center;gap:8px;padding:8px;border-radius:10px;background:rgba(255,255,255,0.03);border:1px solid rgba(255,255,255,0.08);margin-bottom:14px;">` +
          `  <div style="${pillWrapCss}">` +
          `    <button type="button" data-step="from:-1" style="${segBtnCss}">−</button>` +
          `    <input id="rx-b-from-val" type="text" inputmode="numeric" pattern="[0-9]*" value="${fromVal}" aria-label="Start episode" style="${segValCss}" />` +
          `    <button type="button" data-step="from:1" style="${segBtnCss}">+</button>` +
          `  </div>` +
          `  <span style="color:#71717a;font-weight:600;font-size:13px;">–</span>` +
          `  <div style="${pillWrapCss}">` +
          `    <button type="button" data-step="to:-1" style="${segBtnCss}">−</button>` +
          `    <input id="rx-b-to-val" type="text" inputmode="numeric" pattern="[0-9]*" value="${toVal}" aria-label="End episode" style="${segValCss}" />` +
          `    <button type="button" data-step="to:1" style="${segBtnCss}">+</button>` +
          `  </div>` +
          `</div>` +
          `<div style="display:flex;justify-content:flex-end;gap:8px;">` +
          `  <button type="button" data-act="cancel" style="height:34px;padding:0 14px;border-radius:7px;background:#141414;border:1px solid rgba(255,255,255,0.10);color:#d4d4d8;font-size:12.5px;font-weight:500;cursor:pointer;">Cancel</button>` +
          `  <button type="button" data-act="start" id="rx-b-start-btn" style="height:34px;padding:0 14px;border-radius:7px;background:#84cc16;border:none;color:#050802;font-size:12.5px;font-weight:700;cursor:pointer;">Download (${toVal - fromVal + 1})</button>` +
          `</div>`;

        const paintVals = (syncInputs = true) => {
          fromVal = Math.max(minEp, Math.min(maxEp, fromVal));
          toVal = Math.max(fromVal, Math.min(maxEp, toVal));
          const fv = card.querySelector('#rx-b-from-val');
          const tv = card.querySelector('#rx-b-to-val');
          const sb = card.querySelector('#rx-b-start-btn');
          if (syncInputs) {
            if (fv && document.activeElement !== fv) fv.value = String(fromVal);
            if (tv && document.activeElement !== tv) tv.value = String(toVal);
          }
          if (sb) sb.textContent = `Download (${toVal - fromVal + 1})`;
          const bPill = card.querySelector('#rx-b-aa-pill');
          const bHint = card.querySelector('#rx-b-aa-hint');
          if (bPill) {
            bPill.textContent = batchAllAudio ? 'ON' : 'OFF';
            bPill.style.background = batchAllAudio ? '#84cc16' : 'rgba(255,255,255,0.12)';
            bPill.style.color = batchAllAudio ? '#050802' : '#a1a1aa';
          }
          if (bHint) bHint.style.display = batchAllAudio ? 'block' : 'none';
          card.querySelectorAll('button[data-blang]').forEach((b) => {
            const on = b.getAttribute('data-blang') === batchLang;
            b.style.background = on ? '#84cc16' : '#141414';
            b.style.color = on ? '#050802' : '#a1a1aa';
            b.style.border = on ? '1px solid #84cc16' : '1px solid rgba(255,255,255,0.10)';
          });
        };
        paintVals(true);

        const applyStep = (stepSpec) => {
          const [which, deltaStr] = String(stepSpec || '').split(':');
          const d = parseInt(deltaStr, 10) || 0;
          if (!d) return;
          if (which === 'from') {
            fromVal = Math.max(minEp, Math.min(maxEp, fromVal + d));
            if (toVal < fromVal) toVal = fromVal;
          } else {
            toVal = Math.max(fromVal, Math.min(maxEp, toVal + d));
          }
          const fv = card.querySelector('#rx-b-from-val');
          const tv = card.querySelector('#rx-b-to-val');
          if (fv) fv.value = String(fromVal);
          if (tv) tv.value = String(toVal);
          paintVals(false);
        };

        // Tap-and-hold continuous repeat (accelerating) for - / + range buttons
        let holdDelayTimer = null;
        let holdRepeatTimer = null;
        let holdTickCount = 0;
        let suppressStepClickUntil = 0;
        const stopStepHold = () => {
          if (holdDelayTimer) { clearTimeout(holdDelayTimer); holdDelayTimer = null; }
          if (holdRepeatTimer) { clearInterval(holdRepeatTimer); holdRepeatTimer = null; }
          holdTickCount = 0;
        };
        card.querySelectorAll('button[data-step]').forEach((btn) => {
          const stepSpec = btn.getAttribute('data-step');
          btn.addEventListener('pointerdown', (ev) => {
            if (ev.button && ev.button !== 0) return;
            ev.preventDefault();
            ev.stopPropagation();
            stopStepHold();
            suppressStepClickUntil = Date.now() + 450;
            applyStep(stepSpec);
            holdDelayTimer = setTimeout(() => {
              holdTickCount = 0;
              const runTick = () => {
                holdTickCount += 1;
                suppressStepClickUntil = Date.now() + 450;
                applyStep(stepSpec);
                if (holdTickCount === 10 && holdRepeatTimer) {
                  clearInterval(holdRepeatTimer);
                  holdRepeatTimer = setInterval(runTick, 45);
                }
              };
              holdRepeatTimer = setInterval(runTick, 90);
            }, 350);
          });
          btn.addEventListener('pointerup', stopStepHold);
          btn.addEventListener('pointercancel', stopStepHold);
          btn.addEventListener('pointerleave', stopStepHold);
          btn.addEventListener('contextmenu', (ev) => ev.preventDefault());
        });

        // Tap on Start/End number to type episode range manually
        const bindRangeInput = (sel, which) => {
          const inp = card.querySelector(sel);
          if (!inp) return;
          inp.addEventListener('focus', () => {
            try { inp.select(); } catch (_) {}
          });
          inp.addEventListener('input', () => {
            const digits = inp.value.replace(/[^0-9]/g, '');
            if (inp.value !== digits) inp.value = digits;
            if (!digits) return;
            const parsed = parseInt(digits, 10);
            if (!isNaN(parsed)) {
              const clamped = Math.max(minEp, Math.min(maxEp, parsed));
              if (which === 'from') {
                fromVal = clamped;
                if (toVal < fromVal) toVal = fromVal;
              } else {
                toVal = Math.max(fromVal, clamped);
              }
              const sb = card.querySelector('#rx-b-start-btn');
              if (sb) sb.textContent = `Download (${toVal - fromVal + 1})`;
            }
          });
          const commitVal = () => {
            const parsed = parseInt(inp.value.replace(/[^0-9]/g, ''), 10);
            if (!isNaN(parsed)) {
              if (which === 'from') {
                fromVal = Math.max(minEp, Math.min(maxEp, parsed));
                if (toVal < fromVal) toVal = fromVal;
              } else {
                toVal = Math.max(minEp, Math.min(maxEp, parsed));
                if (fromVal > toVal) fromVal = toVal;
              }
            }
            const fv = card.querySelector('#rx-b-from-val');
            const tv = card.querySelector('#rx-b-to-val');
            if (fv) fv.value = String(fromVal);
            if (tv) tv.value = String(toVal);
            paintVals(false);
          };
          inp.addEventListener('blur', commitVal);
          inp.addEventListener('keydown', (ev) => {
            if (ev.key === 'Enter') {
              ev.preventDefault();
              commitVal();
              inp.blur();
            }
          });
        };
        bindRangeInput('#rx-b-from-val', 'from');
        bindRangeInput('#rx-b-to-val', 'to');

        card.addEventListener('click', (ev) => {
          ev.stopPropagation();
          const el = ev.target instanceof Element ? ev.target.closest('button') : null;
          if (!el) return;
          if (el.getAttribute('data-ball-audio')) { batchAllAudio = !batchAllAudio; paintVals(); return; }
          const bl = el.getAttribute('data-blang');
          if (bl) { batchLang = bl; paintVals(); return; }
          const step = el.getAttribute('data-step');
          if (step) {
            if (Date.now() < suppressStepClickUntil) return;
            applyStep(step);
            return;
          }
          const preset = el.getAttribute('data-preset');
          if (preset) {
            if (preset === 'all') { fromVal = minEp; toVal = maxEp; }
            else { toVal = Math.min(maxEp, fromVal + (parseInt(preset, 10) - 1)); }
            paintVals();
            return;
          }
          const act = el.getAttribute('data-act');
          if (act === 'cancel') { stopStepHold(); backdrop.remove(); return; }
          if (act === 'start') {
            const meta = getWatchEpisodeMeta();
            const poster = extractPosterUrl();
            const mSlug = location.pathname.match(/\/(?:watch|anime)\/([^/?#]+)/i);
            const slug = (meta && meta.slug) || (mSlug ? mSlug[1] : '');
            const title = (meta && meta.title) || cleanAnimeTitle(document.title, slug);
            const lang = batchLang || (meta && meta.lang) || 'sub';
            const server = (meta && meta.server) || 'HD-1';
            const items = [];
            for (let ep = fromVal; ep <= toVal; ep++) {
              const rawHref = byEp.get(ep) || `/watch/${slug}?ep=${ep}`;
              const u = new URL(rawHref, location.origin);
              u.searchParams.set('ep', String(ep));
              u.searchParams.set('lang', lang);
              const absUrl = u.href;
              items.push({
                episodeKey: `${slug}:${ep}:${lang}:${server}`,
                slug, title, ep: String(ep), lang, server, watchUrl: absUrl, posterUrl: poster
              });
            }
            stopStepHold(); backdrop.remove();
            if (items.length) {
              captureOfflineMetadata(slug, String(fromVal), items[0].episodeKey);
              sendOriginScopedBridge('queueBatchEpisodeDownload', { items, downloadAllAudio: batchAllAudio, defaultAudioLang: lang, quality: batchQual });
              showWatchToast(`Queued ${items.length} episodes (Ep ${fromVal}–${toVal})`, true);
            }
          }
        });

        backdrop.addEventListener('click', (ev) => {
          if (ev.target === backdrop) { stopStepHold(); backdrop.remove(); }
        });
        let rawBq = (localStorage.getItem('reanimex_dl_quality') || 'auto').toLowerCase();
        let batchQual = (rawBq !== 'auto' && /^\d+$/.test(rawBq)) ? (rawBq + 'p') : rawBq;
        const paintBatchQual = () => {
          card.querySelectorAll('button[data-bqual]').forEach((b) => {
            const on = b.getAttribute('data-bqual') === batchQual;
            b.style.background = on ? 'rgba(132,204,22,0.16)' : 'rgba(20,20,24,0.85)';
            b.style.border = on ? '1px solid rgba(132,204,22,0.65)' : '1px solid rgba(255,255,255,0.10)';
            b.style.color = on ? '#84cc16' : '#a1a1aa';
          });
        };
        card.querySelectorAll('button[data-bqual]').forEach((b) => {
          b.addEventListener('click', () => {
            batchQual = b.getAttribute('data-bqual') || 'auto';
            try { localStorage.setItem('reanimex_dl_quality', batchQual); } catch (_) {}
            sendOriginScopedBridge('setDownloadQuality', { quality: batchQual });
            paintBatchQual();
          });
        });
        paintBatchQual();
        backdrop.appendChild(card);
        document.body.appendChild(backdrop);
      } catch (_) {}
    };

    const injectBatchButton = () => {
      try {
        if (!/\/watch\/|\/anime\//i.test(location.pathname)) return;
        const modeBtn = document.getElementById('reanimex-ep-dl-mode-btn');
        if (!modeBtn || !modeBtn.parentElement || document.getElementById('reanimex-ep-batch-btn')) return;
        const b = document.createElement('button');
        b.id = 'reanimex-ep-batch-btn';
        b.type = 'button';
        b.title = 'Batch Download Episodes';
        // Crisp Lucide-style double-chevron-to-tray batch download icon
        b.innerHTML =
          '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">' +
          '<path d="M21 16v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3"/>' +
          '<polyline points="7 6 12 11 17 6"/>' +
          '<polyline points="7 12 12 17 17 12"/></svg>';
        modeBtn.style.display = 'none';
        b.style.cssText =
          'display:inline-flex;align-items:center;justify-content:center;width:32px;height:100%;border:none;cursor:pointer;flex-shrink:0;' +
          'background:transparent;color:#84cc16;';
        b.addEventListener('click', (ev) => {
          ev.preventDefault();
          ev.stopPropagation();
          openBatchDownloadModal();
        });
        modeBtn.parentElement.appendChild(b);
      } catch (_) {}
    };

    // 0) Authoritative Login Detection (same-origin /api/v1/user/settings + header fallback)
    window.__rxSiteLoggedIn = true; // Safe default: never falsely bounce signed-in users to Downloads
    window.__rxLoginCheckState = 'pending';
    const updateLibNavLabel = () => {
      try {
        const isGuest = window.__rxSiteLoggedIn === false;
        document.querySelectorAll('[data-rx-lib-nav="1"]').forEach((el) => {
          const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
          let node;
          while ((node = walker.nextNode())) {
            const v = (node.nodeValue || '').trim();
            if (/^(settings|library|downloads)$/i.test(v)) {
              node.nodeValue = isGuest ? 'DOWNLOADS' : 'LIBRARY';
              break;
            }
          }
        });
      } catch (_) {}
    };
    const refreshSiteLoginStatus = () => {
      try {
        if (!/^https?:/i.test(location.protocol)) return;
        fetch('/api/v1/user/settings', { method: 'GET', credentials: 'include', cache: 'no-store' })
          .then((res) => {
            if (res.status === 200) {
              window.__rxSiteLoggedIn = true;
              window.__rxLoginCheckState = 'logged_in';
            } else if (res.status === 401 || res.status === 403) {
              window.__rxSiteLoggedIn = false;
              window.__rxLoginCheckState = 'logged_out';
            }
            updateLibNavLabel();
          })
          .catch(() => {
            // Fallback: check header for explicit Login/Sign-in button with no avatar
            try {
              const hdr = document.querySelector('header');
              if (hdr) {
                const hasAvatar = !!hdr.querySelector('img.rounded-full, .avatar-frame-overlay');
                const hasLoginBtn = Array.from(hdr.querySelectorAll('a, button')).some((b) => /^(log\s*in|sign\s*in)$/i.test((b.textContent || '').trim()));
                if (!hasAvatar && hasLoginBtn) {
                  window.__rxSiteLoggedIn = false;
                  window.__rxLoginCheckState = 'logged_out_dom';
                  updateLibNavLabel();
                }
              }
            } catch (_) {}
          });
      } catch (_) {}
    };
    refreshSiteLoginStatus();
    window.addEventListener('pageshow', refreshSiteLoginStatus);
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'visible') refreshSiteLoginStatus();
    });

    // 1) Bottom Nav: Swap SETTINGS -> LIBRARY (or DOWNLOADS when confirmed logged out)
    let lastNavPatchedPath = '';
    const patchNavigationAndProfileMenu = () => {
      try {
        const curPath = location.pathname || '';
        const hasPatchedLibNav = !!document.querySelector('[data-rx-lib-nav="1"]');
        const hasUnpatchedProf = !!document.querySelector('a[href="/profile"]:not([data-rx-prof-renamed="1"]), a[href^="/profile?"]:not([data-rx-prof-renamed="1"])');
        if (hasPatchedLibNav && curPath === lastNavPatchedPath && !hasUnpatchedProf) return;
        document.querySelectorAll('a[href="/profile"], a[href^="/profile?"]').forEach((a) => {
          if (a.dataset.rxProfRenamed === '1') return;
          const txt = (a.textContent || '').trim();
          if (/^profile$/i.test(txt)) {
            a.dataset.rxProfRenamed = '1';
            const walker = document.createTreeWalker(a, NodeFilter.SHOW_TEXT);
            let node;
            while ((node = walker.nextNode())) {
              if (/^profile$/i.test((node.nodeValue || '').trim())) {
                node.nodeValue = node.nodeValue.replace(/Profile/i, 'Profile / Settings');
                break;
              }
            }
          }
        });

        const libSvg =
          '<svg xmlns="http://www.w3.org/2000/svg" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">' +
          '<path d="M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H19a1 1 0 0 1 1 1v18a1 1 0 0 1-1 1H6.5a1 1 0 0 1 0-5H20"/><path d="M12 6v7l2-1 2 1V6"/></svg>';

        const navItems = Array.from(document.querySelectorAll('nav a, nav button')).filter((el) => {
          const r = el.getBoundingClientRect();
          return r.top >= window.innerHeight - 110 && r.height >= 28;
        });

        navItems.forEach((el) => {
          const txt = (el.textContent || '').trim().toUpperCase();
          if (txt === 'SETTINGS' || el.dataset.rxLibNav === '1') {
            if (el.dataset.rxLibNav !== '1') {
              el.dataset.rxLibNav = '1';
              if (el.tagName === 'A') el.setAttribute('href', '/watchlist');
              const svg = el.querySelector('svg');
              if (svg) svg.outerHTML = libSvg;
              const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
              let node;
              while ((node = walker.nextNode())) {
                if (/settings/i.test(node.nodeValue || '')) {
                  node.nodeValue = node.nodeValue.replace(/settings/i, 'LIBRARY');
                }
              }
              el.addEventListener('click', (ev) => {
                ev.preventDefault();
                ev.stopPropagation();
                if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
                if (window.__rxSiteLoggedIn === false) {
                  sendOriginScopedBridge('openNativeDownloadsTab', {});
                  return;
                }
                if (!/^\/watchlist/i.test(location.pathname)) {
                  const existingWl = document.querySelector('a[href="/watchlist"]');
                  if (existingWl && existingWl !== el) {
                    existingWl.click();
                  } else {
                    const tmpA = document.createElement('a');
                    tmpA.href = '/watchlist';
                    tmpA.style.display = 'none';
                    document.body.appendChild(tmpA);
                    tmpA.click();
                    tmpA.remove();
                  }
                }
              }, true);
            }
            // Toggle ONLY Re:ANIME's native active class on .bn-item (zero child cloning -> never duplicates sibling icons!)
            const onWl = /^\/watchlist/i.test(location.pathname);
            el.querySelectorAll('[data-rx-nav-ind="1"]').forEach((n) => n.remove());
            if (!window.__rxNavActiveClass) {
              const sibs = navItems.filter((s) => s !== el);
              const classCounts = {};
              sibs.forEach((s) => { const c = (s.className || '').trim(); classCounts[c] = (classCounts[c] || 0) + 1; });
              const activeSib = sibs.find((s) => /active/i.test(s.className || '') || s.getAttribute('aria-current') === 'page')
                || sibs.find((s) => (classCounts[(s.className || '').trim()] || 0) === 1 && sibs.length >= 3);
              if (activeSib) window.__rxNavActiveClass = (activeSib.className || '').trim();
            }
            if (el.dataset.rxOrigClass === undefined) el.dataset.rxOrigClass = (el.className || '').replace(/(text-primary|active)/g, '').trim();
            el.setAttribute('aria-current', onWl ? 'page' : 'false');
            if (onWl) {
              el.className = window.__rxNavActiveClass || (el.dataset.rxOrigClass + ' active').trim();
            } else {
              el.className = el.dataset.rxOrigClass;
            }
            el.style.color = '';
          }
        });
        updateLibNavLabel();
        if (navItems.length > 0 && document.querySelector('[data-rx-lib-nav="1"]')) {
          lastNavPatchedPath = curPath;
        }
      } catch (_) {}
    };

    // 2) Clean "Watchlist | Downloads" Pill Bar on /watchlist -> Tapping Downloads opens dedicated Native Downloads Tab!
    const injectWatchlistDownloadsBar = () => {
      try {
        if (!/^\/watchlist/i.test(location.pathname)) return;
        if (document.getElementById('reanimex-wl-mode-bar')) return;
        const h1 = Array.from(document.querySelectorAll('h1')).find((el) => /watchlist/i.test(el.textContent || ''));
        if (!h1 || !h1.parentElement) return;

        const bar = document.createElement('div');
        bar.id = 'reanimex-wl-mode-bar';
        bar.style.cssText =
          'display:inline-flex;width:204px;height:36px;gap:3px;padding:3px;border-radius:9px;background:#0a0b0e;' +
          'border:1px solid rgba(255,255,255,0.12);margin:12px auto 0 auto;box-sizing:border-box;';
        bar.innerHTML =
          '<button type="button" data-mode="wl" style="flex:1;height:100%;padding:0;border-radius:6px;font-size:12px;font-weight:700;border:none;background:#18181b;color:#84cc16;cursor:pointer;display:flex;align-items:center;justify-content:center;">Watchlist</button>' +
          '<button type="button" data-mode="dl" style="flex:1;height:100%;padding:0;border-radius:6px;font-size:12px;font-weight:600;border:none;background:transparent;color:#a1a1aa;cursor:pointer;display:flex;align-items:center;justify-content:center;">Downloads</button>';

        const openInlineDownloadsInWatchlist = () => {
          try {
            const mainEl = document.querySelector('main') || h1.closest('section')?.parentElement || document.body;
            if (!mainEl) {
              sendOriginScopedBridge('openNativeDownloadsTab', {});
              return;
            }
            if (!window.__REANIMEX_RENDER_DOWNLOADS__) {
              sendOriginScopedBridge('openNativeDownloadsTab', {});
              return;
            }
            let dlHost = document.getElementById('reanimex-downloads-view');
            if (!dlHost) {
              // Hide existing Watchlist children cleanly without mutating Svelte nodes
              Array.from(mainEl.children).forEach((child) => {
                if (child.id !== 'reanimex-downloads-view') {
                  child.classList.add('reanimex-wl-hidden');
                }
              });
              dlHost = document.createElement('div');
              dlHost.id = 'reanimex-downloads-view';
              mainEl.appendChild(dlHost);
            }
            const closeInlineDownloads = () => {
              try {
                const host = document.getElementById('reanimex-downloads-view');
                if (host) host.remove();
                const sheet = document.getElementById('rx-dl-sheet-backdrop');
                if (sheet) sheet.remove();
                document.querySelectorAll('.reanimex-wl-hidden').forEach((el) => el.classList.remove('reanimex-wl-hidden'));
              } catch (_) {}
            };
            window.__reanimexCloseInlineDownloads = closeInlineDownloads;
            window.__REANIMEX_APPLY_DOWNLOADS__ = (snapshot) => {
              const host = document.getElementById('reanimex-downloads-view');
              if (host && window.__REANIMEX_RENDER_DOWNLOADS__) {
                window.__REANIMEX_RENDER_DOWNLOADS__(host, snapshot, {
                  isOffline: false,
                  onCloseToWatchlist: closeInlineDownloads
                });
              }
            };
            const cached = window.__REANIMEX_LAST_DOWNLOADS_SNAPSHOT__ || { episodes: [] };
            window.__REANIMEX_APPLY_DOWNLOADS__(cached);
            sendOriginScopedBridge('requestDownloadsSnapshot', {});
          } catch (_) {
            sendOriginScopedBridge('openNativeDownloadsTab', {});
          }
        };
        window.__reanimexOpenInlineDownloads = openInlineDownloadsInWatchlist;

        bar.addEventListener('click', (ev) => {
          const b = ev.target instanceof Element ? ev.target.closest('button[data-mode]') : null;
          if (!b) return;
          if (b.getAttribute('data-mode') === 'dl') {
            openInlineDownloadsInWatchlist();
          }
        });

        const wrap = document.createElement('div');
        wrap.style.cssText = 'display:flex;justify-content:center;width:100%;';
        wrap.appendChild(bar);
        h1.parentElement.appendChild(wrap);

        // Bind horizontal swipe gesture on /watchlist <-> Inline Downloads (resilient to SPA re-renders & screenshot freezes)
        if (!window.__reanimexWlSwipeBound) {
          window.__reanimexWlSwipeBound = true;
          let sx = 0, sy = 0, st = 0, active = false;
          const resetSwipe = () => { active = false; };
          document.addEventListener('touchstart', (ev) => {
            if (!/^\/watchlist/i.test(location.pathname)) { active = false; return; }
            if (!ev.touches || ev.touches.length !== 1) { active = false; return; }
            const tgt = ev.target instanceof Element ? ev.target : null;
            if (tgt && tgt.closest('input, textarea, select, [role="slider"], #rx-dl-sheet-backdrop, #rx-dl-confirm-backdrop, #reanimex-dl-confirm')) {
              active = false;
              return;
            }
            sx = ev.touches[0].clientX;
            sy = ev.touches[0].clientY;
            st = Date.now();
            active = true;
          }, { passive: true, capture: true });
          document.addEventListener('touchend', (ev) => {
            if (!active) return;
            active = false;
            if (!/^\/watchlist/i.test(location.pathname)) return;
            const t = ev.changedTouches && ev.changedTouches[0];
            if (!t) return;
            const dx = t.clientX - sx;
            const dy = t.clientY - sy;
            const dt = Date.now() - st;
            const absDx = Math.abs(dx);
            const absDy = Math.abs(dy);
            const qualifies = ((dt < 1200 && absDx > 72) || absDx > 110) && absDx > absDy * 1.4;
            if (qualifies) {
              if (dx < 0 && typeof window.__reanimexOpenInlineDownloads === 'function') {
                window.__reanimexOpenInlineDownloads();
              } else if (dx > 0 && typeof window.__reanimexCloseInlineDownloads === 'function') {
                window.__reanimexCloseInlineDownloads();
              }
            }
          }, { passive: true, capture: true });
          document.addEventListener('touchcancel', resetSwipe, { passive: true, capture: true });
          window.addEventListener('blur', resetSwipe, { passive: true });
          document.addEventListener('visibilitychange', () => { if (document.hidden) resetSwipe(); }, { passive: true });
        }
      } catch (_) {}
    };

    let uiPatchQueued = false;
    let navRafQueued = false;
    let lastFastNavAt = 0;
    let lastWlCacheSig = '';
    const cacheWatchlistStatuses = () => {
      try {
        if (!/^\/watchlist/i.test(location.pathname)) return;
        const statuses = {};
        const validSet = new Set(['WATCHING', 'COMPLETED', 'PLANNING', 'PAUSED', 'REWATCHING', 'DROPPED', 'ON HOLD']);
        const links = document.querySelectorAll('a[href*="/anime/"], a[href*="/watch/"]');
        links.forEach((a) => {
          const href = a.getAttribute('href') || '';
          const m = href.match(/\/(?:anime|watch)\/([^/?#]+)/i);
          if (!m) return;
          const slug = decodeURIComponent(m[1]).toLowerCase();
          const card = a.closest('article, li, [class*="card"], div') || a;
          const badgeCandidates = card.querySelectorAll('span, div, p');
          let foundStatus = '';
          for (let i = 0; i < badgeCandidates.length; i++) {
            const el = badgeCandidates[i];
            if (el.children && el.children.length > 0) continue;
            const txt = (el.textContent || '').trim().toUpperCase();
            if (validSet.has(txt)) {
              foundStatus = txt === 'ON HOLD' ? 'PAUSED' : txt;
              break;
            }
          }
          if (foundStatus) {
            statuses[slug] = foundStatus;
            const cleanTitle = (a.getAttribute('title') || a.textContent || '').trim().toLowerCase().replace(/\s+/g, ' ');
            if (cleanTitle && cleanTitle.length >= 2 && cleanTitle.length <= 120) {
              statuses['t:' + cleanTitle] = foundStatus;
            }
          }
        });
        const keys = Object.keys(statuses);
        if (!keys.length) return;
        const sig = keys.length + ':' + keys.slice(0, 12).map((k) => k + '=' + statuses[k]).join('|');
        if (sig === lastWlCacheSig) return;
        lastWlCacheSig = sig;
        window.__REANIMEX_WATCHLIST_STATUSES__ = Object.assign({}, window.__REANIMEX_WATCHLIST_STATUSES__ || {}, statuses);
        sendOriginScopedBridge('saveWatchlistStatuses', { statuses });
      } catch (_) {}
    };

    const runUiPatches = () => {
      uiPatchQueued = false;
      const p = (location.pathname || '').toLowerCase();
      patchNavigationAndProfileMenu();
      if (p.includes('/watchlist')) {
        injectWatchlistDownloadsBar();
        cacheWatchlistStatuses();
      }
      if (p.includes('/watch/') || p.includes('/anime/')) {
        injectEpisodeDownloadControls();
        injectBatchButton();
        syncEpisodeDownloadedBadges();
      }
    };
    const isIgnoredPlayerMutation = (mutations) => {
      if (!Array.isArray(mutations) || !mutations.length) return false;
      for (let i = 0; i < mutations.length; i++) {
        const t = mutations[i] && mutations[i].target;
        const el = t && t.nodeType === 1 ? t : (t && t.parentElement);
        if (!el || !el.closest) return false;
        if (!el.closest('.art-video-player, .libassjs-canvas, [data-rx-watch-actions], [data-rx-lib-nav], .rx-watch-dl-btn')) {
          return false;
        }
      }
      return true;
    };
    const scheduleFastNavPatch = () => {
      if (navRafQueued) return;
      const now = Date.now();
      if (now - lastFastNavAt < 250) return;
      navRafQueued = true;
      lastFastNavAt = now;
      (window.requestAnimationFrame || ((fn) => setTimeout(fn, 16)))(() => {
        navRafQueued = false;
        const needsLib = !document.querySelector('[data-rx-lib-nav="1"]');
        const needsProf = !!document.querySelector('a[href="/profile"]:not([data-rx-prof-renamed="1"]), a[href^="/profile?"]:not([data-rx-prof-renamed="1"])');
        if (needsLib || needsProf) patchNavigationAndProfileMenu();
      });
    };
    const scheduleUiPatch = (mutations) => {
      if (isIgnoredPlayerMutation(mutations)) return;
      scheduleFastNavPatch();
      if (uiPatchQueued) return;
      uiPatchQueued = true;
      setTimeout(runUiPatches, 450);
    };
    try {
      const mo = new MutationObserver(scheduleUiPatch);
      mo.observe(document.documentElement || document.body, { childList: true, subtree: true });
    } catch (_) {}
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', runUiPatches, { once: true });
    } else {
      runUiPatches();
    }

    // Lightweight Per-Route Scroll Position Restorer (replaces Stacked WebView!)
    (() => {
      const SCROLL_KEY = 'rx_scroll_positions_v1';
      let saveScrollTimer = null;
      const routeKey = () => (location.pathname + location.search);
      const readMap = () => {
        try { return JSON.parse(sessionStorage.getItem(SCROLL_KEY) || '{}'); } catch (_) { return {}; }
      };
      const saveNow = () => {
        try {
          const y = Math.round(window.scrollY || 0);
          if (y < 0) return;
          const map = readMap();
          map[routeKey()] = y;
          const keys = Object.keys(map);
          if (keys.length > 30) delete map[keys[0]];
          sessionStorage.setItem(SCROLL_KEY, JSON.stringify(map));
        } catch (_) {}
      };
      const restoreNow = () => {
        try {
          const map = readMap();
          const targetY = Number(map[routeKey()] || 0);
          if (targetY <= 40) return;
          let tries = 0;
          const attempt = () => {
            tries++;
            if (document.documentElement.scrollHeight >= targetY + window.innerHeight * 0.5 || tries >= 8) {
              window.scrollTo(0, targetY);
            } else {
              setTimeout(attempt, 180);
            }
          };
          setTimeout(attempt, 120);
        } catch (_) {}
      };
      window.addEventListener('scroll', () => {
        if (saveScrollTimer) return;
        saveScrollTimer = setTimeout(() => { saveScrollTimer = null; saveNow(); }, 350);
      }, { passive: true });
      window.addEventListener('popstate', () => { restoreNow(); scheduleUiPatch(); });
      window.addEventListener('pageshow', () => { restoreNow(); });
    })();

    setTimeout(checkPendingAutoDownload, 800);


    // 5) Real CSS backdrop-filter Frosted Glass Floating Settings & REC Pills (60fps live WebView blur!)
    (() => {
      if (window.__rxFrostedFabsInit) return;
      window.__rxFrostedFabsInit = true;
      let host = null;
      let shadow = null;
      let setBtn = null;
      let recBtn = null;
      let recLabelEl = null;
      let recCloseEl = null;
      let recToastEl = null;
      let isRecDragging = false;
      let recCloseConfirm = false;
      let recCloseTimer = null;
      let fabCfg = { showSettings: true, dockedRight: true, yRatio: 0.34, showRec: false, recActive: false, recText: 'REC', recX: 0.78, recY: 0.14 };

      const ensureDom = () => {
        if (host && document.documentElement.contains(host)) return;
        host = document.createElement('div');
        host.id = 'reanimex-frosted-fabs';
        host.style.cssText = 'position:fixed;inset:0;pointer-events:none;z-index:2147483640;';
        const blurInit = document.documentElement.classList.contains('rx-blur-off') ? false : (window.__REANIMEX_BLUR_UI__ !== false);
        host.classList.toggle('rx-blur-on', blurInit);
        host.classList.toggle('rx-blur-off', !blurInit);
        shadow = host.attachShadow({ mode: 'open' });
        shadow.innerHTML = `
          <style>
            .rx-glass {
              position: fixed;
              pointer-events: auto;
              display: none;
              align-items: center;
              justify-content: center;
              background: rgba(6, 8, 12, 0.68);
              -webkit-backdrop-filter: blur(10px) saturate(125%);
              backdrop-filter: blur(10px) saturate(125%);
              border: 1px solid rgba(255, 255, 255, 0.22);
              box-shadow: 0 6px 22px rgba(0, 0, 0, 0.42), inset 0 1px 0 rgba(255, 255, 255, 0.18);
              color: #e4e4e7;
              user-select: none;
              -webkit-user-select: none;
              touch-action: none;
              cursor: pointer;
              transition: left 180ms cubic-bezier(.16,1,.3,1), border-color 140ms ease, transform 120ms ease;
            }
            :host(.rx-blur-off) .rx-glass {
              background: rgba(0, 0, 0, 0.95);
              -webkit-backdrop-filter: none;
              backdrop-filter: none;
            }
            .rx-glass:active { transform: scale(0.94); }
            #rx-set-fab {
              width: 34px;
              height: 44px;
            }
            #rx-set-fab.dock-r {
              border-radius: 12px 0 0 12px;
              border-right: none;
            }
            #rx-set-fab.dock-l {
              border-radius: 0 12px 12px 0;
              border-left: none;
            }
            #rx-rec-fab {
              height: 30px;
              padding: 0 5px 0 10px;
              gap: 6px;
              border-radius: 999px;
              background: rgba(10, 13, 18, 0.56);
              -webkit-backdrop-filter: blur(10px) saturate(125%);
              backdrop-filter: blur(10px) saturate(125%);
              border: 1px solid rgba(255, 255, 255, 0.16);
              box-shadow: 0 4px 16px rgba(0, 0, 0, 0.36), inset 0 1px 0 rgba(255, 255, 255, 0.12);
              font: 700 11px/1 "Inter Variable", Inter, system-ui, sans-serif;
              letter-spacing: 0.06em;
              color: #e4e4e7;
            }
            #rx-rec-dot {
              width: 6px;
              height: 6px;
              border-radius: 999px;
              background: #84cc16;
              box-shadow: 0 0 6px rgba(132, 204, 22, 0.85);
              pointer-events: none;
              flex-shrink: 0;
            }
            #rx-rec-fab.is-rec {
              color: #fca5a5;
              border-color: rgba(239, 68, 68, 0.55);
            }
            #rx-rec-fab.is-rec #rx-rec-dot {
              background: #ef4444;
              box-shadow: 0 0 7px rgba(239, 68, 68, 0.92);
            }
            #rx-rec-label {
              pointer-events: none;
              white-space: nowrap;
            }
            #rx-rec-div {
              width: 1px;
              height: 12px;
              background: rgba(255, 255, 255, 0.14);
              pointer-events: none;
              flex-shrink: 0;
            }
            #rx-rec-close {
              width: 20px;
              height: 20px;
              border-radius: 999px;
              display: inline-flex;
              align-items: center;
              justify-content: center;
              color: rgba(228, 228, 231, 0.68);
              background: transparent;
              border: none;
              transition: background 140ms ease, color 140ms ease, transform 120ms ease;
            }
            #rx-rec-close.is-confirm {
              color: #ffffff;
              background: rgba(239, 68, 68, 0.90);
              transform: scale(1.06);
            }
            #rx-rec-toast {
              position: fixed;
              left: 50%;
              bottom: 76px;
              transform: translateX(-50%);
              pointer-events: none;
              display: none;
              padding: 7px 13px;
              border-radius: 999px;
              background: rgba(15, 18, 24, 0.92);
              border: 1px solid rgba(239, 68, 68, 0.55);
              color: #fca5a5;
              font: 600 11.5px/1.2 "Inter Variable", Inter, system-ui, sans-serif;
              white-space: nowrap;
              box-shadow: 0 6px 20px rgba(0, 0, 0, 0.45);
            }
          </style>
          <div id="rx-set-fab" class="rx-glass dock-r" title="Re:anime X Settings">
            <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <line x1="4" x2="4" y1="21" y2="14"/><line x1="4" x2="4" y1="10" y2="3"/>
              <line x1="12" x2="12" y1="21" y2="12"/><line x1="12" x2="12" y1="8" y2="3"/>
              <line x1="20" x2="20" y1="21" y2="16"/><line x1="20" x2="20" y1="12" y2="3"/>
              <line x1="2" x2="6" y1="14" y2="14"/><line x1="10" x2="14" y1="8" y2="8"/>
              <line x1="18" x2="22" y1="16" y2="16"/>
            </svg>
          </div>
          <div id="rx-rec-fab" class="rx-glass"><span id="rx-rec-dot"></span><span id="rx-rec-label">REC</span><span id="rx-rec-div"></span><span id="rx-rec-close" title="Hide Snapshot pill"><svg width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><line x1="18" y1="6" x2="6" y2="18"/><line x1="6" y1="6" x2="18" y2="18"/></svg></span></div>
          <div id="rx-rec-toast"></div>
        `;
        setBtn = shadow.getElementById('rx-set-fab');
        recBtn = shadow.getElementById('rx-rec-fab');
        recLabelEl = shadow.getElementById('rx-rec-label');
        recCloseEl = shadow.getElementById('rx-rec-close');
        recToastEl = shadow.getElementById('rx-rec-toast');

        // Drag + tap for Settings pill
        let sDrag = false, sMoved = false, sStartX = 0, sStartY = 0, sOrigX = 0, sOrigY = 0;
        setBtn.addEventListener('pointerdown', (e) => {
          sDrag = true; sMoved = false;
          setBtn.setPointerCapture(e.pointerId);
          setBtn.style.transition = 'none';
          const r = setBtn.getBoundingClientRect();
          sStartX = e.clientX; sStartY = e.clientY;
          sOrigX = r.left; sOrigY = r.top;
        });
        setBtn.addEventListener('pointermove', (e) => {
          if (!sDrag) return;
          const dx = e.clientX - sStartX, dy = e.clientY - sStartY;
          if (Math.hypot(dx, dy) > 6) sMoved = true;
          if (!sMoved) return;
          const nx = Math.max(0, Math.min(window.innerWidth - 34, sOrigX + dx));
          const ny = Math.max(48, Math.min(window.innerHeight - 96, sOrigY + dy));
          setBtn.style.left = nx + 'px';
          setBtn.style.top = ny + 'px';
          setBtn.style.right = 'auto';
        });
        setBtn.addEventListener('pointerup', (e) => {
          if (!sDrag) return;
          sDrag = false;
          setBtn.style.transition = '';
          if (!sMoved) {
            sendOriginScopedBridge('openSettings', {});
            return;
          }
          const r = setBtn.getBoundingClientRect();
          const dockRight = (r.left + r.width / 2) >= window.innerWidth / 2;
          const yRatio = Math.max(0.08, Math.min(0.82, r.top / Math.max(1, window.innerHeight)));
          fabCfg.dockedRight = dockRight;
          fabCfg.yRatio = yRatio;
          paintFabs();
          sendOriginScopedBridge('saveFabPos', { dockedRight: dockRight, yRatio });
        });

        // 2-tap close button on REC pill (1st tap turns red + toast, 2nd tap turns pill off)
        const resetRecCloseConfirm = () => {
          recCloseConfirm = false;
          if (recCloseTimer) { clearTimeout(recCloseTimer); recCloseTimer = null; }
          if (recCloseEl) recCloseEl.classList.remove('is-confirm');
          if (recToastEl) recToastEl.style.display = 'none';
        };
        if (recCloseEl) {
          recCloseEl.addEventListener('pointerdown', (e) => {
            e.stopPropagation();
          });
          recCloseEl.addEventListener('click', (e) => {
            e.stopPropagation();
            if (!recCloseConfirm) {
              recCloseConfirm = true;
              recCloseEl.classList.add('is-confirm');
              if (recToastEl) {
                recToastEl.textContent = 'Tap ✕ again to turn off Snapshot pill';
                recToastEl.style.display = 'block';
              }
              if (recCloseTimer) clearTimeout(recCloseTimer);
              recCloseTimer = setTimeout(resetRecCloseConfirm, 3000);
            } else {
              resetRecCloseConfirm();
              sendOriginScopedBridge('hideFloatingSnapshot', {});
            }
          });
        }

        // Smooth free drag + tap + long-press for REC pill
        let rDrag = false, rMoved = false, rStartX = 0, rStartY = 0, rOrigX = 0, rOrigY = 0, rLp = null, rLpFired = false;
        recBtn.addEventListener('pointerdown', (e) => {
          if (recCloseEl && (e.target === recCloseEl || recCloseEl.contains(e.target))) return;
          rDrag = true; isRecDragging = true; rMoved = false; rLpFired = false;
          try { recBtn.setPointerCapture(e.pointerId); } catch (_) {}
          recBtn.style.transition = 'none';
          const r = recBtn.getBoundingClientRect();
          rStartX = e.clientX; rStartY = e.clientY;
          rOrigX = r.left; rOrigY = r.top;
          rLp = setTimeout(() => {
            if (!rMoved) {
              rLpFired = true;
              sendOriginScopedBridge('openDevToolsExport', {});
            }
          }, 520);
        });
        recBtn.addEventListener('pointermove', (e) => {
          if (!rDrag) return;
          const dx = e.clientX - rStartX, dy = e.clientY - rStartY;
          if (Math.hypot(dx, dy) > 5) {
            rMoved = true;
            if (rLp) { clearTimeout(rLp); rLp = null; }
            if (recCloseConfirm) resetRecCloseConfirm();
          }
          if (!rMoved) return;
          const w = Math.max(74, recBtn.offsetWidth || 84);
          const h = Math.max(32, recBtn.offsetHeight || 32);
          const nx = Math.max(4, Math.min(window.innerWidth - w - 4, rOrigX + dx));
          const ny = Math.max(12, Math.min(window.innerHeight - h - 12, rOrigY + dy));
          recBtn.style.left = nx + 'px';
          recBtn.style.top = ny + 'px';
        });
        recBtn.addEventListener('pointercancel', () => {
          if (rLp) { clearTimeout(rLp); rLp = null; }
          rDrag = false;
          isRecDragging = false;
          rMoved = false;
          recBtn.style.transition = '';
        });
        recBtn.addEventListener('pointerup', () => {
          if (rLp) { clearTimeout(rLp); rLp = null; }
          if (!rDrag) return;
          rDrag = false;
          isRecDragging = false;
          recBtn.style.transition = '';
          if (rLpFired) return;
          if (!rMoved) {
            sendOriginScopedBridge('toggleDevToolsRec', {});
            return;
          }
          const r = recBtn.getBoundingClientRect();
          const xRatio = Math.max(0.01, Math.min(0.95, r.left / Math.max(1, window.innerWidth)));
          const yRatio = Math.max(0.02, Math.min(0.94, r.top / Math.max(1, window.innerHeight)));
          fabCfg.recX = xRatio; fabCfg.recY = yRatio;
          sendOriginScopedBridge('saveRecPos', { xRatio, yRatio });
        });

        (document.documentElement || document.body).appendChild(host);
      };

      // Notify native MainActivity whenever any WebView modal is open (event-driven, zero polling)
      let lastOverlaySent = false;
      const syncWebOverlayState = () => {
        try {
          const hasModal = Boolean(
            document.getElementById('reanimex-batch-modal') ||
            document.getElementById('reanimex-dl-modal') ||
            document.getElementById('reanimex-dl-confirm') ||
            document.getElementById('reanimex-dl-mini-popup')
          );
          if (hasModal !== lastOverlaySent) {
            lastOverlaySent = hasModal;
            sendOriginScopedBridge('setWebOverlayActive', { active: hasModal });
          }
        } catch (_) {}
      };
      window.__rxSyncOverlayState = syncWebOverlayState;
      try {
        document.addEventListener('click', () => setTimeout(syncWebOverlayState, 60), { passive: true, capture: true });
        document.addEventListener('keydown', () => setTimeout(syncWebOverlayState, 60), { passive: true, capture: true });
        const bodyObs = new MutationObserver(() => syncWebOverlayState());
        const attachBodyObs = () => {
          if (document.body) bodyObs.observe(document.body, { childList: true });
          else setTimeout(attachBodyObs, 250);
        };
        attachBodyObs();
      } catch (_) {}

      const paintFabs = () => {
        ensureDom();
        const isFs = Boolean(document.fullscreenElement || document.webkitFullscreenElement);
        if (setBtn) {
          setBtn.style.display = fabCfg.showSettings ? 'flex' : 'none';
          setBtn.style.opacity = isFs ? '0.45' : '1';
          setBtn.classList.toggle('dock-r', Boolean(fabCfg.dockedRight));
          setBtn.classList.toggle('dock-l', !fabCfg.dockedRight);
          setBtn.style.left = fabCfg.dockedRight ? (window.innerWidth - 34) + 'px' : '0px';
          setBtn.style.top = Math.round(Math.max(48, Math.min(window.innerHeight - 96, window.innerHeight * Number(fabCfg.yRatio || 0.34)))) + 'px';
        }
        if (recBtn) {
          recBtn.style.display = fabCfg.showRec ? 'flex' : 'none';
          recBtn.classList.toggle('is-rec', Boolean(fabCfg.recActive));
          if (recLabelEl) recLabelEl.textContent = String(fabCfg.recText || 'REC');
          if (!isRecDragging) {
            const w = Math.max(74, recBtn.offsetWidth || 84);
            const h = Math.max(32, recBtn.offsetHeight || 32);
            recBtn.style.left = Math.round(Math.max(4, Math.min(window.innerWidth - w - 4, window.innerWidth * Number(fabCfg.recX || 0.78)))) + 'px';
            recBtn.style.top = Math.round(Math.max(12, Math.min(window.innerHeight - h - 12, window.innerHeight * Number(fabCfg.recY || 0.14)))) + 'px';
          }
        }
      };

      window.__reanimexUpdateFabs = (next) => {
        try {
          if (next && typeof next === 'object') Object.assign(fabCfg, next);
          paintFabs();
        } catch (_) {}
      };
      window.addEventListener('resize', () => { try { paintFabs(); } catch (_) {} }, { passive: true });
      document.addEventListener('fullscreenchange', () => { try { paintFabs(); } catch (_) {} });
      setTimeout(() => { try { sendOriginScopedBridge('requestFabConfig', {}); } catch (_) {} }, 250);
    })();

    // Helper called by Kotlin to update the watchpage Buffer ring AND player iframe gray buffered bar
    const RX_BUF_RING_CIRC = 59.6903; // 2 * Math.PI * 9.5
    const paintWatchBufferRing = (ratio) => {
      try {
        const clamped = Math.max(0, Math.min(1, Number(ratio) || 0));
        window.__rxBufferProgress = clamped;
        const bufBtn = document.querySelector('.tb-slot[data-tb-id="reanimex-buffer"] button');
        if (!bufBtn) return;
        const ringSvg = bufBtn.querySelector('.rx-buf-ring-svg');
        const ringFg = bufBtn.querySelector('.rx-buf-ring-fg');
        const active = Boolean(window.__rxBufferFullActive && window.__rxBufferFullEpKey === getWatchEpisodeKey());
        if (!active) {
          bufBtn.classList.remove('text-primary');
          if (ringSvg) ringSvg.style.opacity = '0';
          if (ringFg) ringFg.style.strokeDashoffset = String(RX_BUF_RING_CIRC);
          return;
        }
        if (clamped >= 0.995) {
          window.__rxBufferFullActive = false;
          window.__rxBufferProgress = 1;
          bufBtn.classList.remove('text-primary');
          if (ringSvg) ringSvg.style.opacity = '0';
          if (ringFg) ringFg.style.strokeDashoffset = String(RX_BUF_RING_CIRC);
          showWatchToast('Video fully buffered', true);
          return;
        }
        bufBtn.classList.add('text-primary');
        if (ringSvg) ringSvg.style.opacity = '1';
        if (ringFg) ringFg.style.strokeDashoffset = String(RX_BUF_RING_CIRC * (1 - clamped));
      } catch (_) {}
    };
    window.__rxPaintWatchBufferRing = paintWatchBufferRing;

    window.__reanimexCacheProgress = (ratio) => {
      try {
        const safeRatio = Math.max(0, Math.min(1, Number(ratio) || 0));
        paintWatchBufferRing(safeRatio);
        document.querySelectorAll('iframe').forEach((f) => {
          try { f.contentWindow.postMessage({ type: 'REANIMEX_CACHE_PROGRESS', ratio: safeRatio }, '*'); } catch (_) {}
        });
      } catch (_) {}
    };

    // Collapsible "WATCH MORE SEASONS OF THIS ANIME" section on /watch/... pages (collapsed by default)
    const SEASONS_COLLAPSED_KEY = 'reanimex_seasons_collapsed_v1';
    const ensureCollapsibleSeasons = () => {
      try {
        if (!location.pathname.toLowerCase().includes('/watch/')) return;
        if (document.querySelector('[data-rx-seasons-bound="1"]')) return;
        const candidates = document.querySelectorAll('h2, h3, h4, span, p');
        for (const el of candidates) {
          if (el.children.length > 2) continue;
          const txt = (el.textContent || '').trim().toUpperCase();
          if (txt !== 'WATCH MORE SEASONS OF THIS ANIME') continue;
          const headerRow = el.parentElement;
          if (headerRow) headerRow.setAttribute('data-rx-seasons-bound', '1');
          if (!headerRow || headerRow.dataset.reanimexSeasonsBound === '1') return;
          const section = headerRow.parentElement;
          if (!section) return;
          // Find the sibling grid container directly below the header row
          let grid = headerRow.nextElementSibling;
          while (grid && grid.tagName === 'STYLE') grid = grid.nextElementSibling;
          if (!grid) return;

          headerRow.dataset.reanimexSeasonsBound = '1';
          headerRow.style.cursor = 'pointer';
          headerRow.style.userSelect = 'none';

          const chev = document.createElement('span');
          chev.className = 'reanimex-seasons-chev';
          chev.style.cssText = 'display:inline-flex;align-items:center;margin-left:6px;color:#a3e635;transition:transform 150ms ease;';
          chev.innerHTML = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="6 9 12 15 18 9"/></svg>';
          headerRow.appendChild(chev);

          const applyState = (collapsed) => {
            grid.style.display = collapsed ? 'none' : '';
            chev.style.transform = collapsed ? 'rotate(-90deg)' : 'rotate(0deg)';
          };

          const saved = localStorage.getItem(SEASONS_COLLAPSED_KEY);
          let isCollapsed = saved === null ? true : saved === '1';
          applyState(isCollapsed);

          headerRow.addEventListener('click', (ev) => {
            ev.preventDefault();
            ev.stopPropagation();
            isCollapsed = !isCollapsed;
            try { localStorage.setItem(SEASONS_COLLAPSED_KEY, isCollapsed ? '1' : '0'); } catch (_) {}
            applyState(isCollapsed);
          });
          return;
        }
      } catch (_) {}
    };

    const ensureWatchActionButtons = () => {
      if (watchMutating) return;
      const epKey = getWatchEpisodeKey();
      if (!epKey) return;
      if (epKey !== lastEpKey) {
        lastEpKey = epKey;
        cachedPinEp = '';
        if (!sendOriginScopedBridge('setActiveEpisodeKey', { episodeKey: epKey })) { try { window.ReAnimeXNative?.setActiveEpisodeKey?.(epKey); } catch (_) {} }
      }

      const tbGroup = document.querySelector('.tb-group');
      if (!tbGroup) return;

      watchMutating = true;
      try {
        const hidden = getHiddenWatchBtns();
        const nativeX = tbGroup.querySelector('.tb-slot:not([data-tb-id^="reanimex-"]) .tb-x');
        const isEditMode = Boolean(nativeX);
        const scopeCls = extractSvelteScopeClass(tbGroup);
        const scopeSuffix = scopeCls ? ' ' + scopeCls : '';
        const xCls = nativeX ? nativeX.className : ('tb-x' + scopeSuffix);
        const xSvg = '<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" class="lucide-icon lucide lucide-x size-2.5"><path d="M18 6 6 18"></path><path d="m6 6 12 12"></path></svg>';

        const anchorSlot =
          tbGroup.querySelector('.tb-slot[data-tb-id="w2g"]') ||
          tbGroup.querySelector('.tb-slot[data-tb-id="autoplay"]') ||
          tbGroup.querySelector('.tb-slot:not([data-tb-id="count"]):not([data-tb-id^="reanimex-"])');

        const ensureSlot = (tbId, ariaLabel, labelText, svgHtml, onClick, isActiveFn) => {
          let slot = tbGroup.querySelector(`.tb-slot[data-tb-id="${tbId}"]`);
          if (hidden.has(tbId)) {
            if (slot) slot.remove();
            return;
          }
          if (!slot) {
            slot = document.createElement('div');
            slot.className = 'tb-slot relative flex' + scopeSuffix;
            slot.setAttribute('data-tb-id', tbId);
            const jig = document.createElement('div');
            jig.className = 'tb-jig' + scopeSuffix;
            const grp = document.createElement('div');
            grp.className = 'group relative' + scopeSuffix;
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.setAttribute('aria-label', ariaLabel);
            btn.className = 'tb-btn bg-card-background hover:bg-card-background/80 flex items-center justify-center gap-1 rounded-md px-2 py-1 transition-colors sm:px-2.5 xl:px-2.5 2xl:@[1040px]:px-3' + scopeSuffix;
            btn.innerHTML = svgHtml.replace('width="18" height="18"', 'class="h-3.5 w-3.5 sm:size-4' + scopeSuffix + '"') +
              `<span class="tb-label hidden text-[11px] leading-none font-semibold tracking-tight uppercase @[920px]:inline 2xl:@[1040px]:text-[0.75rem]${scopeSuffix}">${labelText}</span>`;
            btn.addEventListener('click', (ev) => {
              ev.preventDefault();
              ev.stopPropagation();
              onClick(btn);
            });
            grp.appendChild(btn);
            jig.appendChild(grp);
            slot.appendChild(jig);
            btn.setAttribute('data-rx-btn-sig', ariaLabel + '|' + labelText + '|' + (svgHtml ? svgHtml.length : 0));
            if (anchorSlot && anchorSlot.parentElement === tbGroup) tbGroup.insertBefore(slot, anchorSlot);
            else tbGroup.appendChild(slot);
          } else {
            if (scopeCls) {
              if (!slot.classList.contains(scopeCls)) slot.classList.add(scopeCls);
              const jigEl = slot.querySelector('.tb-jig');
              if (jigEl && !jigEl.classList.contains(scopeCls)) jigEl.classList.add(scopeCls);
            }
            const existingBtn = slot.querySelector('button.tb-btn');
            if (existingBtn) {
              const nextSig = ariaLabel + '|' + labelText + '|' + (svgHtml ? svgHtml.length : 0);
              if (existingBtn.getAttribute('data-rx-btn-sig') !== nextSig) {
                existingBtn.setAttribute('data-rx-btn-sig', nextSig);
                existingBtn.setAttribute('aria-label', ariaLabel);
                existingBtn.innerHTML = svgHtml.replace('width="18" height="18"', 'class="h-3.5 w-3.5 sm:size-4' + scopeSuffix + '"') +
                  `<span class="tb-label hidden text-[11px] leading-none font-semibold tracking-tight uppercase @[920px]:inline 2xl:@[1040px]:text-[0.75rem]${scopeSuffix}">${labelText}</span>`;
              }
            }
          }

          const btn = slot.querySelector('.tb-btn');
          if (btn && isActiveFn) {
            const shouldBeActive = Boolean(isActiveFn());
            if (btn.classList.contains('text-primary') !== shouldBeActive) {
              btn.classList.toggle('text-primary', shouldBeActive);
            }
          }

          // Sync native .tb-x remove badge during Re:ANIME's jiggle edit mode!
          const jig = slot.querySelector('.tb-jig');
          if (jig) {
            let xBtn = jig.querySelector('.tb-x');
            if (isEditMode && !xBtn) {
              xBtn = document.createElement('button');
              xBtn.type = 'button';
              xBtn.className = xCls;
              xBtn.setAttribute('aria-label', 'Remove ' + labelText);
              xBtn.innerHTML = xSvg;
              xBtn.addEventListener('click', (ev) => {
                ev.preventDefault();
                ev.stopPropagation();
                const h = getHiddenWatchBtns();
                h.add(tbId);
                saveHiddenWatchBtns(h);
                slot.remove();
                scheduleWatchSync();
              });
              jig.appendChild(xBtn);
            } else if (!isEditMode && xBtn) {
              xBtn.remove();
            }
          }
        };

        // Option A: True Embedded Online <-> Offline (0 Data) Slot
        // Completely removes flixcloud.cc <iframe> from DOM & locks native player to WebView.onScrollChange
        if (!window.__reanimexRestoreOnlinePlayer) {
          window.__reanimexInlineActive = false;
          window.__reanimexRemovedIframeInfo = null;
          let inlineResizeTimer = null;
          const findPlayerIframe = () =>
            document.querySelector('iframe[src*="flixcloud"]') ||
            document.querySelector('iframe[src*="/e/"]') ||
            document.querySelector('.aspect-video iframe') ||
            document.querySelector('iframe');
          const findPlayerSlotBox = () => {
            const ph = document.getElementById('reanimex-native-player-slot');
            if (ph) return ph;
            const ifr = findPlayerIframe();
            return (ifr && (ifr.closest('.aspect-video') || ifr.parentElement)) || ifr;
          };
          const measureNavBarCssPx = () => {
            try {
              const hdr = document.querySelector('header') || document.querySelector('nav');
              if (hdr) {
                const hr = hdr.getBoundingClientRect();
                if (hr.height > 20 && hr.height < 120 && hr.top <= 4) return Math.round(hr.bottom);
              }
            } catch (_) {}
            return 56;
          };
          const measurePlayerSlot = () => {
            const box = findPlayerSlotBox();
            const sy = window.scrollY || document.documentElement.scrollTop || 0;
            const navH = measureNavBarCssPx();
            if (!box) {
              const w = Math.max(160, window.innerWidth - 24);
              return { leftCssPx: 12, docTopCssPx: 56 + sy, widthCssPx: w, heightCssPx: Math.round(w * 9 / 16), navBarCssPx: navH };
            }
            const r = box.getBoundingClientRect();
            return {
              leftCssPx: Math.round(r.left),
              docTopCssPx: Math.round(r.top + sy),
              widthCssPx: Math.max(160, Math.round(r.width)),
              heightCssPx: Math.max(90, Math.round(r.height || (r.width * 9 / 16))),
              navBarCssPx: navH
            };
          };
          const onInlineResize = () => {
            if (!window.__reanimexInlineActive) return;
            if (inlineResizeTimer) return;
            inlineResizeTimer = requestAnimationFrame(() => {
              inlineResizeTimer = null;
              if (!window.__reanimexInlineActive) return;
              sendOriginScopedBridge('updateInlinePlayerRect', measurePlayerSlot());
            });
          };
          window.__reanimexStartInlineOffline = (dlEntry, meta) => {
            const ifr = findPlayerIframe();
            if (ifr && ifr.parentNode) {
              const parent = ifr.parentNode;
              const nextSib = ifr.nextSibling;
              const savedAttrs = {};
              for (const attr of Array.from(ifr.attributes)) {
                savedAttrs[attr.name] = attr.value;
              }
              const ifrRect = ifr.getBoundingClientRect();
              const ph = document.createElement('div');
              ph.id = 'reanimex-native-player-slot';
              ph.className = ifr.className || 'w-full h-full';
              ph.style.cssText = 'width:100%;height:100%;min-height:' + Math.max(160, Math.round(ifrRect.height)) + 'px;background:#000;border-radius:12px;';
              window.__reanimexRemovedIframeInfo = { parent, nextSib, savedAttrs, placeholder: ph };
              parent.insertBefore(ph, ifr);
              ifr.remove(); // Completely remove native iframe from DOM (0 CPU/RAM/network)
            }
            window.__reanimexInlineActive = true;
            window.addEventListener('resize', onInlineResize, { passive: true });
            try {
              if (window.__reanimexSlotRO) window.__reanimexSlotRO.disconnect();
              const slotEl = findPlayerSlotBox();
              if (slotEl && typeof ResizeObserver !== 'undefined') {
                window.__reanimexSlotRO = new ResizeObserver(() => onInlineResize());
                window.__reanimexSlotRO.observe(slotEl);
                if (document.body) window.__reanimexSlotRO.observe(document.body);
              }
            } catch (_) {}
            const rect = measurePlayerSlot();
            const liveVid = document.querySelector('video');
            const liveOnlinePos = (liveVid && Number.isFinite(liveVid.currentTime) && liveVid.currentTime > 1)
              ? liveVid.currentTime
              : ((window.__reanimexIframeRpcState && Number.isFinite(window.__reanimexIframeRpcState.positionSec))
                  ? window.__reanimexIframeRpcState.positionSec : 0);
            sendOriginScopedBridge('openInlineOfflinePlayer', {
              episodeKey: (dlEntry && dlEntry.episodeKey) || (meta && meta.episodeKey) || '',
              slug: (meta && meta.slug) || (dlEntry && dlEntry.slug) || '',
              ep: String((meta && meta.ep) || (dlEntry && dlEntry.ep) || '1'),
              lang: (meta && meta.lang) || (dlEntry && dlEntry.lang) || 'sub',
              server: (meta && meta.server) || (dlEntry && dlEntry.server) || 'HD-1',
              leftCssPx: rect.leftCssPx,
              docTopCssPx: rect.docTopCssPx,
              widthCssPx: rect.widthCssPx,
              heightCssPx: rect.heightCssPx,
              navBarCssPx: rect.navBarCssPx,
              startPosSec: Number(liveOnlinePos) || 0
            });
          };
          window.__reanimexRestoreOnlinePlayer = () => {
            window.__reanimexInlineActive = false;
            window.removeEventListener('resize', onInlineResize);
            try { if (window.__reanimexSlotRO) { window.__reanimexSlotRO.disconnect(); window.__reanimexSlotRO = null; } } catch (_) {}
            const info = window.__reanimexRemovedIframeInfo;
            window.__reanimexRemovedIframeInfo = null;
            if (info && info.parent) {
              try {
                const newIfr = document.createElement('iframe');
                Object.entries(info.savedAttrs || {}).forEach(([k, v]) => newIfr.setAttribute(k, v));
                if (info.placeholder && info.placeholder.parentNode === info.parent) {
                  info.parent.replaceChild(newIfr, info.placeholder);
                } else {
                  info.parent.insertBefore(newIfr, info.nextSib || null);
                }
              } catch (_) {}
            } else {
              const ph = document.getElementById('reanimex-native-player-slot');
              if (ph) ph.remove();
            }
          };
          window.__reanimexSyncWatchProgress = async (slug, ep, currentTime, duration, server, lang) => {
            try {
              if (!slug || !ep || !Number.isFinite(duration) || duration <= 5) return;
              const safeTime = Math.min(Math.max(0, Number(currentTime) || 0), Math.max(0, Number(duration) - 1));
              await fetch('/api/v1/watch/progress', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                credentials: 'include',
                body: JSON.stringify({
                  animeId: String(slug),
                  episodeId: String(ep),
                  currentTime: Number(safeTime.toFixed(3)),
                  duration: Number(Number(duration).toFixed(3)),
                  server: String(server || 'HD-1'),
                  language: String(lang || 'sub')
                })
              });
            } catch (_) {}
          };
        }

        // Clean up legacy redundant buttons so .tb-group stays on 1 clean row
        const oldPinSlot = tbGroup.querySelector('.tb-slot[data-tb-id="reanimex-pin"]');
        if (oldPinSlot) oldPinSlot.remove();
        const oldPlayOffSlot = tbGroup.querySelector('.tb-slot[data-tb-id="reanimex-play-offline"]');
        if (oldPlayOffSlot) oldPlayOffSlot.remove();

        const curWatchMeta = getWatchEpisodeMeta();
        const curDlMatch = curWatchMeta ? findDownloadForEp(curWatchMeta.slug, curWatchMeta.ep) : null;
        const isDownloaded = Boolean(curDlMatch && (curDlMatch.downloadedSegments > 0 || curDlMatch.totalBytes > 65536));
        // Clean Lucide-style MonitorPlay icon matching watch-bar neighbor proportions (17px, 1.75 stroke)
        const offlineReadySvg = '<svg xmlns="http://www.w3.org/2000/svg" width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="3" width="20" height="14" rx="2"></rect><polygon points="10 7.5 15 10 10 12.5 10 7.5"></polygon><path d="M8 21h8"></path><path d="M12 17v4"></path></svg>';

        const stopWatchBuffer = (silent) => {
          window.__rxBufferFullActive = false;
          window.__rxBufferFullEpKey = '';
          window.__rxBufferProgress = 0;
          sendOriginScopedBridge('cancelBuffer', { episodeKey: getWatchEpisodeKey() });
          try {
            Array.from(document.querySelectorAll('iframe')).forEach((f) => {
              try { f.contentWindow.postMessage({ type: 'REANIMEX_CANCEL_BUFFER' }, '*'); } catch (_) {}
            });
          } catch (_) {}
          if (typeof window.__rxPaintWatchBufferRing === 'function') {
            window.__rxPaintWatchBufferRing(0);
          }
          if (!silent) showWatchToast('Stopped video buffering', false);
        };

        ensureSlot(
          'reanimex-loadfull',
          isDownloaded ? 'Toggle Offline (0 Data + XP) / Online' : 'Download Episode for Offline',
          isDownloaded ? (window.__reanimexInlineActive ? 'Online' : '0 Data') : 'Download',
          isDownloaded ? offlineReadySvg : WATCH_SVGS.loadFull,
          (btn) => {
            const curEp = getWatchEpisodeKey();
            const meta = getWatchEpisodeMeta();
            const dl = meta ? findDownloadForEp(meta.slug, meta.ep) : null;
            const ready = Boolean(dl && (dl.downloadedSegments > 0 || dl.totalBytes > 65536));
            if (ready) {
              if (window.__reanimexInlineActive) {
                sendOriginScopedBridge('closeInlineOfflinePlayer', {});
                window.__reanimexRestoreOnlinePlayer();
                btn.classList.remove('text-primary');
                showWatchToast('Switched to Online Stream', false);
              } else {
                window.__reanimexStartInlineOffline(dl, meta);
                btn.classList.add('text-primary');
                showWatchToast('Playing Downloaded (0 Data · XP sync on)', true);
              }
              return;
            }
            stopWatchBuffer(true);
            showDownloadConfirmModal(meta ? meta.ep : '1', meta ? meta.title : '', (chosenLang, opts) => {
              const curLang = (meta && meta.lang ? meta.lang : 'sub').toLowerCase();
              const langUse = (chosenLang || curLang || 'sub').toLowerCase();
              const ovAll = opts && typeof opts.downloadAllAudio === 'boolean' ? opts.downloadAllAudio : undefined;
              const ovDef = (opts && opts.defaultAudioLang) || langUse;
              fullEpQueuedFor = curEp;
              cachedPinEp = curEp;
              cachedPinState = true;
              btn.classList.add('text-primary');
              if (langUse === curLang) {
                if (meta) sendOriginScopedBridge('registerEpisodeDownload', Object.assign({}, meta, ovAll !== undefined ? { downloadAllAudio: ovAll, defaultAudioLang: ovDef } : {}));
                captureOfflineMetadata(meta ? meta.slug : '', meta ? meta.ep : '1', curEp);
                triggerCurrentEpisodeFullDownload(curEp, meta ? `Downloading Ep ${meta.ep} (${langUse.toUpperCase()})` : 'Downloading episode');
              } else {
                const u = new URL(location.href);
                u.searchParams.set('lang', langUse);
                const srv = (meta && meta.server) || 'HD-1';
                const bgMeta = {
                  episodeKey: `${meta ? meta.slug : ''}:${meta ? meta.ep : '1'}:${langUse}:${srv}`,
                  slug: meta ? meta.slug : '',
                  title: meta ? meta.title : cleanAnimeTitle(document.title, ''),
                  ep: String(meta ? meta.ep : '1'),
                  lang: langUse,
                  server: srv,
                  watchUrl: u.href,
                  posterUrl: extractPosterUrl(),
                  ...(ovAll !== undefined ? { downloadAllAudio: ovAll, defaultAudioLang: ovDef } : {}),
                  ...(opts && opts.quality ? { quality: opts.quality } : {})
                };
                captureOfflineMetadata(bgMeta.slug, bgMeta.ep, bgMeta.episodeKey);
                sendOriginScopedBridge('queueBackgroundEpisodeDownload', bgMeta);
                showWatchToast(`Downloading Ep ${bgMeta.ep} (${langUse.toUpperCase()}) in background`, true);
              }
            }, meta ? meta.lang : 'sub');
          },
          () => isDownloaded ? Boolean(window.__reanimexInlineActive) : (fullEpQueuedFor === getWatchEpisodeKey())
        );

        const bufferRingSvg =
          '<span class="rx-buf-icon-wrap" style="position:relative;display:inline-flex;align-items:center;justify-content:center;width:20px;height:20px;flex-shrink:0;">' +
          '<svg class="rx-buf-ring-svg" width="20" height="20" viewBox="0 0 24 24" style="position:absolute;inset:0;transform:rotate(-90deg);opacity:0;transition:opacity 140ms ease;pointer-events:none;">' +
          '<circle cx="12" cy="12" r="9.5" fill="none" stroke="rgba(255,255,255,0.18)" stroke-width="2"></circle>' +
          '<circle class="rx-buf-ring-fg" cx="12" cy="12" r="9.5" fill="none" stroke="currentColor" stroke-width="2" stroke-dasharray="59.6903" stroke-dashoffset="59.6903" stroke-linecap="round" style="transition:stroke-dashoffset 140ms linear;"></circle>' +
          '</svg>' +
          '<svg xmlns="http://www.w3.org/2000/svg" width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"></polygon></svg>' +
          '</span>';
        const isBufferActiveForCur = () => Boolean(window.__rxBufferFullEpKey === getWatchEpisodeKey() && window.__rxBufferFullActive);
        if (window.__rxBufferFullActive && window.__rxBufferFullEpKey && window.__rxBufferFullEpKey !== getWatchEpisodeKey()) {
          window.__rxBufferFullActive = false;
          window.__rxBufferFullEpKey = '';
          window.__rxBufferProgress = 0;
        }
        ensureSlot(
          'reanimex-buffer',
          'Buffer Full Video Ahead for Smooth Playback',
          'Buffer',
          bufferRingSvg,
          (btn) => {
            const curEp = getWatchEpisodeKey();
            if (window.__reanimexInlineActive) {
              showWatchToast('Already playing offline (0 data)', false);
              return;
            }
            if (isBufferActiveForCur()) {
              stopWatchBuffer(false);
              return;
            }
            window.__rxBufferFullActive = true;
            window.__rxBufferFullEpKey = curEp;
            window.__rxBufferProgress = 0;
            if (typeof window.__rxPaintWatchBufferRing === 'function') {
              window.__rxPaintWatchBufferRing(0.02);
            }
            const iframes = Array.from(document.querySelectorAll('iframe'));
            const activePlayer = iframes.find((f) => {
              try { const r = f.getBoundingClientRect(); return r.width >= 200 && r.height >= 120; } catch (_) { return false; }
            });
            const targets = activePlayer ? [activePlayer] : iframes;
            if (targets.length) {
              const reqId = 'buf_' + Date.now();
              targets.forEach((f) => {
                try {
                  f.contentWindow.postMessage({ type: 'REANIMEX_BUFFER_CURRENT_EP', requestId: reqId, episodeKey: curEp }, '*');
                } catch (_) {}
              });
              showWatchToast('Buffering full video ahead…', true);
            } else {
              stopWatchBuffer(true);
              showWatchToast('Player not ready yet — wait a moment', false);
            }
          },
          isBufferActiveForCur
        );
        if (typeof window.__rxPaintWatchBufferRing === 'function') {
          window.__rxPaintWatchBufferRing(isBufferActiveForCur() ? (window.__rxBufferProgress || 0.02) : 0);
        }

        // Show clean restore pills in edit mode whenever either custom button is hidden
        // Only rebuild restoreWrap when hidden-state signature actually changes (prevents infinite MutationObserver loop!)
        let restoreWrap = tbGroup.querySelector('#reanimex-tb-restore');
        const hiddenLoad = hidden.has('reanimex-loadfull');
        const hiddenPin = hidden.has('reanimex-pin');
        if (isEditMode && (hiddenLoad || hiddenPin)) {
          const sig = (hiddenLoad ? '1' : '0') + (hiddenPin ? '1' : '0');
          if (!restoreWrap) {
            restoreWrap = document.createElement('div');
            restoreWrap.id = 'reanimex-tb-restore';
            restoreWrap.style.cssText = 'display:inline-flex;align-items:center;gap:6px;';
            tbGroup.appendChild(restoreWrap);
          }
          if (restoreWrap.getAttribute('data-reanimex-sig') !== sig) {
            restoreWrap.setAttribute('data-reanimex-sig', sig);
            restoreWrap.innerHTML = '';
            [['reanimex-loadfull', '+ Load All'], ['reanimex-pin', '+ Pin Cache']].forEach(([id, lbl]) => {
              if (!hidden.has(id)) return;
              const rb = document.createElement('button');
              rb.type = 'button';
              rb.textContent = lbl;
              rb.style.cssText = 'font-size:10.5px;font-weight:700;padding:4px 8px;border-radius:6px;border:1px dashed rgba(132,204,22,0.55);background:rgba(132,204,22,0.1);color:#a3e635;cursor:pointer;';
              rb.addEventListener('click', (ev) => {
                ev.preventDefault();
                ev.stopPropagation();
                const h = getHiddenWatchBtns();
                h.delete(id);
                saveHiddenWatchBtns(h);
                scheduleWatchSync();
              });
              restoreWrap.appendChild(rb);
            });
          }
        } else if (restoreWrap) {
          restoreWrap.remove();
        }
        ensureCollapsibleSeasons();
      } finally {
        watchMutating = false;
      }
    };

    const scheduleWatchSync = () => {
      if (watchMutating || !location.pathname.toLowerCase().includes('/watch/')) return;
      if (watchDebounceTimer) clearTimeout(watchDebounceTimer);
      watchDebounceTimer = setTimeout(() => {
        watchDebounceTimer = null;
        ensureWatchActionButtons();
      }, 120);
    };

    const watchObs = new MutationObserver((mutations) => {
      if (watchMutating || !/\/watch\//i.test(location.pathname)) return;
      if (Array.isArray(mutations) && mutations.length > 0 && mutations.every((m) => {
        const el = m.target && m.target.nodeType === 1 ? m.target : m.target?.parentElement;
        return el && el.closest && el.closest('.art-video-player, .libassjs-canvas, [data-rx-watch-actions], [data-rx-toast]');
      })) return;
      scheduleWatchSync();
    });
    const startWatchObserver = () => {
      ensureWatchActionButtons();
      if (document.body) watchObs.observe(document.body, { childList: true, subtree: true });
    };
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', startWatchObserver, { once: true });
    } else {
      startWatchObserver();
    }
  }

  // =========================================================================
  // 2. FASTSTREAM-STYLE window.Hls HOOK + EXACT LEVEL_LOADED PREFETCH BRIDGE
  //    (Runs at document-start BEFORE hls.js?v=105 initializes inside flixcloud.cc)
  // =========================================================================
  let lastVideoTrack = null;
  let lastAudioTrack = null;
  let activeHlsGen = 0;
  let activeHlsInst = null;

  const getCurrentSegIndex = (durations) => {
    const vid = document.querySelector('video');
    let cur = vid && Number.isFinite(vid.currentTime) ? vid.currentTime : 0;
    if (cur < 1) {
      try {
        const sa = Number(new URLSearchParams(location.search).get('start_at') || 0);
        if (Number.isFinite(sa) && sa > 0) cur = sa;
      } catch (_) {}
    }
    if (!cur || !durations.length) return 0;
    let acc = 0;
    for (let i = 0; i < durations.length; i++) {
      acc += durations[i] || 5;
      if (acc >= cur) return i;
    }
    return 0;
  };

  if (baseCfg.bufferBoost !== false) {
    const HLS_BOOST = {
      maxBufferLength: 30,
      maxMaxBufferLength: 60,
      maxBufferSize: 60 * 1000 * 1000,
      backBufferLength: 30,
      startFragPrefetch: false,
      enableWorker: true
    };

    const sendFragmentsToKotlin = (details, forceFull = false, episodeKeyOverride = '', storeOnly = false) => {
      if (!details || !Array.isArray(details.fragments) || !details.fragments.length) return;
      const urls = [];
      const durs = [];
      for (const f of details.fragments) {
        if (f && typeof f.url === 'string' && f.url.startsWith('http')) {
          urls.push(f.url);
          durs.push(Number.isFinite(f.duration) ? f.duration : 5.0);
        }
      }
      if (!urls.length) return;
      const firstFrag = details.fragments[0] || {};
      const isAudioTrack = String(firstFrag.type || '').toLowerCase() === 'audio';
      let kd = firstFrag.decryptdata || firstFrag.levelkey || details.levelkey || null;
      if ((!kd || !kd.uri) && firstFrag.levelkeys && typeof firstFrag.levelkeys === 'object') {
        const vals = Object.values(firstFrag.levelkeys);
        kd = vals.find((k) => k && k.uri) || kd;
      }
      let keyUrl = '';
      let keyIvHex = '';
      try {
        if (kd && typeof kd.uri === 'string' && kd.uri.trim()) {
          keyUrl = new URL(kd.uri.trim(), details.url || window.location.href).href;
          if (kd.iv && kd.iv.length) {
            keyIvHex = '0x' + Array.from(kd.iv).map((b) => Number(b).toString(16).padStart(2, '0')).join('');
          }
        }
      } catch (_) {}
      const startIdx = forceFull ? 0 : getCurrentSegIndex(durs);
      const mediaSequence = Number.isFinite(Number(details.startSN)) && Number.isSafeInteger(Number(details.startSN))
        ? Number(details.startSN) : 0;
      const baseCC = firstFrag && typeof firstFrag.cc === 'number' ? firstFrag.cc : 0;
      const hasDiscontinuity = details.fragments.some((f) => f && typeof f.cc === 'number' && f.cc !== baseCC);
      const baseDetailsUrl = details.url || window.location.href;

      // Feature-detected per-fragment metadata extraction (zero unverified HLS.js version assumptions)
      let hasPerFragKeys = false;
      let hasInitSegments = false;
      let hasByteRanges = false;
      const segmentsMeta = [];
      for (let fi = 0; fi < details.fragments.length; fi++) {
        const f = details.fragments[fi];
        if (!f || typeof f.url !== 'string' || !f.url.startsWith('http')) continue;
        const fSn = (typeof f.sn === 'number' && Number.isSafeInteger(f.sn)) ? f.sn : (mediaSequence + fi);
        const fCc = typeof f.cc === 'number' ? f.cc : baseCC;
        let brStart = null, brLen = null;
        if (Array.isArray(f.byteRange) && f.byteRange.length >= 2 && Number.isFinite(f.byteRange[0]) && Number.isFinite(f.byteRange[1]) && f.byteRange[1] > f.byteRange[0]) {
          brStart = f.byteRange[0];
          brLen = f.byteRange[1] - f.byteRange[0];
          hasByteRanges = true;
        }
        const fKd = f.decryptdata || f.levelkey || null;
        let fMethod = '';
        let fKeyUri = '';
        let fIvHex = '';
        let fKeyFormat = 'identity';
        if (fKd && typeof fKd === 'object') {
          fMethod = String(fKd.method || '').toUpperCase();
          if (fKd.keyFormat) fKeyFormat = String(fKd.keyFormat);
          if (typeof fKd.uri === 'string' && fKd.uri.trim()) {
            try { fKeyUri = new URL(fKd.uri.trim(), baseDetailsUrl).href; } catch (_) {}
            hasPerFragKeys = true;
          }
          if (fKd.iv && fKd.iv.length) {
            fIvHex = '0x' + Array.from(fKd.iv).map((b) => Number(b).toString(16).padStart(2, '0')).join('');
          }
        }
        let initUri = '';
        let initBrStart = null, initBrLen = null;
        if (f.initSegment && typeof f.initSegment.url === 'string' && f.initSegment.url.startsWith('http')) {
          initUri = f.initSegment.url;
          hasInitSegments = true;
          if (Array.isArray(f.initSegment.byteRange) && f.initSegment.byteRange.length >= 2 && f.initSegment.byteRange[1] > f.initSegment.byteRange[0]) {
            initBrStart = f.initSegment.byteRange[0];
            initBrLen = f.initSegment.byteRange[1] - f.initSegment.byteRange[0];
          }
        }
        segmentsMeta.push({
          url: f.url,
          dur: Number.isFinite(f.duration) ? f.duration : 5.0,
          sn: fSn,
          cc: fCc,
          gap: Boolean(f.gap),
          brStart, brLen,
          method: fMethod,
          keyUri: fKeyUri,
          ivHex: fIvHex,
          keyFormat: fKeyFormat,
          initUri, initBrStart, initBrLen
        });
      }

      // Check whether the active HLS rendition genuinely uses a separate audio playlist
      let expectsSeparateAudio = false;
      try {
        const inst = activeHlsInst;
        if (inst && Array.isArray(inst.audioTracks) && inst.audioTracks.length > 0) {
          const selIdx = typeof inst.audioTrack === 'number' && inst.audioTrack >= 0 ? inst.audioTrack : 0;
          const sel = inst.audioTracks[selIdx];
          if (sel && typeof sel.url === 'string' && sel.url.trim().length > 0) {
            expectsSeparateAudio = true;
          }
        }
      } catch (_) {}

      const trackSnap = {
        hlsGen: activeHlsGen,
        frameUrl: window.location.href,
        urls, durations: durs, keyUrl, keyIvHex, mediaSequence, hasDiscontinuity, isAudioTrack,
        segmentsMeta,
        expectsSeparateAudio,
        capabilities: { hasPerFragKeys, hasInitSegments, hasByteRanges }
      };
      if (isAudioTrack) {
        lastAudioTrack = trackSnap;
      } else {
        lastVideoTrack = trackSnap;
      }
      if (storeOnly && !forceFull) return;
      try {
        if (window.top && window.top !== window.self) {
          window.top.postMessage({
            type: 'REANIMEX_HLS_PREFETCH',
            urls,
            durations: durs,
            referer: window.location.href,
            episodeKey: episodeKeyOverride || '',
            startIndex: startIdx,
            forceFull: Boolean(forceFull),
            isAudioTrack,
            keyUrl,
            keyIvHex,
            mediaSequence,
            hasDiscontinuity,
            segmentsMeta,
            expectsSeparateAudio
          }, '*');
        } else if (!sendOriginScopedBridge('prefetchHls', {
          urls, durations: durs, referer: window.location.href,
          episodeKey: episodeKeyOverride || '', startIndex: startIdx, forceFull: Boolean(forceFull),
          isAudioTrack, keyUrl, keyIvHex, mediaSequence, hasDiscontinuity,
          segmentsMeta, expectsSeparateAudio
        })) {
          window.ReAnimeXNative?.prefetchHlsUrlsEx?.(
            JSON.stringify(urls), JSON.stringify(durs), window.location.href,
            episodeKeyOverride || '', startIdx, Boolean(forceFull)
          );
        }
      } catch (_) {}
    };

    const wrapHls = (OrigHls) => {
      if (!OrigHls || OrigHls.__reanimexWrapped) return OrigHls;
      const Wrapped = function (userConfig) {
        const merged = Object.assign({}, userConfig || {}, HLS_BOOST);
        const inst = new OrigHls(merged);
        activeHlsGen += 1;
        activeHlsInst = inst;
        lastVideoTrack = null;
        lastAudioTrack = null;
        try {
          const ev = OrigHls.Events || {};
          const errDetails = OrigHls.ErrorDetails || {};
          const hlsInstanceId = 'hls_' + (++window.__reanimexHlsSeq || (window.__reanimexHlsSeq = 1)) + '_' + Date.now();
          let destroyed = false;
          let manifestLoadedSeen = false;
          let manifestParsedSeen = false;
          let explicitAudioTracksArraySeen = false;
          let inventoryFinalized = false;
          let videoLevelSent = false;
          let fallbackVideoDetails = null;
          let targetLevelFallbackTimer = null;
          let inventorySnapshot = [];
          const capturedAudioByRenditionId = new Map();
          const capturedKeysByUri = new Map();
          const failedReasonsByRenditionId = {};
          const retryCountByRenditionId = new Map();
          const activeTimers = new Set();
          const pendingAckWaiters = new Map();
          let reqCounter = 0;
          let audioHarvestStarted = false;
          let audioHarvestCompleted = false;
          let isHarvestingExtraAudio = false;
          let pendingHarvestTarget = null; // { id, renditionId, url }
          let pendingHarvestAdvanceTimer = null;
          let advanceHarvestFn = null;
          let targetLevelIdx = -1;
          let waitingQualityPicker = false;
          let qualityUnavailableNotified = false;
          const loadedLevelsByIdx = {};
          const onBgQualitySelectMsg = (ev) => {
            try {
              if (destroyed || !baseCfg.isBackgroundDownloadOnly) return;
              const msg = ev && ev.data;
              if (!msg || typeof msg !== 'object' || msg.type !== 'REANIMEX_BG_SELECT_LEVEL') return;
              const pickedIdx = Number(msg.levelIdx);
              if (!Number.isInteger(pickedIdx) || pickedIdx < 0) return;
              waitingQualityPicker = false;
              targetLevelIdx = pickedIdx;
              clearTrackedTimeout(targetLevelFallbackTimer);
              targetLevelFallbackTimer = null;
              inst.startLevel = pickedIdx;
              inst.loadLevel = pickedIdx;
              inst.currentLevel = pickedIdx;
              inst.nextLevel = pickedIdx;
              inst.autoLevelCapping = pickedIdx;
              const cachedDet = loadedLevelsByIdx[pickedIdx];
              if (cachedDet && !videoLevelSent) {
                videoLevelSent = true;
                sendFragmentsToKotlin(cachedDet, false);
              }
            } catch (_) {}
          };
          if (baseCfg.isBackgroundDownloadOnly) {
            try { window.addEventListener('message', onBgQualitySelectMsg); } catch (_) {}
          }

          const setTrackedTimeout = (fn, ms) => {
            const id = setTimeout(() => {
              activeTimers.delete(id);
              if (!destroyed) fn();
            }, ms);
            activeTimers.add(id);
            return id;
          };
          const clearTrackedTimeout = (id) => {
            if (id != null) {
              clearTimeout(id);
              activeTimers.delete(id);
            }
          };
          const clearAllTrackedTimers = () => {
            for (const id of activeTimers) clearTimeout(id);
            activeTimers.clear();
            pendingHarvestAdvanceTimer = null;
          };

          const VOLATILE_QKEYS = new Set([
            'token', 'sig', 'signature', 'exp', 'expires', 't', 'ts', 'project_r_ts',
            'hdnts', 'auth', 'key', 'hash', 'hmac', 'nonce', 'v'
          ]);
          const sha256Hex20 = (str) => {
            const bytes = [];
            for (let i = 0; i < str.length; i++) {
              let c = str.charCodeAt(i);
              if (c < 0x80) bytes.push(c);
              else if (c < 0x800) bytes.push(0xc0 | (c >> 6), 0x80 | (c & 0x3f));
              else bytes.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 0x3f), 0x80 | (c & 0x3f));
            }
            const bitLen = bytes.length * 8;
            bytes.push(0x80);
            while ((bytes.length % 64) !== 56) bytes.push(0);
            for (let i = 7; i >= 0; i--) bytes.push((bitLen / Math.pow(2, i * 8)) & 0xff);
            const K = [
              0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
              0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
              0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
              0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
              0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
              0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
              0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
              0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2
            ];
            let H = [0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19];
            const rotr = (n, x) => (x >>> n) | (x << (32 - n));
            const W = new Array(64);
            for (let off = 0; off < bytes.length; off += 64) {
              for (let i = 0; i < 16; i++) {
                W[i] = ((bytes[off + i * 4] << 24) | (bytes[off + i * 4 + 1] << 16) | (bytes[off + i * 4 + 2] << 8) | bytes[off + i * 4 + 3]) >>> 0;
              }
              for (let i = 16; i < 64; i++) {
                const s0 = (rotr(7, W[i - 15]) ^ rotr(18, W[i - 15]) ^ (W[i - 15] >>> 3)) >>> 0;
                const s1 = (rotr(17, W[i - 2]) ^ rotr(19, W[i - 2]) ^ (W[i - 2] >>> 10)) >>> 0;
                W[i] = (W[i - 16] + s0 + W[i - 7] + s1) >>> 0;
              }
              let [a, b, c, d, e, f, g, h] = H;
              for (let i = 0; i < 64; i++) {
                const S1 = (rotr(6, e) ^ rotr(11, e) ^ rotr(25, e)) >>> 0;
                const ch = ((e & f) ^ ((~e) & g)) >>> 0;
                const t1 = (h + S1 + ch + K[i] + W[i]) >>> 0;
                const S0 = (rotr(2, a) ^ rotr(13, a) ^ rotr(22, a)) >>> 0;
                const maj = ((a & b) ^ (a & c) ^ (b & c)) >>> 0;
                const t2 = (S0 + maj) >>> 0;
                h = g; g = f; f = e; e = (d + t1) >>> 0;
                d = c; c = b; b = a; a = (t1 + t2) >>> 0;
              }
              H = [(H[0] + a) >>> 0, (H[1] + b) >>> 0, (H[2] + c) >>> 0, (H[3] + d) >>> 0,
                   (H[4] + e) >>> 0, (H[5] + f) >>> 0, (H[6] + g) >>> 0, (H[7] + h) >>> 0];
            }
            return H.map((x) => x.toString(16).padStart(8, '0')).join('').slice(0, 20);
          };

          const computeStableRenditionId = (groupId, lang, rawUri) => {
            const normGroup = String(groupId || '').trim().toLowerCase();
            const normLang = String(lang || '').trim().toLowerCase() || 'und';
            let normUriPart = String(rawUri || '').trim().split('?')[0];
            try {
              const u = new URL(String(rawUri || '').trim(), window.location.href);
              const kept = [];
              u.searchParams.forEach((val, key) => {
                if (key && !VOLATILE_QKEYS.has(key.trim().toLowerCase())) kept.push(key + '=' + val);
              });
              kept.sort();
              normUriPart = kept.length ? (u.pathname + '?' + kept.join('&')) : u.pathname;
            } catch (_) {}
            return sha256Hex20(normGroup + '|' + normLang + '|' + normUriPart);
          };

          const getAudioStageTimeoutMs = () => {
            try {
              const c = (inst && inst.config) || {};
              const raw = Number(
                (c.audioTrackLoadPolicy && c.audioTrackLoadPolicy.default && c.audioTrackLoadPolicy.default.maxLoadTimeMs) ||
                c.audioTrackLoadingTimeOut ||
                c.manifestLoadingTimeOut ||
                10000
              );
              return Number.isFinite(raw) ? Math.max(8000, Math.min(30000, Math.round(raw))) : 10000;
            } catch (_) {
              return 10000;
            }
          };

          const handleAckMessage = (ack) => {
            if (!ack || ack.type !== 'REANIMEX_BRIDGE_ACK' || !ack.requestId) return;
            if (ack.hlsInstanceId && String(ack.hlsInstanceId) !== hlsInstanceId) return;
            const waiter = pendingAckWaiters.get(String(ack.requestId));
            if (waiter) {
              pendingAckWaiters.delete(String(ack.requestId));
              clearTrackedTimeout(waiter.timer);
              waiter.resolve(ack);
            }
          };
          const onWindowAck = (ev) => {
            const d = ev && ev.data;
            if (!d || typeof d !== 'object' || d.type !== 'REANIMEX_BRIDGE_ACK') return;
            if (window.top && window.top !== window.self) {
              if (ev.source !== window.top || !isTrustedSiteOrigin(ev.origin)) return;
            }
            handleAckMessage(d);
          };
          window.addEventListener('message', onWindowAck);
          if (window.top === window.self) {
            if (!window.__reanimexTopAckHandlers) {
              window.__reanimexTopAckHandlers = new Set();
              window.__reanimexHandleBridgeAck = (ack) => {
                window.__reanimexTopAckHandlers.forEach((fn) => {
                  try { fn(ack); } catch (_) {}
                });
              };
            }
            window.__reanimexTopAckHandlers.add(handleAckMessage);
          }

          const sendWithAck = (msgType, bridgeAction, payload, timeoutMs) => new Promise((resolve) => {
            if (destroyed) { resolve({ ok: false, error: 'destroyed' }); return; }
            const requestId = hlsInstanceId + '_req_' + (++reqCounter);
            const full = Object.assign({ type: msgType, requestId, hlsInstanceId }, payload);
            const timer = setTrackedTimeout(() => {
              pendingAckWaiters.delete(requestId);
              resolve({ ok: false, error: 'ack_timeout', requestId });
            }, Math.max(4000, Number(timeoutMs || 8000)));
            pendingAckWaiters.set(requestId, { resolve, timer });
            try {
              if (window.top && window.top !== window.self) {
                window.top.postMessage(full, '*');
              } else {
                sendOriginScopedBridge(bridgeAction, full);
              }
            } catch (_) {
              pendingAckWaiters.delete(requestId);
              clearTrackedTimeout(timer);
              resolve({ ok: false, error: 'post_failed', requestId });
            }
          });

          const emitProgressHeartbeat = (detail) => {
            if (destroyed) return;
            const msg = {
              type: 'REANIMEX_CAPTURE_PROGRESS',
              episodeKey: '',
              hlsInstanceId,
              stageTimeoutMs: getAudioStageTimeoutMs(),
              detail: String(detail || '')
            };
            try {
              if (window.top && window.top !== window.self) window.top.postMessage(msg, '*');
              else sendOriginScopedBridge('reportCaptureProgress', msg);
            } catch (_) {}
          };

          const normalizeTrackRecord = (t, idx, selectedId) => {
            const id = (t && typeof t.id === 'number') ? t.id : idx;
            const rawUrl = String((t && t.url) || '').trim();
            let absUrl = rawUrl;
            if (rawUrl && !/^https?:\/\//i.test(rawUrl)) {
              try { absUrl = new URL(rawUrl, window.location.href).href; } catch (_) {}
            }
            const validUri = /^https?:\/\//i.test(absUrl);
            const groupId = String((t && (t.groupId || t.group_id)) || '').trim();
            const lang = String((t && t.lang) || 'und').trim() || 'und';
            const name = String((t && (t.name || t.lang)) || ('Audio ' + (idx + 1))).trim() || ('Audio ' + (idx + 1));
            const audioCodec = String((t && (t.audioCodec || t.codecs)) || '').trim();
            const isDefault = Boolean(t && t.default);
            const isSelected = id === selectedId;
            const renditionId = computeStableRenditionId(groupId, lang, validUri ? absUrl : (name + ':' + id));
            return { id, renditionId, groupId, name, lang, url: absUrl, audioCodec, isDefault, isSelected, validUri };
          };

          const reportAudioInventory = (rawTracks, explicitPresent, finalized) => {
            if (destroyed) return Promise.resolve({ ok: false });
            const selectedId = (typeof inst.audioTrack === 'number' && inst.audioTrack >= 0) ? inst.audioTrack : -1;
            const arr = Array.isArray(rawTracks) ? rawTracks : [];
            inventorySnapshot = arr.map((t, idx) => normalizeTrackRecord(t, idx, selectedId));
            if (finalized) inventoryFinalized = true;
            return sendWithAck('REANIMEX_AUDIO_INVENTORY', 'reportAudioInventory', {
              episodeKey: '',
              inventoryFinalized: Boolean(inventoryFinalized && explicitPresent),
              explicitArrayPresent: Boolean(explicitPresent),
              selectedTrackId: selectedId,
              tracks: inventorySnapshot,
              stageTimeoutMs: getAudioStageTimeoutMs(),
              referer: window.location.href
            }, 8000);
          };

          const extractV2Segments = (details) => {
            const frags = (details && Array.isArray(details.fragments)) ? details.fragments : [];
            const segments = [];
            const urls = [];
            const keysObj = {};
            const baseStartSn = Number.isFinite(Number(details && details.startSN)) ? Number(details.startSN) : 0;
            for (let i = 0; i < frags.length; i++) {
              const f = frags[i];
              if (!f || typeof f.url !== 'string' || !/^https?:\/\//i.test(f.url)) continue;
              urls.push(f.url);
              let kd = f.decryptdata || f.levelkey || (details && details.levelkey) || null;
              if ((!kd || !kd.uri) && f.levelkeys && typeof f.levelkeys === 'object') {
                kd = Object.values(f.levelkeys).find((k) => k && k.uri) || kd;
              }
              const rawMethod = String((kd && kd.method) || 'NONE').toUpperCase();
              const method = rawMethod || 'NONE';
              const keyFormat = String((kd && (kd.keyFormat || kd.keyformat)) || 'identity') || 'identity';
              let keyUri = '';
              let ivHex = '';
              if (kd && typeof kd.uri === 'string' && kd.uri.trim()) {
                try { keyUri = new URL(kd.uri.trim(), (details && details.url) || window.location.href).href; } catch (_) { keyUri = kd.uri.trim(); }
                if (kd.iv && kd.iv.length) {
                  ivHex = '0x' + Array.from(kd.iv).map((b) => Number(b).toString(16).padStart(2, '0')).join('');
                }
                if (capturedKeysByUri.has(keyUri)) keysObj[keyUri] = capturedKeysByUri.get(keyUri);
              }
              const initSeg = f.initSegment || null;
              let initUri = '';
              let initBrStart = null;
              let initBrLen = null;
              if (initSeg && typeof initSeg.url === 'string' && initSeg.url.trim()) {
                try { initUri = new URL(initSeg.url.trim(), (details && details.url) || window.location.href).href; } catch (_) { initUri = initSeg.url.trim(); }
                if (Number.isFinite(Number(initSeg.byteRangeStartOffset)) && Number.isFinite(Number(initSeg.byteRangeEndOffset))) {
                  initBrStart = Number(initSeg.byteRangeStartOffset);
                  initBrLen = Math.max(0, Number(initSeg.byteRangeEndOffset) - initBrStart);
                }
              }
              let brStart = null;
              let brLen = null;
              if (Number.isFinite(Number(f.byteRangeStartOffset)) && Number.isFinite(Number(f.byteRangeEndOffset))) {
                brStart = Number(f.byteRangeStartOffset);
                brLen = Math.max(0, Number(f.byteRangeEndOffset) - brStart);
              }
              const segObj = {
                url: f.url,
                sn: Number.isFinite(Number(f.sn)) ? Number(f.sn) : (baseStartSn + i),
                dur: Number.isFinite(Number(f.duration)) && Number(f.duration) > 0 ? Number(f.duration) : 5.0,
                cc: Number.isFinite(Number(f.cc)) ? Number(f.cc) : 0,
                gap: Boolean(f.gap),
                method,
                keyFormat
              };
              if (brStart !== null && brLen !== null) { segObj.brStart = brStart; segObj.brLen = brLen; }
              if (keyUri) segObj.keyUri = keyUri;
              if (ivHex) segObj.ivHex = ivHex;
              if (initUri) segObj.initUri = initUri;
              if (initBrStart !== null && initBrLen !== null) { segObj.initBrStart = initBrStart; segObj.initBrLen = initBrLen; }
              segments.push(segObj);
            }
            return { segments, urls, keysObj };
          };

          const emitCapturedAudioManifest = (trackRec, details, epKeyStr) => {
            if (destroyed || !trackRec || !details) return Promise.resolve({ ok: false });
            const { segments, urls, keysObj } = extractV2Segments(details);
            if (!segments.length) return Promise.resolve({ ok: false, error: 'empty_segments' });
            const firstSeg = segments[0];
            const firstKeyUri = firstSeg.keyUri || '';
            return sendWithAck('REANIMEX_EXTRA_AUDIO_MANIFEST', 'saveExtraAudioManifest', {
              episodeKey: epKeyStr || '',
              renditionId: trackRec.renditionId,
              name: trackRec.name,
              lang: trackRec.lang,
              url: trackRec.url || String(details.url || ''),
              audioCodec: trackRec.audioCodec || '',
              isDefault: Boolean(trackRec.isDefault),
              isSelected: Boolean(trackRec.isSelected),
              segments,
              keysByUri: keysObj,
              urls,
              keyUrl: firstKeyUri,
              keyIvHex: firstSeg.ivHex || '',
              keyB64: (firstKeyUri && keysObj[firstKeyUri]) || '',
              mediaSequence: firstSeg.sn || 0,
              stageTimeoutMs: getAudioStageTimeoutMs(),
              referer: window.location.href
            }, 8000);
          };

          const finalizeHarvest = (epKeyStr) => {
            if (destroyed || audioHarvestCompleted) return;
            audioHarvestCompleted = true;
            isHarvestingExtraAudio = false;
            pendingHarvestTarget = null;
            advanceHarvestFn = null;
            clearTrackedTimeout(pendingHarvestAdvanceTimer);
            pendingHarvestAdvanceTimer = null;
            const validTracks = inventorySnapshot.filter((t) => t.validUri);
            const allCaptured = validTracks.every((t) => capturedAudioByRenditionId.has(t.renditionId)) &&
              Object.keys(failedReasonsByRenditionId).length === 0;
            sendWithAck('REANIMEX_AUDIO_HARVEST_COMPLETE', 'reportAudioHarvestComplete', {
              episodeKey: epKeyStr || '',
              allCaptured,
              failedReasons: Object.assign({}, failedReasonsByRenditionId)
            }, 8000);
          };

          const harvestAllAudioTracks = (epKeyStr) => {
            try {
              if (destroyed || audioHarvestStarted) return;
              if (!inventoryFinalized) return;
              audioHarvestStarted = true;
              const validTracks = inventorySnapshot.filter((t) => t.validUri);
              if (validTracks.length === 0) {
                finalizeHarvest(epKeyStr);
                return;
              }
              const origIdx = (typeof inst.audioTrack === 'number' && inst.audioTrack >= 0) ? inst.audioTrack : validTracks[0].id;
              const pending = validTracks.filter((t) => !capturedAudioByRenditionId.has(t.renditionId));
              if (!pending.length) {
                finalizeHarvest(epKeyStr);
                return;
              }
              const stageTimeoutMs = getAudioStageTimeoutMs();
              let step = 0;
              const finishAndRestore = () => {
                try { if (!destroyed && activeHlsInst === inst && inst.audioTrack !== origIdx) inst.audioTrack = origIdx; } catch (_) {}
                finalizeHarvest(epKeyStr);
              };
              const runNext = () => {
                clearTrackedTimeout(pendingHarvestAdvanceTimer);
                pendingHarvestAdvanceTimer = null;
                if (destroyed || activeHlsInst !== inst || step >= pending.length) {
                  finishAndRestore();
                  return;
                }
                const target = pending[step];
                if (capturedAudioByRenditionId.has(target.renditionId)) {
                  step++;
                  runNext();
                  return;
                }
                isHarvestingExtraAudio = true;
                pendingHarvestTarget = target;
                const attempt = (retryCountByRenditionId.get(target.renditionId) || 0) + 1;
                retryCountByRenditionId.set(target.renditionId, attempt);
                emitProgressHeartbeat('switch_audio:' + target.name + ':attempt_' + attempt);
                try { inst.audioTrack = target.id; } catch (_) {}
                pendingHarvestAdvanceTimer = setTrackedTimeout(() => {
                  if (destroyed) return;
                  if (attempt <= 2) {
                    emitProgressHeartbeat('retry_audio:' + target.name + ':attempt_' + (attempt + 1));
                    try { inst.audioTrack = origIdx; } catch (_) {}
                    setTrackedTimeout(runNext, 250);
                  } else {
                    failedReasonsByRenditionId[target.renditionId] = 'timeout_after_' + attempt + '_attempts';
                    step++;
                    runNext();
                  }
                }, stageTimeoutMs);
              };
              advanceHarvestFn = (succeeded, errReason) => {
                clearTrackedTimeout(pendingHarvestAdvanceTimer);
                pendingHarvestAdvanceTimer = null;
                const cur = pending[step];
                if (!cur) { finishAndRestore(); return; }
                if (succeeded) {
                  step++;
                  runNext();
                } else {
                  const attempt = retryCountByRenditionId.get(cur.renditionId) || 1;
                  if (attempt <= 2) {
                    emitProgressHeartbeat('retry_audio_err:' + cur.name + ':' + (errReason || 'error'));
                    try { inst.audioTrack = origIdx; } catch (_) {}
                    setTrackedTimeout(runNext, 350);
                  } else {
                    failedReasonsByRenditionId[cur.renditionId] = String(errReason || 'load_failed');
                    step++;
                    runNext();
                  }
                }
              };
              setTrackedTimeout(runNext, 250);
            } catch (_) {}
          };
          inst.__reanimexHarvestAllAudio = harvestAllAudioTracks;

          if (ev.MANIFEST_LOADING) {
            inst.on(ev.MANIFEST_LOADING, () => {
              activeHlsGen += 1;
              lastVideoTrack = null;
              lastAudioTrack = null;
              manifestLoadedSeen = false;
              manifestParsedSeen = false;
              explicitAudioTracksArraySeen = false;
              inventoryFinalized = false;
              videoLevelSent = false;
              fallbackVideoDetails = null;
              clearTrackedTimeout(targetLevelFallbackTimer);
              targetLevelFallbackTimer = null;
              inventorySnapshot = [];
              audioHarvestStarted = false;
              audioHarvestCompleted = false;
              isHarvestingExtraAudio = false;
              pendingHarvestTarget = null;
              capturedAudioByRenditionId.clear();
              retryCountByRenditionId.clear();
              for (const k of Object.keys(failedReasonsByRenditionId)) delete failedReasonsByRenditionId[k];
              clearAllTrackedTimers();
            });
          }
          if (ev.DESTROYING) {
            inst.on(ev.DESTROYING, () => {
              destroyed = true;
              clearAllTrackedTimers();
              for (const [, waiter] of pendingAckWaiters.entries()) {
                try { waiter.resolve({ ok: false, error: 'destroyed' }); } catch (_) {}
              }
              pendingAckWaiters.clear();
              window.removeEventListener('message', onWindowAck);
              if (baseCfg.isBackgroundDownloadOnly) {
                try { window.removeEventListener('message', onBgQualitySelectMsg); } catch (_) {}
              }
              if (window.__reanimexTopAckHandlers) {
                window.__reanimexTopAckHandlers.delete(handleAckMessage);
              }
              if (activeHlsInst === inst) {
                activeHlsGen += 1;
                lastVideoTrack = null;
                lastAudioTrack = null;
                activeHlsInst = null;
              }
            });
          }
          const maybeFinalizeAndStartHarvest = (rawTracks) => {
            if (destroyed) return;
            const shouldFinalize = manifestParsedSeen && explicitAudioTracksArraySeen;
            reportAudioInventory(rawTracks, true, shouldFinalize).then(() => {
              if (destroyed) return;
              if (shouldFinalize && baseCfg.isBackgroundDownloadOnly) {
                const validTracks = inventorySnapshot.filter((t) => t.validUri);
                if (validTracks.length === 0 || capturedAudioByRenditionId.size > 0) {
                  harvestAllAudioTracks('');
                }
              }
            });
          };

          if (ev.MANIFEST_LOADED) {
            inst.on(ev.MANIFEST_LOADED, (_e, data) => {
              if (destroyed) return;
              manifestLoadedSeen = true;
              if (data && Object.prototype.hasOwnProperty.call(data, 'audioTracks') && Array.isArray(data.audioTracks)) {
                explicitAudioTracksArraySeen = true;
                maybeFinalizeAndStartHarvest(data.audioTracks);
              } else if (manifestParsedSeen && Array.isArray(inst.audioTracks)) {
                explicitAudioTracksArraySeen = true;
                maybeFinalizeAndStartHarvest(inst.audioTracks);
              }
            });
          }
          if (ev.AUDIO_TRACKS_UPDATED) {
            inst.on(ev.AUDIO_TRACKS_UPDATED, (_e, data) => {
              if (destroyed) return;
              const arr = (data && Array.isArray(data.audioTracks)) ? data.audioTracks
                : (Array.isArray(inst.audioTracks) ? inst.audioTracks : null);
              if (arr !== null) {
                explicitAudioTracksArraySeen = true;
                maybeFinalizeAndStartHarvest(arr);
              }
            });
          }
          if (ev.LEVEL_LOADED) {
            inst.on(ev.LEVEL_LOADED, (_e, data) => {
              if (destroyed) return;
              const det = data && data.details;
              if (data && typeof data.level === 'number' && det) {
                loadedLevelsByIdx[data.level] = det;
              }
              if (baseCfg.isBackgroundDownloadOnly) {
                if (waitingQualityPicker) {
                  return;
                }
                if (!manifestParsedSeen) {
                  fallbackVideoDetails = det || fallbackVideoDetails;
                  return;
                }
                if (targetLevelIdx >= 0 && data && typeof data.level === 'number' && data.level !== targetLevelIdx) {
                  return;
                }
              }
              videoLevelSent = true;
              clearTrackedTimeout(targetLevelFallbackTimer);
              targetLevelFallbackTimer = null;
              sendFragmentsToKotlin(det, false, '', !baseCfg.isBackgroundDownloadOnly);
            });
          }
          if (ev.AUDIO_TRACK_LOADED) {
            inst.on(ev.AUDIO_TRACK_LOADED, (_e, data) => {
              if (destroyed) return;
              const details = data && data.details;
              if (!details) return;
              const evTrackId = (data && typeof data.id === 'number') ? data.id : -1;
              const evUrl = String((details && details.url) || '').trim();
              let matchedRec = null;
              if (evTrackId >= 0) {
                matchedRec = inventorySnapshot.find((t) => t.id === evTrackId) || null;
              }
              if (!matchedRec && evUrl) {
                matchedRec = inventorySnapshot.find((t) => t.url && t.url === evUrl) || null;
              }
              if (!matchedRec && evTrackId >= 0 && Array.isArray(inst.audioTracks) && inst.audioTracks[evTrackId]) {
                const selectedId = (typeof inst.audioTrack === 'number') ? inst.audioTrack : evTrackId;
                matchedRec = normalizeTrackRecord(inst.audioTracks[evTrackId], evTrackId, selectedId);
              }
              if (!matchedRec) return;

              const isTargetMatch = Boolean(
                isHarvestingExtraAudio &&
                pendingHarvestTarget &&
                (matchedRec.renditionId === pendingHarvestTarget.renditionId || matchedRec.id === pendingHarvestTarget.id)
              );

              // Never block primary audio queuing behind the extra-audio ACK round-trip
              if (!isHarvestingExtraAudio) {
                const wantFullPrimaryAudio = Boolean(baseCfg.isBackgroundDownloadOnly);
                sendFragmentsToKotlin(details, wantFullPrimaryAudio, '', !baseCfg.isBackgroundDownloadOnly);
              }

              emitCapturedAudioManifest(matchedRec, details, '').then((ack) => {
                if (destroyed) return;
                if (ack && ack.ok) {
                  capturedAudioByRenditionId.set(matchedRec.renditionId, { meta: matchedRec, details });
                }
                if (isTargetMatch && typeof advanceHarvestFn === 'function') {
                  advanceHarvestFn(Boolean(ack && ack.ok), (ack && ack.error) || 'ack_failed');
                } else if (!isHarvestingExtraAudio && baseCfg.isBackgroundDownloadOnly && inventoryFinalized) {
                  harvestAllAudioTracks('');
                }
              });
            });
          }
          if (ev.ERROR) {
            inst.on(ev.ERROR, (_e, data) => {
              if (destroyed || !data) return;
              const det = String(data.details || '');
              const isAudioErr =
                (errDetails.AUDIO_TRACK_LOAD_ERROR && det === errDetails.AUDIO_TRACK_LOAD_ERROR) ||
                (errDetails.AUDIO_TRACK_LOAD_TIMEOUT && det === errDetails.AUDIO_TRACK_LOAD_TIMEOUT) ||
                (errDetails.KEY_LOAD_ERROR && det === errDetails.KEY_LOAD_ERROR) ||
                (errDetails.KEY_LOAD_TIMEOUT && det === errDetails.KEY_LOAD_TIMEOUT) ||
                /audioTrackLoad|keyLoad/i.test(det);
              if (isHarvestingExtraAudio && pendingHarvestTarget && (isAudioErr || data.fatal === true)) {
                if (typeof advanceHarvestFn === 'function') {
                  advanceHarvestFn(false, det || 'hls_error');
                }
              }
            });
          }
          if (ev.KEY_LOADED) {
            inst.on(ev.KEY_LOADED, (_e, data) => {
              try {
                if (destroyed) return;
                const frag = (data && data.frag) || {};
                const dec = (data && data.keyInfo && data.keyInfo.decryptdata) || frag.decryptdata || null;
                const rawKey = dec && dec.key;
                if (rawKey && rawKey.byteLength === 16) {
                  const bytes = new Uint8Array(rawKey.buffer || rawKey, rawKey.byteOffset || 0, rawKey.byteLength);
                  let bin = '';
                  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
                  const keyB64 = btoa(bin);
                  const keyIvHex = (dec.iv && dec.iv.length)
                    ? '0x' + Array.from(dec.iv).map((b) => Number(b).toString(16).padStart(2, '0')).join('')
                    : '';
                  const keyUriAbs = (dec && typeof dec.uri === 'string' && dec.uri.trim())
                    ? (() => { try { return new URL(dec.uri.trim(), window.location.href).href; } catch (_) { return dec.uri.trim(); } })()
                    : '';
                  if (keyUriAbs) {
                    capturedKeysByUri.set(keyUriAbs, keyB64);
                    // Opportunistically re-emit any already-captured audio manifest that references this exact keyUri
                    capturedAudioByRenditionId.forEach((entry) => {
                      const frags = (entry.details && entry.details.fragments) || [];
                      const usesKey = frags.some((f) => {
                        const kd = f && (f.decryptdata || f.levelkey);
                        if (!kd || !kd.uri) return false;
                        try { return new URL(kd.uri.trim(), entry.details.url || window.location.href).href === keyUriAbs; } catch (_) { return kd.uri.trim() === keyUriAbs; }
                      });
                      if (usesKey) emitCapturedAudioManifest(entry.meta, entry.details, '');
                    });
                  }
                  const isAudioTrack = String(frag.type || '').toLowerCase() === 'audio';
                  if (window.top && window.top !== window.self) {
                    window.top.postMessage({ type: 'REANIMEX_HLS_KEY', keyB64, keyIvHex, isAudioTrack, episodeKey: '' }, '*');
                  } else {
                    sendOriginScopedBridge('saveHlsKey', { episodeKey: '', isAudioTrack, keyB64, keyIvHex });
                  }
                }
              } catch (_) {}
            });
          }
          if (ev.MANIFEST_PARSED) {
            inst.on(ev.MANIFEST_PARSED, (_e, data) => {
              if (destroyed) return;
              manifestParsedSeen = true;
              window.__rxDiskCacheRatio = 0;
              if (typeof window.__rxSyncGrayBufferedBar === 'function') window.__rxSyncGrayBufferedBar();
              const liveTracks = (data && Array.isArray(data.audioTracks)) ? data.audioTracks
                : (Array.isArray(inst.audioTracks) ? inst.audioTracks : null);
              if (explicitAudioTracksArraySeen || (liveTracks !== null && (manifestLoadedSeen || liveTracks.length > 0))) {
                explicitAudioTracksArraySeen = true;
                maybeFinalizeAndStartHarvest(liveTracks || inventorySnapshot);
              }
              if (baseCfg.isBackgroundDownloadOnly) try {
                const wantQ = String((baseCfg && baseCfg.downloadQuality) || localStorage.getItem('reanimex_dl_quality') || 'auto').trim().toLowerCase();
                const targetH = (wantQ && wantQ !== 'auto') ? parseInt(wantQ.replace(/p$/i, ''), 10) : NaN;
                targetLevelIdx = -1;
                // Preserve Hls.js adaptive ABR when quality is 'auto'; only pin on explicit numeric targetH
                if (Number.isFinite(targetH) && targetH > 0 && Array.isArray(inst.levels) && inst.levels.length >= 1) {
                  const candidates = [];
                  inst.levels.forEach((lv, i) => {
                    const h = Number(lv && lv.height) || 0;
                    const w = Number(lv && lv.width) || 0;
                    const bitrate = Number(lv && (lv.bitrate || lv.maxBitrate)) || 0;
                    if (h > 0) candidates.push({ idx: i, h, w, bitrate });
                  });
                  let chosen = candidates.find((c) => c.h === targetH)
                    || candidates.find((c) => Math.abs(c.h - targetH) <= 12)
                    || null;
                  if (chosen && chosen.idx >= 0) {
                    waitingQualityPicker = false;
                    targetLevelIdx = chosen.idx;
                    inst.startLevel = chosen.idx;
                    inst.loadLevel = chosen.idx;
                    inst.currentLevel = chosen.idx;
                    inst.nextLevel = chosen.idx;
                    inst.autoLevelCapping = chosen.idx;
                    const cachedDet = loadedLevelsByIdx[chosen.idx];
                    if (cachedDet && !videoLevelSent) {
                      videoLevelSent = true;
                      clearTrackedTimeout(targetLevelFallbackTimer);
                      targetLevelFallbackTimer = null;
                      sendFragmentsToKotlin(cachedDet, false);
                    }
                  } else if (candidates.length > 0 && !qualityUnavailableNotified) {
                    waitingQualityPicker = true;
                    qualityUnavailableNotified = true;
                    clearTrackedTimeout(targetLevelFallbackTimer);
                    targetLevelFallbackTimer = null;
                    const reqLabel = wantQ.endsWith('p') ? wantQ : (targetH + 'p');
                    if (window.top && window.top !== window.self) {
                      window.top.postMessage({
                        type: 'REANIMEX_BG_QUALITY_UNAVAILABLE',
                        requestedQuality: reqLabel,
                        levels: candidates
                      }, '*');
                    } else {
                      sendOriginScopedBridge('builtInQualityUnavailable', {
                        episodeKey: '',
                        requestedQuality: reqLabel,
                        levels: candidates
                      });
                    }
                  }
                }
                if (!waitingQualityPicker && targetLevelIdx < 0 && !videoLevelSent && fallbackVideoDetails) {
                  videoLevelSent = true;
                  clearTrackedTimeout(targetLevelFallbackTimer);
                  targetLevelFallbackTimer = null;
                  sendFragmentsToKotlin(fallbackVideoDetails, false);
                }
              } catch (_) {}
            });
          }
          log('Hooked window.Hls (300s buffer + FastStream v2 prefetcher + deterministic multi-audio barrier)');
        } catch (_) {}
        return inst;
      };
      Wrapped.prototype = OrigHls.prototype;
      try { Object.setPrototypeOf(Wrapped, OrigHls); } catch (_) {}
      Wrapped.__reanimexWrapped = true;
      return Wrapped;
    };

    try {
      if (window.Hls) {
        window.Hls = wrapHls(window.Hls);
      } else {
        let _hlsRef;
        Object.defineProperty(window, 'Hls', {
          configurable: true,
          enumerable: true,
          get() { return _hlsRef; },
          set(val) { _hlsRef = wrapHls(val); }
        });
      }
    } catch (_) {}
  }

  // Listen for Load Full Episode & Mobile UI Snapshot requests from main page (origin + source verified! #3)
  window.addEventListener('message', (ev) => {
    const d = ev && ev.data;
    if (!d || typeof d !== 'object') return;
    if (ev.source !== window.top || !isTrustedSiteOrigin(ev.origin)) return;
    if (d.type === 'REANIMEX_CANCEL_BUFFER') {
      window.__rxBufferActiveInFrame = false;
      window.__rxDiskCacheRatio = 0;
      if (typeof window.__rxSyncGrayBufferedBar === 'function') window.__rxSyncGrayBufferedBar();
      return;
    }
    if (d.type === 'REANIMEX_BUFFER_CURRENT_EP') {
      window.__rxBufferActiveInFrame = true;
      const epKeyStr = String(d.episodeKey || '');
      const validVideo = lastVideoTrack && lastVideoTrack.hlsGen === activeHlsGen && Array.isArray(lastVideoTrack.urls) && lastVideoTrack.urls.length > 0 ? lastVideoTrack : null;
      const validAudio = lastAudioTrack && lastAudioTrack.hlsGen === activeHlsGen && Array.isArray(lastAudioTrack.urls) && lastAudioTrack.urls.length > 0 ? lastAudioTrack : null;
      const emitBufTrack = (trk) => {
        if (!trk) return;
        const idx = getCurrentSegIndex(trk.durations || []);
        try {
          window.top.postMessage({
            type: 'REANIMEX_HLS_PREFETCH',
            urls: trk.urls,
            durations: trk.durations || [],
            referer: window.location.href,
            episodeKey: epKeyStr,
            startIndex: idx,
            forceFull: false,
            userExplicitBuffer: true,
            isAudioTrack: Boolean(trk.isAudioTrack),
            keyUrl: String(trk.keyUrl || ''),
            keyIvHex: String(trk.keyIvHex || ''),
            mediaSequence: Number(trk.mediaSequence || 0),
            hasDiscontinuity: Boolean(trk.hasDiscontinuity)
          }, ev.origin);
        } catch (_) {}
      };
      emitBufTrack(validVideo);
      emitBufTrack(validAudio);
      return;
    }
    if (d.type === 'REANIMEX_LOAD_FULL_EP') {
      window.__rxBufferActiveInFrame = false;
      const epKeyStr = String(d.episodeKey || '');
      const reqId = String(d.requestId || '');
      const validVideo = lastVideoTrack && lastVideoTrack.hlsGen === activeHlsGen && Array.isArray(lastVideoTrack.urls) && lastVideoTrack.urls.length > 0 ? lastVideoTrack : null;
      const validAudio = lastAudioTrack && lastAudioTrack.hlsGen === activeHlsGen && Array.isArray(lastAudioTrack.urls) && lastAudioTrack.urls.length > 0 ? lastAudioTrack : null;
      const expectsAudio = Boolean((validVideo && validVideo.expectsSeparateAudio) || validAudio);
      const emitTrack = (trk) => {
        if (!trk) return;
        try {
          window.top.postMessage({
            type: 'REANIMEX_HLS_PREFETCH',
            urls: trk.urls,
            durations: trk.durations || [],
            referer: window.location.href,
            episodeKey: epKeyStr,
            startIndex: 0,
            forceFull: true,
            isAudioTrack: Boolean(trk.isAudioTrack),
            keyUrl: String(trk.keyUrl || ''),
            keyIvHex: String(trk.keyIvHex || ''),
            mediaSequence: Number(trk.mediaSequence || 0),
            hasDiscontinuity: Boolean(trk.hasDiscontinuity),
            expectsSeparateAudio: expectsAudio,
            segmentsMeta: Array.isArray(trk.segmentsMeta) ? trk.segmentsMeta : []
          }, ev.origin);
        } catch (_) {}
      };
      emitTrack(validVideo);
      emitTrack(validAudio);
      if (activeHlsInst && typeof activeHlsInst.__reanimexHarvestAllAudio === 'function') {
        activeHlsInst.__reanimexHarvestAllAudio(epKeyStr);
      }
      try {
        ev.source.postMessage({
          type: 'REANIMEX_LOAD_FULL_EP_ACK',
          requestId: reqId,
          episodeKey: epKeyStr,
          accepted: Boolean(validVideo),
          hasVideo: Boolean(validVideo),
          hasAudio: Boolean(validAudio),
          expectsAudio: expectsAudio,
          reason: validVideo ? 'ok' : 'no_live_video_track'
        }, ev.origin);
      } catch (_) {}
    } else if (d.type === 'REANIMEX_SNAPSHOT_REQ') {
      try {
        const p = document.querySelector('.art-video-player');
        if (!p) return;
        const rectOf = (el) => {
          if (!el) return null;
          const r = el.getBoundingClientRect();
          const cs = getComputedStyle(el);
          return {
            tag: el.tagName,
            cls: (el.className || '').toString().slice(0, 120),
            x: Math.round(r.left), y: Math.round(r.top), w: Math.round(r.width), h: Math.round(r.height),
            bg: cs.backgroundColor, color: cs.color, radius: cs.borderRadius
          };
        };
        const gear = p.querySelector('.art-control-setting, [class*="setting"]');
        const bottom = p.querySelector('.art-bottom');
        const prog = p.querySelector('.art-progress, .art-control-progress');
        const snap = JSON.stringify({
          iframeUrl: location.href.slice(0, 160),
          viewport: { w: window.innerWidth, h: window.innerHeight, dpr: window.devicePixelRatio },
          player: rectOf(p),
          nativeGear: rectOf(gear),
          bottomBar: rectOf(bottom),
          progressBar: rectOf(prog),
          topBar: rectOf(p.querySelector('.reanimex-top-bar')),
          playerHtmlPreview: p.outerHTML.slice(0, 2600)
        });
        if (window.top && window.top !== window.self) {
          window.top.postMessage({ type: 'REANIMEX_SNAPSHOT_RES', snapshot: snap }, ev.origin);
        } else {
          try {
            window.ReAnimeXBridge?.postMessage?.(JSON.stringify({ action: 'reportUiSnapshot', snapshot: snap }));
          } catch (_) {}
        }
      } catch (_) {}
    } else if (d.type === 'REANIMEX_SYNC_AUTO_PIP') {
      try {
        const raw = localStorage.getItem('reanimex_artplayer_layout_v5');
        if (raw) {
          const arr = JSON.parse(raw);
          if (Array.isArray(arr)) {
            let found = false;
            arr.forEach((it) => { if (it && it.id === 'autoPip') { it.enabled = Boolean(d.enabled); found = true; } });
            if (!found) arr.push({ id: 'autoPip', enabled: Boolean(d.enabled), place: 'menu' });
            localStorage.setItem('reanimex_artplayer_layout_v5', JSON.stringify(arr));
          }
        }
      } catch (_) {}
    } else if (d.type === 'REANIMEX_PIP_MODE') {
      const p = document.querySelector('.art-video-player');
      if (p) p.classList.toggle('reanimex-in-pip', Boolean(d.active));
    } else if (d.type === 'REANIMEX_SWIPE_LEVELS') {
      if (typeof d.brightness === 'number') window.__reanimexLastBrightness = d.brightness;
      if (typeof d.volume === 'number') window.__reanimexLastVolume = d.volume;
      if (d.hudStyle === 'horizontal' || d.hudStyle === 'vertical') {
        window.__REANIMEX_SWIPE_HUD_STYLE__ = d.hudStyle;
        try { localStorage.setItem('reanimex_swipe_hud_style', d.hudStyle); } catch (_) {}
      }
    } else if (d.type === 'REANIMEX_SWIPE_HUD_STYLE_SYNC') {
      const nextStyle = d.style === 'horizontal' ? 'horizontal' : 'vertical';
      window.__REANIMEX_SWIPE_HUD_STYLE__ = nextStyle;
      try { localStorage.setItem('reanimex_swipe_hud_style', nextStyle); } catch (_) {}
    } else if (d.type === 'REANIMEX_PIP_TOGGLE_PLAY') {
      const p = document.querySelector('.art-video-player');
      const v = p && p.querySelector('video');
      if (v) {
        const nextPlaying = v.paused;
        if (nextPlaying) v.play().catch(() => {});
        else v.pause();
        const subsVisible = !p.classList.contains('reanimex-subs-hidden');
        try { window.top.postMessage({ type: 'REANIMEX_PIP_STATE', playing: nextPlaying, subsVisible, muted: Boolean(v.muted) }, '*'); } catch (_) {}
      }
    } else if (d.type === 'REANIMEX_PIP_TOGGLE_SUBS') {
      const p = document.querySelector('.art-video-player');
      const v = p && p.querySelector('video');
      if (p) {
        p.classList.toggle('reanimex-subs-hidden');
        const subsVisible = !p.classList.contains('reanimex-subs-hidden');
        try { window.top.postMessage({ type: 'REANIMEX_PIP_STATE', playing: Boolean(v && !v.paused), subsVisible, muted: Boolean(v && v.muted) }, '*'); } catch (_) {}
      }
    } else if (d.type === 'REANIMEX_PIP_SEEK_BACK' || d.type === 'REANIMEX_PIP_SEEK_FWD') {
      const p = document.querySelector('.art-video-player');
      const v = p && p.querySelector('video');
      if (v) {
        const delta = d.type === 'REANIMEX_PIP_SEEK_FWD' ? 10 : -10;
        try {
          v.currentTime = Math.max(0, Math.min(v.duration || (v.currentTime + 10), v.currentTime + delta));
        } catch (_) {}
      }
    } else if (d.type === 'REANIMEX_PIP_TOGGLE_MUTE') {
      const p = document.querySelector('.art-video-player');
      const v = p && p.querySelector('video');
      if (v) {
        try { v.muted = !v.muted; } catch (_) {}
        const subsVisible = !p.classList.contains('reanimex-subs-hidden');
        try { window.top.postMessage({ type: 'REANIMEX_PIP_STATE', playing: !v.paused, subsVisible, muted: Boolean(v.muted) }, '*'); } catch (_) {}
      }
    } else if (d.type === 'REANIMEX_PIP_SKIP_85') {
      const p = document.querySelector('.art-video-player');
      const v = p && p.querySelector('video');
      if (v) {
        try {
          v.currentTime = Math.max(0, Math.min(v.duration || (v.currentTime + 85), v.currentTime + 85));
        } catch (_) {}
      }
    } else if (d.type === 'REANIMEX_CACHE_PROGRESS') {
      // Never inject sibling elements or alter .art-progress positioning (keeps native tap & drag seeking 100% intact).
      // Persist disk cache ratio and merge with live video.buffered so ArtPlayer never overwrites the gray bar back down.
      window.__rxDiskCacheRatio = Math.max(0, Math.min(1, Number(d.ratio) || 0));
      if (typeof window.__rxSyncGrayBufferedBar === 'function') {
        window.__rxSyncGrayBufferedBar();
      }
    }
  });

  // Keep ArtPlayer's native gray .art-progress-loaded bar accurately synced to max(browserBuffered, diskCached)
  window.__rxDiskCacheRatio = 0;
  window.__rxSyncGrayBufferedBar = () => {
    try {
      const p = document.querySelector('.art-video-player');
      if (!p) return;
      const loaded = p.querySelector('.art-progress-loaded') || p.querySelector('.art-control-progress-inner .art-progress-loaded');
      const v = p.querySelector('video');
      if (v && !v.__rxBufBarBound) {
        v.__rxBufBarBound = true;
        const onSync = () => { try { window.__rxSyncGrayBufferedBar(); } catch (_) {} };
        const onReset = () => { try { window.__rxDiskCacheRatio = 0; window.__rxSyncGrayBufferedBar(); } catch (_) {} };
        v.addEventListener('progress', onSync, { passive: true });
        v.addEventListener('timeupdate', onSync, { passive: true });
        v.addEventListener('seeked', onSync, { passive: true });
        v.addEventListener('emptied', onReset, { passive: true });
        v.addEventListener('loadstart', onReset, { passive: true });
      }
      if (!loaded) return;
      if (!loaded.__rxStyleObserved && typeof MutationObserver === 'function') {
        loaded.__rxStyleObserved = true;
        try {
          const obs = new MutationObserver(() => {
            if (loaded.__rxApplyingBar) return;
            try { window.__rxSyncGrayBufferedBar(); } catch (_) {}
          });
          loaded.__rxBarObs = obs;
          obs.observe(loaded, { attributes: true, attributeFilter: ['style'] });
        } catch (_) {}
      }
      let browserPct = 0;
      if (v && Number.isFinite(v.duration) && v.duration > 0 && v.buffered && v.buffered.length > 0) {
        const ct = Number.isFinite(v.currentTime) ? v.currentTime : 0;
        let bestEnd = 0;
        for (let i = 0; i < v.buffered.length; i++) {
          const s = v.buffered.start(i);
          const e = v.buffered.end(i);
          if (ct >= s - 1 && ct <= e + 1) {
            bestEnd = Math.max(bestEnd, e);
          } else if (e > bestEnd && s <= ct + 1) {
            bestEnd = e;
          }
        }
        if (bestEnd === 0) bestEnd = v.buffered.end(v.buffered.length - 1);
        browserPct = Math.max(0, Math.min(100, (bestEnd / v.duration) * 100));
      }
      const diskPct = Math.max(0, Math.min(100, (Number(window.__rxDiskCacheRatio) || 0) * 100));
      const mergedPct = Math.max(browserPct, diskPct);
      const targetWidth = mergedPct.toFixed(1) + '%';
      loaded.__rxApplyingBar = true;
      try {
        if (loaded.style.width !== targetWidth) {
          loaded.style.setProperty('width', targetWidth, 'important');
        }
        if (loaded.style.opacity !== '1') {
          loaded.style.setProperty('opacity', '1', 'important');
        }
        if (!loaded.__rxBgChecked) {
          loaded.__rxBgChecked = true;
          const bg = window.getComputedStyle ? window.getComputedStyle(loaded).backgroundColor : '';
          if (!bg || bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)') {
            loaded.style.setProperty('background-color', 'rgba(255, 255, 255, 0.35)', 'important');
          }
        }
      } finally {
        try { if (loaded.__rxBarObs) loaded.__rxBarObs.takeRecords(); } catch (_) {}
        loaded.__rxApplyingBar = false;
      }
    } catch (_) {}
  };

  // Override native browser Video PiP so tapping Re:ANIME's fullscreen PiP button launches
  // Re:anime X's True Android Activity PiP (preserving soft .ass / libass subtitles!)
  if (window.top !== window.self) {
    try {
      const proto = HTMLVideoElement && HTMLVideoElement.prototype;
      if (proto && !proto.__reanimexPipHooked) {
        proto.__reanimexPipHooked = true;
        proto.requestPictureInPicture = function () {
          try {
            window.top.postMessage({ type: 'REANIMEX_REQUEST_PIP' }, '*');
          } catch (_) {}
          return Promise.resolve(null);
        };
      }
    } catch (_) {}
  }

  // =========================================================================
  // 3. EARLY BAIL-OUT: Only attach ArtPlayer UI & touch handlers on player frames
  // =========================================================================
  let artPlayerInitialized = false;

  const initArtPlayerEnhancements = (player) => {
    if (artPlayerInitialized || !player) return;
    artPlayerInitialized = true;
    setTimeout(() => { try { if (typeof window.__rxSyncGrayBufferedBar === 'function') window.__rxSyncGrayBufferedBar(); } catch (_) {} }, 350);

    // Extract ALL subtitle tracks directly from live ArtPlayer instances/settings (catches flixcloud encrypted configs!)
    (function harvestArtPlayerSubtitles() {
      let lastArtSubSig = '';
      const scanArtSubs = () => {
        try {
          const instances = [];
          if (window.Artplayer && Array.isArray(window.Artplayer.instances)) {
            instances.push(...window.Artplayer.instances);
          }
          if (window.__reanimexLastArt) instances.push(window.__reanimexLastArt);
          const out = [];
          const seen = new Set();
          const pushSub = (rawUrl, rawLabel) => {
            const u = String(rawUrl || '').trim();
            if (!u || !/^https?:\/\//i.test(u)) return;
            const lbl = String(rawLabel || '').replace(/<[^>]*>/g, '').trim().slice(0, 40);
            if (/thumb|sprite|storyboard|\.bif(\?|$)/i.test(u + ' ' + lbl)) return;
            if (!(/\.(ass|vtt|srt|sup)(\?|$)/i.test(u) || /\/subtitles?\//i.test(u))) return;
            if (seen.has(u)) return;
            seen.add(u);
            out.push({ url: u, label: lbl || ('Subtitles ' + (out.length + 1)) });
          };
          const walkSettings = (arr, depth) => {
            if (!Array.isArray(arr) || depth > 4) return;
            for (let i = 0; i < arr.length; i++) {
              const it = arr[i];
              if (!it || typeof it !== 'object') continue;
              if (it.url || it.file || it.src) pushSub(it.url || it.file || it.src, it.html || it.name || it.label || it.tooltip);
              if (Array.isArray(it.selector)) walkSettings(it.selector, depth + 1);
            }
          };
          for (const art of instances) {
            if (!art || typeof art !== 'object') continue;
            if (art.option) {
              if (art.option.subtitle && art.option.subtitle.url) pushSub(art.option.subtitle.url, art.option.subtitle.name || 'Subtitles');
              if (Array.isArray(art.option.settings)) walkSettings(art.option.settings, 0);
            }
            if (art.setting && Array.isArray(art.setting.option)) walkSettings(art.setting.option, 0);
          }
          document.querySelectorAll('track[src]').forEach((tr) => {
            pushSub(tr.getAttribute('src'), tr.getAttribute('label') || tr.getAttribute('srclang'));
          });
          if (out.length > 0) {
            // Sort English first so MKV defaults to English instead of Arabic
            out.sort((a, b) => {
              const ae = (/^eng|english/i.test(a.label) || /_eng_/i.test(a.url)) ? 0 : 1;
              const be = (/^eng|english/i.test(b.label) || /_eng_/i.test(b.url)) ? 0 : 1;
              return ae - be;
            });
            const sig = out.map(x => x.url).join('|');
            if (sig !== lastArtSubSig) {
              lastArtSubSig = sig;
              const msg = {
                type: 'REANIMEX_STREAM_EXTRAS',
                tracks: out,
                introStart: -1,
                introEnd: -1,
                outroStart: -1,
                outroEnd: -1,
                referer: location.href
              };
              if (window.top && window.top !== window) {
                window.top.postMessage(msg, '*');
              } else if (window.ReAnimeXBridge && typeof window.ReAnimeXBridge.postMessage === 'function') {
                window.ReAnimeXBridge.postMessage(JSON.stringify(Object.assign({ action: 'saveEpisodeStreamExtras', episodeKey: '' }, msg)));
              }
            }
          }
        } catch (_) {}
      };
      scanArtSubs();
      setTimeout(scanArtSubs, 600);
      setTimeout(scanArtSubs, 1600);
      setTimeout(scanArtSubs, 3200);
    })();

    // Geometry-locked single PiP button aligned directly to the left of the bottom-right row (-10 / +10 / Fullscreen)
    (function ensureSingleNativeArtPipButton() {
      const ensureCss = () => {
        if (document.getElementById('reanimex-art-pip-css')) return;
        const st = document.createElement('style');
        st.id = 'reanimex-art-pip-css';
        st.textContent =
          'html body .art-video-player.art-mobile .art-controls-right .art-control-pip, ' +
          'html body .art-video-player:not(.art-fullscreen) .art-controls-right .art-control-pip, ' +
          'html body .art-video-player .art-controls-right .art-control-pip { ' +
          'display: inline-flex !important; visibility: visible !important; opacity: 1 !important; ' +
          'align-items: center !important; justify-content: center !important; }';
        (document.head || document.documentElement).appendChild(st);
      };
      const tryEnsure = () => {
        try {
          ensureCss();
          const player = document.querySelector('.art-video-player');
          const rightBar = document.querySelector('.art-controls-right');
          if (!player || !rightBar) return;
          const pRect = player.getBoundingClientRect();
          if (pRect.width < 120 || pRect.height < 80) return;

          // Collect visible bottom-right controls (exclude top-right gear & PiP buttons)
          const bottomBtns = Array.from(rightBar.children).filter((el) => {
            if (!(el instanceof Element)) return false;
            if (el.classList.contains('art-control-pip') || el.classList.contains('reanimex-art-pip-btn')) return false;
            if (el.classList.contains('art-control-setting')) return false;
            const r = el.getBoundingClientRect();
            return r.width >= 14 && r.height >= 14 && r.top > pRect.top + pRect.height * 0.45;
          });
          if (!bottomBtns.length) return;
          bottomBtns.sort((a, b) => a.getBoundingClientRect().left - b.getBoundingClientRect().left);
          const anchor = bottomBtns[0];
          const aRect = anchor.getBoundingClientRect();
          const rbRect = rightBar.getBoundingClientRect();

          let pipBtn = rightBar.querySelector('.art-control-pip');
          const existingCustom = rightBar.querySelector('.reanimex-art-pip-btn');
          if (pipBtn) {
            if (existingCustom) existingCustom.remove();
          } else if (existingCustom) {
            pipBtn = existingCustom;
          } else {
            const btn = document.createElement('div');
            btn.className = 'art-control reanimex-art-pip-btn hint--rounded hint--top';
            btn.setAttribute('aria-label', 'Picture-in-Picture');
            btn.style.cssText = 'display:inline-flex;align-items:center;justify-content:center;cursor:pointer;color:#fff;flex-shrink:0;';
            btn.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="4" width="20" height="16" rx="2"/><rect x="12" y="12" width="7" height="5" rx="1" fill="currentColor" stroke="none"/></svg>';
            btn.addEventListener('click', (ev) => {
              ev.preventDefault();
              ev.stopPropagation();
              try { window.top.postMessage({ type: 'REANIMEX_REQUEST_PIP' }, '*'); } catch (_) {}
            });
            rightBar.insertBefore(btn, anchor);
            pipBtn = btn;
          }

          const anchorPos = window.getComputedStyle(anchor).position;
          const isCompactBottomBar = rbRect.height <= 68 && rbRect.top > pRect.top + pRect.height * 0.45 && anchorPos !== 'absolute' && anchorPos !== 'fixed';

          pipBtn.style.setProperty('display', 'inline-flex', 'important');
          pipBtn.style.setProperty('visibility', 'visible', 'important');
          pipBtn.style.setProperty('opacity', '1', 'important');
          pipBtn.style.setProperty('align-items', 'center', 'important');
          pipBtn.style.setProperty('justify-content', 'center', 'important');

          if (isCompactBottomBar) {
            if (pipBtn.nextElementSibling !== anchor) {
              rightBar.insertBefore(pipBtn, anchor);
            }
            pipBtn.style.setProperty('position', 'static', 'important');
            pipBtn.style.setProperty('left', 'auto', 'important');
            pipBtn.style.setProperty('right', 'auto', 'important');
            pipBtn.style.setProperty('top', 'auto', 'important');
            pipBtn.style.setProperty('bottom', 'auto', 'important');
            pipBtn.style.setProperty('transform', 'none', 'important');
            pipBtn.style.setProperty('width', 'auto', 'important');
            pipBtn.style.setProperty('height', 'auto', 'important');
            pipBtn.style.setProperty('margin', '0 4px', 'important');
          } else {
            // rightBar spans the player or buttons are positioned: anchor directly to the left of the leftmost bottom-right control (-10)
            const refParent = pipBtn.offsetParent || rightBar;
            const refRect = refParent.getBoundingClientRect();
            const btnW = Math.max(24, Math.min(40, Math.round(aRect.width || 30)));
            const btnH = Math.max(24, Math.min(40, Math.round(aRect.height || 30)));
            const targetLeft = Math.max(4, Math.round(aRect.left - refRect.left - btnW - 6));
            const targetTop = Math.round(aRect.top - refRect.top);
            pipBtn.style.setProperty('position', 'absolute', 'important');
            pipBtn.style.setProperty('left', targetLeft + 'px', 'important');
            pipBtn.style.setProperty('top', targetTop + 'px', 'important');
            pipBtn.style.setProperty('right', 'auto', 'important');
            pipBtn.style.setProperty('bottom', 'auto', 'important');
            pipBtn.style.setProperty('width', btnW + 'px', 'important');
            pipBtn.style.setProperty('height', btnH + 'px', 'important');
            pipBtn.style.setProperty('transform', 'none', 'important');
            pipBtn.style.setProperty('margin', '0', 'important');
            pipBtn.style.setProperty('background', 'transparent', 'important');
            pipBtn.style.setProperty('padding', '0', 'important');
          }
        } catch (_) {}
      };
      tryEnsure();
      setTimeout(tryEnsure, 700);
      setTimeout(tryEnsure, 1800);
      let pipTimer = null;
      const schedulePipAlign = () => {
        if (pipTimer) clearTimeout(pipTimer);
        pipTimer = setTimeout(tryEnsure, 120);
      };
      document.addEventListener('fullscreenchange', schedulePipAlign);
      document.addEventListener('webkitfullscreenchange', schedulePipAlign);
      window.addEventListener('resize', schedulePipAlign, { passive: true });
      document.addEventListener('pointerup', schedulePipAlign, { passive: true, capture: true });
    })();

    window.addEventListener('error', (ev) => {
      logErr(`${ev.message || 'Script error'} (${ev.filename ? ev.filename.split('/').pop() : 'page'}:${ev.lineno || 0})`);
    });

    const STORAGE_KEY = 'reanimex_artplayer_layout_v5';
    const DEFAULT_ITEMS = [
      { id: 'silentTapPause', label: 'Silent Tap Pause', enabled: false, place: 'topbar' },
      { id: 'screenLock', label: 'Screen Lock', enabled: true, place: 'topbar' },
      { id: 'hold2x', label: 'Hold-Slide Speed', enabled: false, place: 'menu' },
      { id: 'doubleTapSeek', label: 'Double-Tap Seek', enabled: false, place: 'menu' },
      { id: 'swipeGestures', label: 'Swipe Gestures', enabled: true, place: 'menu' },
      { id: 'autoPip', label: 'Auto PiP', enabled: false, place: 'menu' }
    ];

    let layout = DEFAULT_ITEMS.map((x) => Object.assign({}, x));
    try {
      const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null');
      if (Array.isArray(saved) && saved.length) {
        const byId = new Map(saved.map((x) => [x.id, x]));
        const merged = [];
        saved.forEach((s) => {
          const def = DEFAULT_ITEMS.find((d) => d.id === s.id);
          if (def) {
            const place = s.place === 'topbar' ? 'topbar' : 'menu';
            merged.push(Object.assign({}, def, s, { place }));
          }
        });
        DEFAULT_ITEMS.forEach((d) => {
          if (!byId.has(d.id)) merged.push(Object.assign({}, d));
        });
        layout = merged;
      }
    } catch (_) {}

    const saveLayout = () => {
      try { localStorage.setItem(STORAGE_KEY, JSON.stringify(layout)); } catch (_) {}
    };
    const getItem = (id) => layout.find((x) => x.id === id);
    const isEnabled = (id) => {
      const item = getItem(id);
      return item ? item.enabled !== false : true;
    };

    const SVGS = {
      screenLock: '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect width="16" height="11" x="4" y="11" rx="2" ry="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/></svg>',
      silentTapPause: '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><line x1="10" x2="10" y1="15" y2="9"/><line x1="14" x2="14" y1="15" y2="9"/></svg>',
      hold2x: '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"/></svg>',
      doubleTapSeek: '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="13 19 22 12 13 5 13 19"/><polygon points="2 19 11 12 2 5 2 19"/></svg>',
      swipeGestures: '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/></svg>',
      autoPip: '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="4" width="20" height="16" rx="2"/><rect x="12" y="12" width="7" height="5" rx="1" fill="currentColor" stroke="none"/></svg>',
      pencil: '<svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M17 3a2.85 2.83 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z"/><path d="m15 5 4 4"/></svg>',
      grip: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><line x1="4" x2="20" y1="9" y2="9"/><line x1="4" x2="20" y1="15" y2="15"/></svg>'
    };

    const isFullscreenActive = (p) => {
      return Boolean(
        document.fullscreenElement ||
        document.webkitFullscreenElement ||
        (p && (p.classList.contains('art-fullscreen') || p.classList.contains('art-fullscreen-web')))
      );
    };

    if (!document.getElementById('reanimex-art-style')) {
      const st = document.createElement('style');
      st.id = 'reanimex-art-style';
      st.textContent = `
        /* Override ArtPlayer's global svg { fill: currentColor } so outline icons stay crisp */
        .reanimex-top-btn svg,
        .reanimex-top-btn svg *,
        .reanimex-dnd-modal svg,
        .reanimex-dnd-modal svg *,
        .art-setting-item[data-reanimex-item="1"] svg,
        .art-setting-item[data-reanimex-item="1"] svg *,
        #reanimex-unlock-pill svg,
        #reanimex-unlock-pill svg * {
          fill: none !important;
          stroke: currentColor !important;
        }

        .art-video-player.reanimex-silent-hide .art-bottom,
        .art-video-player.reanimex-silent-hide .art-mask,
        .art-video-player.reanimex-silent-hide .art-control-playAndPauseCenter,
        .art-video-player.reanimex-silent-hide .reanimex-top-bar {
          opacity: 0 !important;
          transition: opacity 120ms ease !important;
        }
        .art-video-player.reanimex-silent-hide .art-mask {
          pointer-events: none !important;
        }
        /* True Activity PiP mode: hide player chrome so only video + soft .ass/libass subtitles fill the PiP window */
        .art-video-player.reanimex-in-pip .art-bottom,
        .art-video-player.reanimex-in-pip .art-mask,
        .art-video-player.reanimex-in-pip .reanimex-top-bar,
        .art-video-player.reanimex-in-pip .art-layers,
        .art-video-player.reanimex-in-pip .art-settings,
        .art-video-player.reanimex-in-pip .art-control-playAndPauseCenter {
          display: none !important;
          opacity: 0 !important;
          visibility: hidden !important;
          pointer-events: none !important;
        }
        /* CC toggle from PiP window: cleanly hide/show both libass soft subs and native VTT subs */
        .art-video-player.reanimex-subs-hidden .artplayer-plugin-libass,
        .art-video-player.reanimex-subs-hidden .libassjs-canvas,
        .art-video-player.reanimex-subs-hidden .art-subtitle {
          opacity: 0 !important;
          visibility: hidden !important;
        }

        .rx-art-switch {
          width: 30px;
          height: 17px;
          border-radius: 999px;
          background: rgba(255, 255, 255, 0.22);
          position: relative;
          display: inline-flex;
          align-items: center;
          padding: 2px;
          box-sizing: border-box;
          transition: background 150ms ease;
          flex-shrink: 0;
        }
        .rx-art-switch.is-on {
          background: #84cc16;
        }
        .rx-art-switch-thumb {
          width: 13px;
          height: 13px;
          border-radius: 999px;
          background: #ffffff;
          transform: translateX(0);
          transition: transform 150ms cubic-bezier(.16,1,.3,1);
        }
        .rx-art-switch.is-on .rx-art-switch-thumb {
          background: #0a0a0c;
          transform: translateX(13px);
        }
        .rx-art-chevron {
          display: inline-flex;
          align-items: center;
          justify-content: center;
          color: rgba(255, 255, 255, 0.55);
          margin-left: 6px;
        }
        .rx-art-swipe-subpanel {
          position: relative;
          width: 100%;
          min-height: 120px;
          display: flex;
          flex-direction: column;
          padding: 4px 0 8px 0;
          box-sizing: border-box;
        }
        .rx-art-swipe-header {
          display: flex;
          align-items: center;
          gap: 8px;
          padding: 8px 12px;
          font-size: 13px;
          font-weight: 600;
          color: #ffffff;
          border-bottom: 1px solid rgba(255, 255, 255, 0.12);
          cursor: pointer;
        }
        .rx-art-swipe-opt {
          display: flex;
          align-items: center;
          justify-content: space-between;
          padding: 10px 14px;
          font-size: 12.5px;
          color: rgba(255, 255, 255, 0.85);
          cursor: pointer;
        }
        .rx-art-swipe-opt.is-selected {
          color: #84cc16;
          font-weight: 600;
        }

        /* Portrait / Normal top-right row: dynamically matched to native top-right settings gear */
        .reanimex-top-bar {
          --rex-size: 30px;
          --rex-icon: 16px;
          --rex-top: 10px;
          --rex-right: 48px;
          --rex-bg: rgba(6, 8, 12, 0.58);
          --rex-blur: blur(12px);
          position: absolute !important;
          top: var(--rex-top) !important;
          right: var(--rex-right) !important;
          z-index: 150 !important;
          display: flex !important;
          align-items: center !important;
          gap: 6px !important;
          opacity: 0;
          pointer-events: none;
          transition: opacity 180ms ease;
        }
        .art-video-player.art-control-show:not(.reanimex-silent-hide):not(.reanimex-in-pip) .reanimex-top-bar,
        .art-video-player.art-hover:not(.reanimex-silent-hide):not(.reanimex-in-pip) .reanimex-top-bar {
          opacity: 1 !important;
          pointer-events: auto !important;
        }
        .reanimex-top-btn {
          width: var(--rex-size) !important;
          height: var(--rex-size) !important;
          border-radius: 9999px !important;
          display: inline-flex !important;
          align-items: center !important;
          justify-content: center !important;
          background: var(--rex-bg) !important;
          -webkit-backdrop-filter: var(--rex-blur) !important;
          backdrop-filter: var(--rex-blur) !important;
          border: none !important;
          box-shadow: none !important;
          color: #ffffff !important;
          cursor: pointer !important;
          padding: 0 !important;
          margin: 0 !important;
          outline: none !important;
          -webkit-tap-highlight-color: transparent !important;
          transition: transform 110ms ease, opacity 140ms ease !important;
        }
        .reanimex-top-btn.is-off {
          color: rgba(255, 255, 255, 0.36) !important;
        }
        .reanimex-top-btn:active {
          transform: scale(0.9) !important;
        }
        .reanimex-top-btn svg {
          display: block !important;
          width: var(--rex-icon) !important;
          height: var(--rex-icon) !important;
        }

        /* Fullscreen top-right row: crisp floating white icons with NO pill/circle background */
        .art-video-player.reanimex-is-fullscreen .reanimex-top-bar,
        .art-video-player.art-fullscreen .reanimex-top-bar,
        .art-video-player.art-fullscreen-web .reanimex-top-bar {
          top: 12px !important;
          right: 14px !important;
          gap: 8px !important;
        }
        .art-video-player.reanimex-is-fullscreen .reanimex-top-btn,
        .art-video-player.art-fullscreen .reanimex-top-btn,
        .art-video-player.art-fullscreen-web .reanimex-top-btn {
          width: 34px !important;
          height: 34px !important;
          border-radius: 6px !important;
          background: transparent !important;
          -webkit-backdrop-filter: none !important;
          backdrop-filter: none !important;
          border: none !important;
          box-shadow: none !important;
          filter: drop-shadow(0 1px 3px rgba(0, 0, 0, 0.85)) !important;
        }
        .art-video-player.reanimex-is-fullscreen .reanimex-top-btn svg,
        .art-video-player.art-fullscreen .reanimex-top-btn svg,
        .art-video-player.art-fullscreen-web .reanimex-top-btn svg {
          width: 20px !important;
          height: 20px !important;
        }

        /* Text-only Speed HUD (zero background pill or border) */
        #reanimex-speed-hud {
          position: fixed;
          top: 20px;
          left: 50%;
          transform: translateX(-50%);
          z-index: 2147483647;
          color: #ffffff;
          font-family: inherit;
          font-weight: 600;
          font-size: 13px;
          line-height: 1;
          letter-spacing: 0.02em;
          text-shadow: 0 1px 6px rgba(0, 0, 0, 0.9), 0 0 3px rgba(0, 0, 0, 0.95);
          pointer-events: none;
          opacity: 0;
          transition: opacity 100ms ease;
          white-space: nowrap;
        }

        .art-setting-item[data-reanimex-item="1"] .art-setting-item-right-tooltip.is-on {
          color: #84cc16 !important;
          font-weight: 700 !important;
        }
        .art-setting-item[data-reanimex-item="1"] .art-setting-item-right-tooltip.is-off {
          color: #9ca3af !important;
        }
        .reanimex-gear-divider {
          height: 1px;
          margin: 4px 10px;
          background: rgba(255, 255, 255, 0.12);
        }

        /* Compact, player-matched Drag-and-Drop Popup (drag ONLY via right-side handle) */
        .reanimex-dnd-backdrop {
          position: fixed !important;
          inset: 0 !important;
          z-index: 2147483645 !important;
          background: rgba(0, 0, 0, 0.45) !important;
          display: flex !important;
          align-items: center !important;
          justify-content: center !important;
          padding: 10px !important;
        }
        .reanimex-dnd-modal {
          width: min(252px, 84vw) !important;
          max-height: 90% !important;
          overflow-y: auto !important;
          -webkit-overflow-scrolling: touch !important;
          background: rgba(18, 20, 26, 0.92) !important;
          
          
          border: 1px solid rgba(255, 255, 255, 0.12) !important;
          border-radius: 10px !important;
          padding: 8px !important;
          box-shadow: 0 12px 32px rgba(0, 0, 0, 0.65) !important;
          color: #f3f4f6 !important;
          font-family: system-ui, -apple-system, sans-serif !important;
          user-select: none !important;
          -webkit-user-select: none !important;
        }
        .reanimex-dnd-head {
          display: flex !important;
          align-items: center !important;
          justify-content: space-between !important;
          margin-bottom: 6px !important;
          padding: 0 2px !important;
        }
        .reanimex-dnd-title {
          font: 700 12px/1.2 system-ui, -apple-system, sans-serif !important;
          color: #f9fafb !important;
        }
        .reanimex-dnd-done {
          background: rgba(255, 255, 255, 0.1) !important;
          border: none !important;
          color: #a3e635 !important;
          border-radius: 6px !important;
          padding: 3px 9px !important;
          font: 700 11px/1.2 system-ui, -apple-system, sans-serif !important;
          cursor: pointer !important;
        }
        .reanimex-dnd-list {
          display: flex !important;
          flex-direction: column !important;
          gap: 4px !important;
        }
        .reanimex-dnd-row {
          display: flex !important;
          align-items: center !important;
          justify-content: space-between !important;
          gap: 6px !important;
          padding: 5px 6px 5px 8px !important;
          border-radius: 7px !important;
          background: rgba(255, 255, 255, 0.05) !important;
          border: 1px solid rgba(255, 255, 255, 0.06) !important;
          transition: background 110ms ease, border-color 110ms ease !important;
        }
        .reanimex-dnd-row.is-dragging {
          background: rgba(132, 204, 22, 0.16) !important;
          border-color: rgba(132, 204, 22, 0.6) !important;
        }
        .reanimex-dnd-left {
          display: flex !important;
          align-items: center !important;
          gap: 7px !important;
          min-width: 0 !important;
          flex: 1 !important;
        }
        .reanimex-dnd-icon {
          color: #e5e7eb !important;
          display: inline-flex !important;
          align-items: center !important;
          flex-shrink: 0 !important;
        }
        .reanimex-dnd-label {
          font: 500 11.5px/1.2 system-ui, -apple-system, sans-serif !important;
          color: #f3f4f6 !important;
          white-space: nowrap !important;
          overflow: hidden !important;
          text-overflow: ellipsis !important;
        }
        .reanimex-dnd-right {
          display: flex !important;
          align-items: center !important;
          gap: 4px !important;
          flex-shrink: 0 !important;
        }
        .reanimex-dnd-toggle {
          border-radius: 999px !important;
          padding: 2px 7px !important;
          font: 700 10px/1.2 system-ui, -apple-system, sans-serif !important;
          border: none !important;
          background: rgba(255, 255, 255, 0.08) !important;
          color: #9ca3af !important;
          cursor: pointer !important;
        }
        .reanimex-dnd-toggle.is-on {
          background: rgba(132, 204, 22, 0.18) !important;
          color: #a3e635 !important;
        }
        .reanimex-dnd-handle {
          color: #9ca3af !important;
          display: inline-flex !important;
          align-items: center !important;
          justify-content: center !important;
          padding: 4px 5px !important;
          cursor: grab !important;
          touch-action: none !important;
        }
        .reanimex-dnd-divider {
          display: flex !important;
          align-items: center !important;
          gap: 6px !important;
          margin: 2px 0 !important;
          pointer-events: none !important;
        }
        .reanimex-dnd-divider::before,
        .reanimex-dnd-divider::after {
          content: '' !important;
          flex: 1 !important;
          height: 1px !important;
          background: rgba(255, 255, 255, 0.18) !important;
        }
        .reanimex-dnd-divider span {
          font: 700 8.5px/1 system-ui, -apple-system, sans-serif !important;
          letter-spacing: 0.05em !important;
          text-transform: uppercase !important;
          color: #a3e635 !important;
          white-space: nowrap !important;
        }
      `;
      (document.head || document.documentElement).appendChild(st);
    }

    // Dynamically measure the site's actual native top-right settings button and clone its exact size!
    const syncNativeGearMetrics = (p, topBar) => {
      if (!p || !topBar || isFullscreenActive(p)) return;
      try {
        const pRect = p.getBoundingClientRect();
        if (pRect.width < 100 || pRect.height < 80) return;

        // Read exact outer circle size/top/bg strictly from .art-control-setting, while scanning ALL top-right controls for leftmost edge
        const gearEl = p.querySelector('.art-control-setting');
        let nativeBtn = gearEl;
        let leftmostLeft = Infinity;
        const candidates = p.querySelectorAll('.art-control-setting, .art-control, [class*="download"], button, a');
        for (const el of candidates) {
          if (el.closest('.reanimex-top-bar') || el.closest('.art-progress') || el.closest('.art-control-progress')) continue;
          const r = el.getBoundingClientRect();
          if (r.width >= 20 && r.width <= 48 && r.height >= 20 && r.height <= 48 && Math.abs(r.width - r.height) <= 6) {
            const fromTop = r.top - pRect.top;
            const fromRight = pRect.right - r.right;
            if (fromTop >= 0 && fromTop <= 48 && fromRight >= 0 && fromRight <= 160) {
              if (!nativeBtn && fromRight <= 44) nativeBtn = el;
              if (r.left < leftmostLeft) leftmostLeft = r.left;
            }
          }
        }
        if (nativeBtn) {
          const nr = nativeBtn.getBoundingClientRect();
          if (nr.width >= 24 && nr.height >= 24) {
            const cs = getComputedStyle(nativeBtn);
            const innerCircle = nativeBtn.querySelector('button, div, span');
            const ics = innerCircle ? getComputedStyle(innerCircle) : null;
            const sz = Math.max(28, Math.min(38, Math.round(nr.width)));
            const topOff = Math.round(nr.top - pRect.top);
            const anchorLeft = Number.isFinite(leftmostLeft) ? leftmostLeft : nr.left;
            const rightOff = Math.round((pRect.right - anchorLeft) + 8);
            const iconSz = Math.max(14, Math.min(18, Math.round(sz * 0.54)));
            topBar.style.setProperty('--rex-size', `${sz}px`);
            topBar.style.setProperty('--rex-icon', `${iconSz}px`);
            topBar.style.setProperty('--rex-top', `${Math.max(4, topOff)}px`);
            topBar.style.setProperty('--rex-right', `${Math.max(40, rightOff)}px`);
            const pickBg = (styleObj) => {
              const bg = styleObj && styleObj.backgroundColor;
              return (bg && bg !== 'rgba(0, 0, 0, 0)' && bg !== 'transparent') ? bg : '';
            };
            const pickBlur = (styleObj) => {
              const bf = styleObj && (styleObj.backdropFilter || styleObj.webkitBackdropFilter);
              return (bf && bf !== 'none') ? bf : '';
            };
            const matchedBg = pickBg(cs) || pickBg(ics);
            if (matchedBg) topBar.style.setProperty('--rex-bg', matchedBg);
            const matchedBlur = pickBlur(cs) || pickBlur(ics);
            if (matchedBlur) topBar.style.setProperty('--rex-blur', matchedBlur);
          }
        }
      } catch (_) {}
    };

    // Text-only Speed HUD
    let speedHudEl = null;
    let speedHudTimer = null;
    const getOverlayHost = () =>
      document.fullscreenElement ||
      document.webkitFullscreenElement ||
      document.querySelector('.art-video-player') ||
      document.body;

    const showSpeedText = (text, autoHideMs) => {
      if (!speedHudEl || !speedHudEl.isConnected) {
        speedHudEl = document.createElement('div');
        speedHudEl.id = 'reanimex-speed-hud';
      }
      const host = getOverlayHost();
      if (speedHudEl.parentElement !== host) {
        try { host.appendChild(speedHudEl); } catch (_) {}
      }
      speedHudEl.textContent = text;
      speedHudEl.style.opacity = '1';
      if (speedHudTimer) clearTimeout(speedHudTimer);
      if (autoHideMs > 0) {
        speedHudTimer = setTimeout(() => {
          if (speedHudEl) speedHudEl.style.opacity = '0';
        }, autoHideMs);
      }
    };

    const hideSpeedText = () => {
      if (speedHudTimer) clearTimeout(speedHudTimer);
      if (speedHudEl) speedHudEl.style.opacity = '0';
    };

    // Screen Lock Shield
    let screenLocked = false;
    let lockShieldEl = null;
    let unlockHintTimer = null;

    const setScreenLocked = (locked) => {
      screenLocked = locked;
      const host = getOverlayHost();
      if (!lockShieldEl) {
        lockShieldEl = document.createElement('div');
        lockShieldEl.id = 'reanimex-lock-shield';
        lockShieldEl.style.cssText = 'position:fixed;inset:0;z-index:2147483644;background:transparent;display:none;align-items:flex-start;justify-content:flex-start;padding:10px;';

        const unlockBtn = document.createElement('button');
        unlockBtn.type = 'button';
        unlockBtn.id = 'reanimex-unlock-pill';
        unlockBtn.title = 'Unlock Screen';
        unlockBtn.setAttribute('aria-label', 'Unlock Screen');
        unlockBtn.style.cssText = 'display:inline-flex;align-items:center;justify-content:center;width:32px;height:32px;padding:0;border-radius:9999px;background:rgba(0,0,0,0.52);border:1px solid rgba(132,204,22,0.75);color:#a3e635;opacity:0;transition:opacity 160ms ease;cursor:pointer;';
        unlockBtn.innerHTML = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect width="16" height="11" x="4" y="11" rx="2" ry="2"/><path d="M8 11V7a4 4 0 0 1 7.9-1"/></svg>';
        unlockBtn.addEventListener('click', (ev) => {
          ev.preventDefault();
          ev.stopPropagation();
          if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
          setScreenLocked(false);
        }, true);
        lockShieldEl.appendChild(unlockBtn);

        const blockAll = (ev) => {
          if (ev.target && ev.target.closest && ev.target.closest('#reanimex-unlock-pill')) return;
          ev.preventDefault();
          ev.stopPropagation();
          if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
          unlockBtn.style.opacity = '1';
          if (unlockHintTimer) clearTimeout(unlockHintTimer);
          unlockHintTimer = setTimeout(() => { unlockBtn.style.opacity = '0'; }, 2400);
        };
        ['touchstart', 'touchmove', 'touchend', 'pointerdown', 'pointerup', 'click'].forEach((evt) => {
          lockShieldEl.addEventListener(evt, blockAll, { capture: true, passive: false });
        });
      }
      if (lockShieldEl.parentElement !== host) {
        try { host.appendChild(lockShieldEl); } catch (_) {}
      }
      lockShieldEl.style.display = screenLocked ? 'flex' : 'none';
    };

    const toggleFeature = (itemId, p) => {
      const item = getItem(itemId);
      if (!item) return;
      if (item.id === 'screenLock') {
        if (p) p.classList.remove('art-setting-show');
        setScreenLocked(true);
        return;
      }
      item.enabled = !item.enabled;
      saveLayout();
      if (item.id === 'autoPip') {
        try { window.top.postMessage({ type: 'REANIMEX_SET_AUTO_PIP', enabled: Boolean(item.enabled) }, '*'); } catch (_) {}
      }
      if (item.id === 'silentTapPause' && !item.enabled && p) {
        p.classList.remove('reanimex-silent-hide');
      }
      renderPlayerUi();
    };

    // Compact Drag-and-Drop Customize Modal (Right-Side Handle Only!)
    let dndBackdrop = null;
    let dndCleanupDrag = null;

    const closeDndPopup = () => {
      if (dndCleanupDrag) {
        try { dndCleanupDrag(); } catch (_) {}
        dndCleanupDrag = null;
      }
      if (dndBackdrop && dndBackdrop.parentElement) dndBackdrop.remove();
      dndBackdrop = null;
    };

    const commitDndDomOrder = (listEl) => {
      const divider = listEl.querySelector('.reanimex-dnd-divider');
      const children = Array.from(listEl.children);
      const divIdx = children.indexOf(divider);
      const nextLayout = [];
      children.forEach((el, idx) => {
        const id = el.getAttribute('data-item-id');
        if (!id) return;
        const orig = getItem(id);
        if (!orig) return;
        orig.place = idx < divIdx ? 'topbar' : 'menu';
        nextLayout.push(orig);
      });
      if (nextLayout.length === layout.length) {
        layout = nextLayout;
        saveLayout();
        renderPlayerUi();
      }
    };

    const openDndPopup = () => {
      closeDndPopup();
      const p = document.querySelector('.art-video-player');
      if (p) p.classList.remove('art-setting-show', 'reanimex-silent-hide');

      const host = getOverlayHost();
      dndBackdrop = document.createElement('div');
      dndBackdrop.className = 'reanimex-dnd-backdrop';

      const modal = document.createElement('div');
      modal.className = 'reanimex-dnd-modal';
      modal.innerHTML =
        `<div class="reanimex-dnd-head">` +
          `<div class="reanimex-dnd-title">Player Controls</div>` +
          `<button type="button" class="reanimex-dnd-done">Done</button>` +
        `</div>` +
        `<div class="reanimex-dnd-list"></div>`;

      const listEl = modal.querySelector('.reanimex-dnd-list');
      const doneBtn = modal.querySelector('.reanimex-dnd-done');

      const buildRow = (item) => {
        const row = document.createElement('div');
        row.className = 'reanimex-dnd-row';
        row.setAttribute('data-item-id', item.id);
        const toggleHtml = item.id === 'screenLock'
          ? ''
          : `<button type="button" class="reanimex-dnd-toggle ${item.enabled ? 'is-on' : ''}" data-toggle-id="${item.id}">${item.enabled ? 'On' : 'Off'}</button>`;
        row.innerHTML =
          `<div class="reanimex-dnd-left">` +
            `<span class="reanimex-dnd-icon">${SVGS[item.id] || ''}</span>` +
            `<span class="reanimex-dnd-label">${item.label}</span>` +
          `</div>` +
          `<div class="reanimex-dnd-right">` +
            toggleHtml +
            `<span class="reanimex-dnd-handle" data-drag-handle="1" title="Drag to move">${SVGS.grip}</span>` +
          `</div>`;
        return row;
      };

      const divider = document.createElement('div');
      divider.className = 'reanimex-dnd-divider';
      divider.innerHTML = '<span>Above: Player · Below: Settings</span>';

      layout.filter((x) => x.place === 'topbar').forEach((item) => listEl.appendChild(buildRow(item)));
      listEl.appendChild(divider);
      layout.filter((x) => x.place !== 'topbar').forEach((item) => listEl.appendChild(buildRow(item)));

      // Drag ONLY when holding the right-side handle — touching elsewhere scrolls freely!
      let dragRow = null;
      const onDragMove = (ev) => {
        if (!dragRow) return;
        ev.preventDefault();
        const clientY = ev.touches && ev.touches[0] ? ev.touches[0].clientY : ev.clientY;
        const siblings = Array.from(listEl.children).filter((el) => el !== dragRow);
        let inserted = false;
        for (const sib of siblings) {
          const r = sib.getBoundingClientRect();
          if (clientY < r.top + r.height / 2) {
            listEl.insertBefore(dragRow, sib);
            inserted = true;
            break;
          }
        }
        if (!inserted) listEl.appendChild(dragRow);
      };

      const detachDragListeners = () => {
        window.removeEventListener('pointermove', onDragMove, true);
        window.removeEventListener('pointerup', onDragEnd, true);
        window.removeEventListener('pointercancel', onDragEnd, true);
        window.removeEventListener('touchmove', onDragMove, true);
        window.removeEventListener('touchend', onDragEnd, true);
        window.removeEventListener('touchcancel', onDragEnd, true);
      };
      dndCleanupDrag = () => {
        if (dragRow) dragRow.classList.remove('is-dragging');
        dragRow = null;
        detachDragListeners();
      };

      const onDragEnd = () => {
        if (!dragRow) return;
        dragRow.classList.remove('is-dragging');
        dragRow = null;
        detachDragListeners();
        commitDndDomOrder(listEl);
      };

      const onDragStart = (ev) => {
        if (dragRow) return;
        if (ev.type === 'pointerdown' && ev.pointerType === 'touch') return;
        const handle = ev.target && ev.target.closest ? ev.target.closest('[data-drag-handle="1"]') : null;
        if (!handle) return; // Only drag from the right-side handle!
        const row = handle.closest('.reanimex-dnd-row');
        if (!row) return;
        ev.preventDefault();
        ev.stopPropagation();
        dragRow = row;
        dragRow.classList.add('is-dragging');
        window.addEventListener('pointermove', onDragMove, { capture: true, passive: false });
        window.addEventListener('pointerup', onDragEnd, { capture: true, passive: true });
        window.addEventListener('pointercancel', onDragEnd, { capture: true, passive: true });
        window.addEventListener('touchmove', onDragMove, { capture: true, passive: false });
        window.addEventListener('touchend', onDragEnd, { capture: true, passive: true });
        window.addEventListener('touchcancel', onDragEnd, { capture: true, passive: true });
      };

      listEl.addEventListener('pointerdown', onDragStart, { passive: false });
      listEl.addEventListener('touchstart', onDragStart, { passive: false });

      listEl.addEventListener('click', (ev) => {
        const tBtn = ev.target && ev.target.closest ? ev.target.closest('[data-toggle-id]') : null;
        if (!tBtn) return;
        ev.preventDefault();
        ev.stopPropagation();
        const id = tBtn.getAttribute('data-toggle-id');
        toggleFeature(id, p);
        const item = getItem(id);
        if (item) {
          tBtn.textContent = item.enabled ? 'On' : 'Off';
          tBtn.classList.toggle('is-on', item.enabled);
        }
      });

      doneBtn.addEventListener('click', (ev) => {
        ev.preventDefault();
        ev.stopPropagation();
        closeDndPopup();
      });
      dndBackdrop.addEventListener('click', (ev) => {
        if (ev.target === dndBackdrop) {
          ev.preventDefault();
          ev.stopPropagation();
          closeDndPopup();
        }
      });

      dndBackdrop.appendChild(modal);
      host.appendChild(dndBackdrop);
    };

    // Render Top-Right Bar (Pencil on the LEFT end!) + ArtPlayer Gear Menu Items
    const renderPlayerUi = () => {
      const p = document.querySelector('.art-video-player');
      if (!p) return;

      p.classList.toggle('reanimex-is-fullscreen', isFullscreenActive(p));

      let topBar = p.querySelector('.reanimex-top-bar');
      if (!topBar) {
        topBar = document.createElement('div');
        topBar.className = 'reanimex-top-bar';
        // Re-sync native gear & download icon metrics cleanly once HUD becomes visible (never on pointerdown!)
        try {
          const hudObs = new MutationObserver(() => {
            if (p.classList.contains('art-control-show')) {
              syncNativeGearMetrics(p, topBar);
            }
          });
          hudObs.observe(p, { attributes: true, attributeFilter: ['class'] });
        } catch (_) {}
        ['touchstart', 'pointerdown'].forEach((evt) => {
          topBar.addEventListener(evt, (ev) => {
            const btn = ev.target && ev.target.closest ? ev.target.closest('.reanimex-top-btn') : null;
            if (!btn) return;
            ev.stopPropagation();
            if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
          }, { capture: true, passive: true });
        });
        topBar.addEventListener('click', (ev) => {
          const btn = ev.target && ev.target.closest ? ev.target.closest('.reanimex-top-btn') : null;
          if (!btn) return;
          ev.preventDefault();
          ev.stopPropagation();
          if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
          if (btn.getAttribute('data-reanimex-edit') === '1') {
            openDndPopup();
            return;
          }
          const itemId = btn.getAttribute('data-item-id');
          if (itemId) toggleFeature(itemId, p);
        }, true);
        p.appendChild(topBar);
      }

      syncNativeGearMetrics(p, topBar);
      topBar.innerHTML = '';

      // Pencil icon on the LEFT end of the top row!
      const editBtn = document.createElement('button');
      editBtn.type = 'button';
      editBtn.setAttribute('data-reanimex-edit', '1');
      editBtn.className = 'reanimex-top-btn';
      editBtn.title = 'Customize Player Controls';
      editBtn.setAttribute('aria-label', 'Customize Player Controls');
      editBtn.innerHTML = SVGS.pencil;
      topBar.appendChild(editBtn);

      layout.filter((x) => x.place === 'topbar').forEach((item) => {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.setAttribute('data-item-id', item.id);
        btn.className = 'reanimex-top-btn' + (item.id !== 'screenLock' && !item.enabled ? ' is-off' : '');
        btn.title = item.label;
        btn.setAttribute('aria-label', item.label);
        btn.innerHTML = SVGS[item.id] || '';
        topBar.appendChild(btn);
      });

      // ArtPlayer Gear Menu Items (items below the divider line)
      const mainPanel = p.querySelector('.art-settings > .art-setting-panel:first-child');
      if (mainPanel) {
        mainPanel.querySelectorAll('[data-reanimex-item="1"], .reanimex-gear-divider').forEach((el) => el.remove());
        const menuItems = layout.filter((x) => x.place !== 'topbar');
        if (menuItems.length) {
          const divider = document.createElement('div');
          divider.className = 'reanimex-gear-divider';
          mainPanel.appendChild(divider);

          const getSwipeHudStyle = () => {
            try {
              const s = window.__REANIMEX_SWIPE_HUD_STYLE__ || localStorage.getItem('reanimex_swipe_hud_style') || 'vertical';
              return s === 'horizontal' ? 'horizontal' : 'vertical';
            } catch (_) {
              return 'vertical';
            }
          };
          const setSwipeHudStyle = (nextStyle) => {
            const normalized = nextStyle === 'horizontal' ? 'horizontal' : 'vertical';
            window.__REANIMEX_SWIPE_HUD_STYLE__ = normalized;
            try { localStorage.setItem('reanimex_swipe_hud_style', normalized); } catch (_) {}
            try { window.top.postMessage({ type: 'REANIMEX_SWIPE_SET_HUD_STYLE', style: normalized }, '*'); } catch (_) {}
          };
          const openSwipeSubpanel = () => {
            const settingsBox = p.querySelector('.art-settings');
            if (!settingsBox) return;
            const existing = settingsBox.querySelector('.rx-art-swipe-subpanel');
            if (existing) existing.remove();
            const savedScrollTop = settingsBox.scrollTop || 0;
            const nativePanels = Array.from(settingsBox.querySelectorAll(':scope > .art-setting-panel'));
            const prevDisplays = nativePanels.map((el) => el.style.display);
            nativePanels.forEach((el) => { el.style.display = 'none'; });
            settingsBox.scrollTop = 0;

            const closeSubpanel = () => {
              sub.remove();
              nativePanels.forEach((el, idx) => { el.style.display = prevDisplays[idx] || ''; });
              settingsBox.scrollTop = savedScrollTop;
            };

            const sub = document.createElement('div');
            sub.className = 'rx-art-swipe-subpanel';
            const cur = getSwipeHudStyle();
            const checkSvg = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="#84cc16" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>';
            const backSvg = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="15 18 9 12 15 6"/></svg>';
            sub.innerHTML =
              `<div class="rx-art-swipe-header">${backSvg}<span>Swipe Gestures</span></div>` +
              `<div class="rx-art-swipe-opt ${cur === 'vertical' ? 'is-selected' : ''}" data-style="vertical"><span>Vertical Bar (Side Edges)</span><span>${cur === 'vertical' ? checkSvg : ''}</span></div>` +
              `<div class="rx-art-swipe-opt ${cur === 'horizontal' ? 'is-selected' : ''}" data-style="horizontal"><span>Horizontal Bar (Top Center)</span><span>${cur === 'horizontal' ? checkSvg : ''}</span></div>`;
            sub.querySelector('.rx-art-swipe-header').addEventListener('click', (ev) => {
              ev.preventDefault(); ev.stopPropagation();
              closeSubpanel();
            }, true);
            sub.querySelectorAll('.rx-art-swipe-opt').forEach((opt) => {
              opt.addEventListener('click', (ev) => {
                ev.preventDefault(); ev.stopPropagation();
                const st = opt.getAttribute('data-style') || 'vertical';
                setSwipeHudStyle(st);
                closeSubpanel();
              }, true);
            });
            settingsBox.appendChild(sub);
          };

          menuItems.forEach((item) => {
            const row = document.createElement('div');
            row.className = 'art-setting-item';
            row.setAttribute('data-reanimex-item', '1');
            row.style.height = '35px';
            if (item.id === 'swipeGestures') {
              const chevSvg = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="9 18 15 12 9 6"/></svg>';
              row.innerHTML =
                `<div class="art-setting-item-left">` +
                  `<div class="art-setting-item-left-icon">${SVGS[item.id] || ''}</div>` +
                  `<div class="art-setting-item-left-text">${item.label}</div>` +
                `</div>` +
                `<div class="art-setting-item-right" style="display:flex;align-items:center;">` +
                  `<div class="rx-art-switch ${item.enabled ? 'is-on' : ''}"><div class="rx-art-switch-thumb"></div></div>` +
                  `<div class="rx-art-chevron">${chevSvg}</div>` +
                `</div>`;
              const sw = row.querySelector('.rx-art-switch');
              if (sw) {
                sw.addEventListener('click', (ev) => {
                  ev.preventDefault();
                  ev.stopPropagation();
                  if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
                  toggleFeature(item.id, p);
                }, true);
              }
              row.addEventListener('click', (ev) => {
                ev.preventDefault();
                ev.stopPropagation();
                if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
                openSwipeSubpanel();
              }, true);
            } else {
              row.innerHTML =
                `<div class="art-setting-item-left">` +
                  `<div class="art-setting-item-left-icon">${SVGS[item.id] || ''}</div>` +
                  `<div class="art-setting-item-left-text">${item.label}</div>` +
                `</div>` +
                `<div class="art-setting-item-right">` +
                  `<div class="art-setting-item-right-tooltip ${item.enabled ? 'is-on' : 'is-off'}">${item.id === 'screenLock' ? 'Lock' : (item.enabled ? 'On' : 'Off')}</div>` +
                `</div>`;
              row.addEventListener('click', (ev) => {
                ev.preventDefault();
                ev.stopPropagation();
                if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
                toggleFeature(item.id, p);
              }, true);
            }
            mainPanel.appendChild(row);
          });

          if (!mainPanel.__rxBottomPinObs) {
            let pinning = false;
            const obs = new MutationObserver(() => {
              if (pinning) return;
              const divEl = mainPanel.querySelector(':scope > .reanimex-gear-divider');
              const customEls = Array.from(mainPanel.querySelectorAll(':scope > [data-reanimex-item="1"]'));
              if (!divEl || !customEls.length) return;
              const lastCustom = customEls[customEls.length - 1];
              if (mainPanel.lastElementChild !== lastCustom) {
                pinning = true;
                try {
                  mainPanel.appendChild(divEl);
                  customEls.forEach((el) => mainPanel.appendChild(el));
                } finally {
                  pinning = false;
                }
              }
            });
            obs.observe(mainPanel, { childList: true });
            mainPanel.__rxBottomPinObs = obs;
          }
        }
      }
    };

    renderPlayerUi();
    setTimeout(() => {
      const p = document.querySelector('.art-video-player');
      const tb = p && p.querySelector('.reanimex-top-bar');
      if (p && tb) syncNativeGearMetrics(p, tb);
    }, 800);

    const onFullscreenSync = () => {
      const p = document.querySelector('.art-video-player');
      if (!isFullscreenActive(p) && screenLocked) setScreenLocked(false);
      renderPlayerUi();
    };
    document.addEventListener('fullscreenchange', onFullscreenSync);
    document.addEventListener('webkitfullscreenchange', onFullscreenSync);

    let resizeSyncTimer = null;
    window.addEventListener('resize', () => {
      if (resizeSyncTimer) clearTimeout(resizeSyncTimer);
      resizeSyncTimer = setTimeout(() => {
        const p = document.querySelector('.art-video-player');
        const tb = p && p.querySelector('.reanimex-top-bar');
        if (p && tb && !isFullscreenActive(p)) syncNativeGearMetrics(p, tb);
      }, 150);
    }, { passive: true });

    const fsClassObs = new MutationObserver(() => {
      const p = document.querySelector('.art-video-player');
      if (!p) return;
      const fs = isFullscreenActive(p);
      if (p.classList.contains('reanimex-is-fullscreen') !== fs) {
        p.classList.toggle('reanimex-is-fullscreen', fs);
        if (!fs) {
          const tb = p.querySelector('.reanimex-top-bar');
          if (tb) syncNativeGearMetrics(p, tb);
        }
      }
    });
    fsClassObs.observe(player, { attributes: true, attributeFilter: ['class'] });

    // =========================================================================
    // 4. SURFACE-SCOPED GESTURE ENGINE (Bound ONLY to .art-video & .art-mask —
    //    NEVER touches .art-bottom, .art-progress, or ArtPlayer's native controls!)
    // =========================================================================
    const HOLD_DELAY_MS = 260;
    const DOUBLE_TAP_MS = 230;
    const SEEK_SECONDS = 10;
    const SLIDE_STEP_PX = 28;

    let holdTimer = null;
    let singleTapTimer = null;
    let activeVideo = null;
    let activePlayer = null;
    let activeRect = null;
    let savedRate = 1.0;
    let currentHoldRate = 2.0;
    let isHoldingSpeed = false;
    let pointerMoved = false;
    let startX = 0;
    let startY = 0;
    let holdAnchorX = 0;
    let lastTapTime = 0;
    let lastTapZone = null;
    let blockNativeUntil = 0;
    let swallowingRevealTouch = false;
    let revealSwallowClickUntil = 0;

    const isInBottomControlZone = (p, pt, rect) => {
      // NOTE: On mobile ArtPlayer, .art-bottom spans the entire 391x220 player (y=0)!
      // Always measure .art-progress (the actual scrubber strip) or .art-controls instead.
      const progEl = p.querySelector('.art-progress, .art-control-progress');
      if (progEl) {
        const pr = progEl.getBoundingClientRect();
        if (pr.height > 0 && pr.top > rect.top + 40 && pt.y >= pr.top - 12) return true;
      }
      const ctrlEl = p.querySelector('.art-controls');
      if (ctrlEl) {
        const cr = ctrlEl.getBoundingClientRect();
        if (cr.height > 0 && cr.top > rect.top + 40 && pt.y >= cr.top - 20) return true;
      }
      return pt.y >= rect.bottom - Math.min(58, rect.height * 0.28);
    };

    const getHorizontalZone = (clientX, rect) => {
      const rel = (clientX - rect.left) / Math.max(1, rect.width);
      if (rel < 0.33) return 'left';
      if (rel > 0.67) return 'right';
      return 'center';
    };

    const toggleSilentPause = (p, vid) => {
      if (!vid || !p) return;
      p.classList.add('reanimex-silent-hide');
      if (vid.paused) vid.play().catch(() => {});
      else vid.pause();
    };

    const stopHoldSpeed = () => {
      if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
      if (isHoldingSpeed && activeVideo) {
        try { activeVideo.playbackRate = savedRate || 1.0; } catch (_) {}
        hideSpeedText();
        isHoldingSpeed = false;
        blockNativeUntil = Date.now() + 450;
      }
    };

    const getPoint = (e) => {
      if (e.touches && e.touches.length > 0) return { x: e.touches[0].clientX, y: e.touches[0].clientY };
      if (e.changedTouches && e.changedTouches.length > 0) return { x: e.changedTouches[0].clientX, y: e.changedTouches[0].clientY };
      return { x: e.clientX || 0, y: e.clientY || 0 };
    };

    const handleStart = (e) => {
      if (screenLocked || dndBackdrop) return;
      if (e.type === 'pointerdown' && e.pointerType === 'touch') return;
      if (e.type === 'pointerdown' && e.button !== 0) return;
      if (e.touches && e.touches.length > 1) return;

      const p = document.querySelector('.art-video-player');
      const v = p ? p.querySelector('video') : null;
      if (!p || !v) return;
      if (p.classList.contains('art-setting-show')) return;

      const isNativeCtrl = (t) => Boolean(t && t instanceof Element && t.closest(
        '.art-progress, .art-control-progress, .art-controls, .art-control, ' +
        '.art-settings, .art-setting-panel, .art-setting-item, .art-volume-panel, .skip-button, ' +
        '.art-contextmenus, .art-info, .reanimex-top-bar, .reanimex-top-btn, ' +
        '.reanimex-dnd-backdrop, .reanimex-dnd-modal, #reanimex-lock-shield, button, a, input, select'
      ));
      const onCtrl = isNativeCtrl(e.target);
      const rect = p.getBoundingClientRect();
      const pt = getPoint(e);
      const inBottom = isInBottomControlZone(p, pt, rect);

      if (onCtrl || inBottom) {
        if (p.classList.contains('reanimex-silent-hide')) {
          // 1st tap while UI is hidden: ONLY reveal the UI and swallow this tap so
          // hidden native buttons or the progress bar underneath are never triggered!
          p.classList.remove('reanimex-silent-hide');
          p.classList.add('art-control-show', 'art-hover');
          swallowingRevealTouch = true;
          revealSwallowClickUntil = Date.now() + 450;
          if (e.cancelable) e.preventDefault();
          e.stopPropagation();
          if (e.stopImmediatePropagation) e.stopImmediatePropagation();
          activeVideo = null;
          activePlayer = null;
          return;
        }
        // UI is already visible: let 2nd tap interact natively with zero delay!
        swallowingRevealTouch = false;
        revealSwallowClickUntil = 0;
        activeVideo = null;
        activePlayer = null;
        return;
      }

      if (!isEnabled('silentTapPause') && !isEnabled('hold2x') && !isEnabled('doubleTapSeek') && !isEnabled('swipeGestures')) {
        activeVideo = null;
        activePlayer = null;
        return;
      }

      // Prevent ArtPlayer's built-in long-press 2x timer from starting (and getting stuck on touchend!)
      e.stopPropagation();
      if (e.stopImmediatePropagation) e.stopImmediatePropagation();

      activePlayer = p;
      activeVideo = v;
      activeRect = rect;
      pointerMoved = false;
      startX = pt.x;
      startY = pt.y;
      holdAnchorX = pt.x;
      window.__rxSwipeMode = null;
      window.__rxSwipeAnchorY = pt.y;
      window.__rxSwipeBase = 0.5;
      if (isEnabled('swipeGestures') && isFullscreenActive(p)) {
        try { window.top.postMessage({ type: 'REANIMEX_SWIPE_GET_LEVELS' }, '*'); } catch (_) {}
      }

      if (isEnabled('hold2x') && !v.paused) {
        if (holdTimer) clearTimeout(holdTimer);
        holdTimer = setTimeout(() => {
          if (!activeVideo || activeVideo.paused || pointerMoved || window.__rxSwipeMode) return;
          savedRate = activeVideo.playbackRate || 1.0;
          currentHoldRate = 2.0;
          holdAnchorX = startX;
          try { activeVideo.playbackRate = currentHoldRate; } catch (_) {}
          isHoldingSpeed = true;
          blockNativeUntil = Date.now() + 600;
          showSpeedText('2.0x', 0);
        }, HOLD_DELAY_MS);
      }
    };

    const showSwipeVerticalHud = (p, mode, pct) => {
      if (!p) return;
      let isHoriz = false;
      try {
        const s = window.__REANIMEX_SWIPE_HUD_STYLE__ || localStorage.getItem('reanimex_swipe_hud_style') || 'vertical';
        isHoriz = s === 'horizontal';
      } catch (_) {}
      let hud = p.querySelector('#rx-swipe-hud');
      const curLayout = hud ? hud.getAttribute('data-layout') : '';
      if (!hud || curLayout !== (isHoriz ? 'horizontal' : 'vertical')) {
        if (hud) hud.remove();
        hud = document.createElement('div');
        hud.id = 'rx-swipe-hud';
        hud.setAttribute('data-layout', isHoriz ? 'horizontal' : 'vertical');
        if (isHoriz) {
          hud.style.cssText = 'position:absolute;top:20px;left:50%;transform:translateX(-50%);z-index:99999;pointer-events:none;display:flex;flex-direction:row;align-items:center;gap:10px;padding:9px 14px;border-radius:999px;border:1px solid rgba(255,255,255,0.18);transition:opacity 180ms ease;opacity:0;';
          hud.innerHTML = '<div class="rx-sh-ico" style="display:flex;align-items:center;justify-content:center;"></div>'
            + '<div style="width:116px;height:6px;border-radius:999px;background:rgba(255,255,255,0.18);position:relative;overflow:hidden;display:flex;align-items:center;">'
            + '<div class="rx-sh-fill" style="height:100%;width:50%;border-radius:999px;background:#84cc16;"></div></div>'
            + '<div class="rx-sh-pct" style="color:#fff;min-width:30px;text-align:right;font:700 11.5px/1 Inter,system-ui,sans-serif;font-variant-numeric:tabular-nums;">50%</div>';
        } else {
          hud.style.cssText = 'position:absolute;top:50%;transform:translateY(-50%);z-index:99999;pointer-events:none;display:flex;flex-direction:column;align-items:center;gap:8px;padding:12px 10px;border-radius:18px;border:1px solid rgba(255,255,255,0.18);transition:opacity 180ms ease;opacity:0;';
          hud.innerHTML = '<div class="rx-sh-pct" style="color:#fff;font:700 11px/1 Inter,system-ui,sans-serif;font-variant-numeric:tabular-nums;">50%</div>'
            + '<div style="width:7px;height:112px;border-radius:999px;background:rgba(255,255,255,0.18);position:relative;overflow:hidden;display:flex;align-items:flex-end;">'
            + '<div class="rx-sh-fill" style="width:100%;height:50%;border-radius:999px;background:#84cc16;"></div></div>'
            + '<div class="rx-sh-ico" style="display:flex;align-items:center;justify-content:center;"></div>';
        }
        p.appendChild(hud);
      }
      const isVol = mode === 'volume';
      const blurOff = document.documentElement.classList.contains('rx-blur-off') || window.__REANIMEX_BLUR_UI__ === false;
      if (!isHoriz) {
        hud.style.left = isVol ? 'max(32px, calc(env(safe-area-inset-left, 0px) + 18px))' : 'auto';
        hud.style.right = isVol ? 'auto' : 'max(32px, calc(env(safe-area-inset-right, 0px) + 18px))';
      }
      hud.style.background = blurOff ? 'rgba(0,0,0,0.82)' : 'rgba(10,12,16,0.58)';
      hud.style.backdropFilter = blurOff ? 'none' : 'blur(10px) saturate(125%)';
      hud.style.webkitBackdropFilter = blurOff ? 'none' : 'blur(10px) saturate(125%)';
      const accent = isVol ? '#84cc16' : '#facc15';
      const pctEl = hud.querySelector('.rx-sh-pct');
      const fillEl = hud.querySelector('.rx-sh-fill');
      const icoEl = hud.querySelector('.rx-sh-ico');
      if (pctEl) pctEl.textContent = pct + '%';
      if (fillEl) {
        if (isHoriz) { fillEl.style.width = pct + '%'; fillEl.style.height = '100%'; }
        else { fillEl.style.height = pct + '%'; fillEl.style.width = '100%'; }
        fillEl.style.background = accent;
      }
      if (icoEl) {
        icoEl.innerHTML = isVol
          ? (pct === 0
              ? '<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="' + accent + '" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><line x1="23" y1="9" x2="17" y2="15"/><line x1="17" y1="9" x2="23" y2="15"/></svg>'
              : '<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="' + accent + '" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/></svg>')
          : '<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="' + accent + '" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/></svg>';
      }
      hud.style.opacity = '1';
      if (window.__rxSwipeHudTimer) { clearTimeout(window.__rxSwipeHudTimer); window.__rxSwipeHudTimer = null; }
    };

    const scheduleHideSwipeHud = (p) => {
      if (window.__rxSwipeHudTimer) clearTimeout(window.__rxSwipeHudTimer);
      window.__rxSwipeHudTimer = setTimeout(() => {
        const hud = p && p.querySelector('#rx-swipe-hud');
        if (hud) hud.style.opacity = '0';
      }, 850);
    };

    const handleMove = (e) => {
      if (swallowingRevealTouch) {
        if (e.cancelable) e.preventDefault();
        e.stopPropagation();
        if (e.stopImmediatePropagation) e.stopImmediatePropagation();
        return;
      }
      if (!activeVideo) return;
      if (e.type === 'pointermove' && e.pointerType === 'touch') return;
      const pt = getPoint(e);

      if (isHoldingSpeed) {
        e.preventDefault();
        e.stopPropagation();
        if (e.stopImmediatePropagation) e.stopImmediatePropagation();
        const dx = pt.x - holdAnchorX;
        const steps = Math.round(dx / SLIDE_STEP_PX);
        const nextRate = Math.max(0.5, Math.min(4.0, 2.0 + (steps * 0.25)));
        if (nextRate !== currentHoldRate) {
          currentHoldRate = nextRate;
          try { activeVideo.playbackRate = currentHoldRate; } catch (_) {}
          showSpeedText(`${currentHoldRate.toFixed(2).replace(/\.00$/, '.0')}x`, 0);
        }
        return;
      }

      if (window.__rxSwipeMode) {
        if (e.cancelable) e.preventDefault();
        e.stopPropagation();
        if (e.stopImmediatePropagation) e.stopImmediatePropagation();
        const h = (activeRect && activeRect.height) || window.innerHeight || 360;
        const sweep = Math.max(140, h * 0.58);
        const dy = window.__rxSwipeAnchorY - pt.y;
        const nextVal = Math.max(0, Math.min(1, window.__rxSwipeBase + (dy / sweep)));
        const pct = Math.max(0, Math.min(100, Math.round(nextVal * 100)));
        showSwipeVerticalHud(activePlayer, window.__rxSwipeMode, pct);
        if (window.__rxSwipeMode === 'brightness') {
          window.__reanimexLastBrightness = Math.max(0.01, nextVal);
          try { window.top.postMessage({ type: 'REANIMEX_SWIPE_SET_BRIGHTNESS', value: window.__reanimexLastBrightness }, '*'); } catch (_) {}
        } else {
          window.__reanimexLastVolume = nextVal;
          try { window.top.postMessage({ type: 'REANIMEX_SWIPE_SET_VOLUME', value: nextVal }, '*'); } catch (_) {}
        }
        return;
      }

      const absDx = Math.abs(pt.x - startX);
      const absDy = Math.abs(pt.y - startY);
      const canSwipe = isEnabled('swipeGestures')
        && activePlayer
        && isFullscreenActive(activePlayer)
        && !activePlayer.classList.contains('reanimex-screen-locked')
        && activeRect
        && (startY - activeRect.top) > 36
        && (activeRect.bottom - startY) > 42;

      if (canSwipe && absDy > 16 && absDy > absDx * 1.25) {
        pointerMoved = true;
        if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
        const relX = startX - activeRect.left;
        window.__rxSwipeMode = relX < (activeRect.width * 0.5) ? 'brightness' : 'volume';
        window.__rxSwipeAnchorY = pt.y;
        window.__rxSwipeBase = window.__rxSwipeMode === 'brightness'
          ? (typeof window.__reanimexLastBrightness === 'number' ? window.__reanimexLastBrightness : 0.5)
          : (typeof window.__reanimexLastVolume === 'number' ? window.__reanimexLastVolume : 0.5);
        showSwipeVerticalHud(activePlayer, window.__rxSwipeMode, Math.round(window.__rxSwipeBase * 100));
        if (e.cancelable) e.preventDefault();
        e.stopPropagation();
        if (e.stopImmediatePropagation) e.stopImmediatePropagation();
        return;
      }

      if (absDx > 16 || absDy > 16) {
        pointerMoved = true;
        if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
      }
    };

    const handleEnd = (e) => {
      if (swallowingRevealTouch) {
        swallowingRevealTouch = false;
        if (e.cancelable) e.preventDefault();
        e.stopPropagation();
        if (e.stopImmediatePropagation) e.stopImmediatePropagation();
        return;
      }
      if (!activeVideo) return;
      if (e.type === 'pointerup' && e.pointerType === 'touch') return;

      const p = activePlayer;
      const vid = activeVideo;
      const rect = activeRect;
      const wasHolding = isHoldingSpeed;
      const wasSwiping = Boolean(window.__rxSwipeMode);
      window.__rxSwipeMode = null;
      const pt = getPoint(e);
      stopHoldSpeed();
      activeVideo = null;
      activePlayer = null;

      if (wasSwiping) {
        if (e.cancelable) e.preventDefault();
        e.stopPropagation();
        if (e.stopImmediatePropagation) e.stopImmediatePropagation();
        blockNativeUntil = Date.now() + 350;
        scheduleHideSwipeHud(p);
        return;
      }

      if (wasHolding) {
        e.preventDefault();
        e.stopPropagation();
        if (e.stopImmediatePropagation) e.stopImmediatePropagation();
        blockNativeUntil = Date.now() + 450;
        return;
      }

      if (pointerMoved || !rect) return;

      const now = Date.now();
      const hZone = getHorizontalZone(pt.x || startX, rect);

      if (isEnabled('doubleTapSeek') && hZone !== 'center') {
        if (lastTapZone === hZone && (now - lastTapTime) <= DOUBLE_TAP_MS) {
          if (singleTapTimer) { clearTimeout(singleTapTimer); singleTapTimer = null; }
          lastTapTime = 0;
          lastTapZone = null;
          e.preventDefault();
          e.stopPropagation();
          if (e.stopImmediatePropagation) e.stopImmediatePropagation();
          blockNativeUntil = Date.now() + 450;
          const delta = hZone === 'right' ? SEEK_SECONDS : -SEEK_SECONDS;
          try {
            vid.currentTime = Math.max(0, Math.min(vid.duration || (vid.currentTime + SEEK_SECONDS), vid.currentTime + delta));
          } catch (_) {}
          showSpeedText(delta > 0 ? `+${SEEK_SECONDS}s` : `${delta}s`, 700);
          return;
        }

        lastTapTime = now;
        lastTapZone = hZone;

        if (isEnabled('silentTapPause')) {
          e.preventDefault();
          e.stopPropagation();
          if (e.stopImmediatePropagation) e.stopImmediatePropagation();
          blockNativeUntil = Date.now() + 450;
          if (singleTapTimer) clearTimeout(singleTapTimer);
          singleTapTimer = setTimeout(() => {
            singleTapTimer = null;
            toggleSilentPause(p, vid);
          }, DOUBLE_TAP_MS);
        }
        return;
      }

      if (isEnabled('silentTapPause')) {
        e.preventDefault();
        e.stopPropagation();
        if (e.stopImmediatePropagation) e.stopImmediatePropagation();
        blockNativeUntil = Date.now() + 450;
        toggleSilentPause(p, vid);
      }
    };

    const handleCancel = () => {
      swallowingRevealTouch = false;
      stopHoldSpeed();
      activeVideo = null;
      activePlayer = null;
    };

    // Bind ONLY to the video/mask surfaces — .art-bottom & .art-progress are NEVER intercepted!
    const bindSurface = (el) => {
      if (!el || el.__reanimexBound) return;
      el.__reanimexBound = true;
      el.addEventListener('touchstart', handleStart, { capture: true, passive: false });
      el.addEventListener('touchmove', handleMove, { capture: true, passive: false });
      el.addEventListener('touchend', handleEnd, { capture: true, passive: false });
      el.addEventListener('touchcancel', handleCancel, { capture: true, passive: true });
      el.addEventListener('pointerdown', handleStart, { capture: true, passive: false });
      el.addEventListener('pointermove', handleMove, { capture: true, passive: false });
      el.addEventListener('pointerup', handleEnd, { capture: true, passive: false });
      el.addEventListener('pointercancel', handleCancel, { capture: true, passive: true });
      ['mousedown', 'mouseup', 'click', 'dblclick'].forEach((evt) => {
        el.addEventListener(evt, (e) => {
          if (Date.now() <= revealSwallowClickUntil) {
            e.preventDefault();
            e.stopPropagation();
            if (e.stopImmediatePropagation) e.stopImmediatePropagation();
            return;
          }
          if (evt !== 'click' && evt !== 'dblclick') return;
          const onCtrl = Boolean(e.target && e.target instanceof Element && e.target.closest(
            '.art-progress, .art-control-progress, .art-controls, .art-control, .art-settings, .reanimex-top-bar, .reanimex-dnd-backdrop, button, a, input'
          ));
          if (Date.now() <= blockNativeUntil && !onCtrl) {
            e.preventDefault();
            e.stopPropagation();
            if (e.stopImmediatePropagation) e.stopImmediatePropagation();
          }
        }, true);
      });
    };

    bindSurface(player);
    // Bug #4: Re-prefetch ahead whenever the user seeks to a new position
    const vidEl = player.querySelector('video');
    // Catch native .art-control-pip clicks directly in capture phase too
    player.addEventListener('click', (ev) => {
      const pipBtn = ev.target && ev.target instanceof Element
        ? ev.target.closest('.art-control-pip, [aria-label*="Picture" i], [title*="Picture" i]')
        : null;
      if (pipBtn) {
        ev.preventDefault();
        ev.stopPropagation();
        if (ev.stopImmediatePropagation) ev.stopImmediatePropagation();
        try { window.top.postMessage({ type: 'REANIMEX_REQUEST_PIP' }, '*'); } catch (_) {}
      }
    }, true);

    if (vidEl && !vidEl.__reanimexSeekBound) {
      const reportPipState = () => {
        try {
          const subsVisible = !player.classList.contains('reanimex-subs-hidden');
          window.top.postMessage({ type: 'REANIMEX_PIP_STATE', playing: !vidEl.paused, subsVisible, muted: Boolean(vidEl.muted) }, '*');
        } catch (_) {}
      };
      vidEl.addEventListener('play', reportPipState, { passive: true });
      vidEl.addEventListener('pause', reportPipState, { passive: true });
      vidEl.addEventListener('volumechange', reportPipState, { passive: true });
      vidEl.__reanimexSeekBound = true;
      // Session Buffer already caches the full episode end-to-end; do not re-trigger ON_DEMAND_BUFFER on seek.
    }


    window.addEventListener('blur', handleCancel, { passive: true });
    log('ArtPlayer UI & surface-scoped touch engine initialized');
  };

  const tryMount = () => {
    const p = document.querySelector('.art-video-player');
    if (p) {
      initArtPlayerEnhancements(p);
      return true;
    }
    return false;
  };

  if (!tryMount()) {
    const bootObs = new MutationObserver(() => {
      if (tryMount()) bootObs.disconnect();
    });
    bootObs.observe(document.documentElement, { childList: true, subtree: true });
    setTimeout(() => bootObs.disconnect(), 20000);
  }
})();


// ── Forward live iframe <video> play/pause/position/duration to parent for Discord RPC ──
(function installIframeRpcBridge() {
  if (window === window.top || window.__reanimexIframeRpcInstalled) return;
  window.__reanimexIframeRpcInstalled = true;
  let lastPush = 0;
  function pushVideoState(force) {
    try {
      const now = Date.now();
      if (!force && now - lastPush < 3500) return;
      const v = document.querySelector('video');
      if (!v) return;
      lastPush = now;
      window.parent.postMessage({
        type: 'REANIMEX_RPC_VIDEO_STATE',
        isPlaying: !v.paused && !v.ended,
        positionSec: Number.isFinite(v.currentTime) ? v.currentTime : 0,
        durationSec: Number.isFinite(v.duration) ? v.duration : 0
      }, '*');
    } catch (_) {}
  }
  document.addEventListener('play', () => pushVideoState(true), true);
  document.addEventListener('pause', () => pushVideoState(true), true);
  document.addEventListener('seeked', () => pushVideoState(true), true);
  document.addEventListener('loadedmetadata', () => pushVideoState(true), true);
  setInterval(() => {
    if (document.hidden) return;
    const v = document.querySelector('video');
    if (!v || v.paused || v.ended) return;
    pushVideoState(false);
  }, 4000);
})();
