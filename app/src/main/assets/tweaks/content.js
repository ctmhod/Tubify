"use strict";

// Runs at document_start on YouTube pages: asks the background script to
// (re)inject the tweak CSS into this tab, and mirrors the same CSS in a
// <style> element as a fallback. SPA navigations keep the document, so the
// injected stylesheet survives in-page navigation. Also injects the Tubify
// gear button into the YouTube header, right after the logo.

const DEFAULTS = { shorts: false, suggestions: false, comments: false, home: false, sponsors: true, bgplay: false };

const GEAR_CSS = "";

// Always-on: remove YouTube's "Open App" prompts (button in the top bar,
// watch-metadata app promo, open-app bottom sheets, deep-link anchors).
const OPENAPP_CSS =
  'a[href^="vnd.youtube:"], a[href^="intent:"], a[href^="youtube://"],' +
  "ytm-watch-metadata-app-promo-renderer, ytm-open-app-button-renderer, " +
  '#open-app-button, ' +
  '.ytm-bottom-sheet-overlay-renderer-container:has(' +
  '.ytm-bottom-sheet-overlay-renderer-header[style*="static/open-app"])' +
  " { display: none !important; }" +
  // YouTube logo about 10% larger via transform, so the gear keeps its size.
  "ytm-home-logo svg, ytm-home-logo img, ytm-topbar-logo-renderer svg" +
  " { transform: scale(1.1); transform-origin: left center; margin-right: 8px; }";

const CSS = {
  shorts: [
    'a[href^="/shorts"]',
    'a[href*="youtube.com/shorts"]',
    "ytm-reel-shelf-renderer",
    "ytm-shorts-lockup-view-model",
    "ytm-shorts-lockup-view-model-v2",
    "ytd-reel-shelf-renderer",
    "ytd-reel-video-renderer"
  ].join(", ") + " { display: none !important; }",
  suggestions: [
    "ytm-watch-next-secondary-results-renderer",
    "ytm-related-chip-cloud-renderer",
    'ytm-item-section-renderer[section-identifier="related-items"]',
    'ytm-item-section-renderer[section-identifier="watch-next-feed"]',
    "ytd-watch-next-secondary-results-renderer",
    "#related"
  ].join(", ") + " { display: none !important; }",
  home: [
    ".tubify-home ytm-rich-grid-renderer",
    ".tubify-home ytm-rich-section-renderer",
    ".tubify-home ytm-single-column-browse-results-renderer",
    "ytd-browse[page-subtype='home'] ytd-rich-grid-renderer"
  ].join(", ") + " { display: none !important; }",
  comments: [
    "ytm-comment-section-renderer",
    "ytm-comments-entry-point-header-renderer",
    "comments-entry-point-teaser-view-model",
    "yt-video-metadata-carousel-view-model",
    "yt-comment-teaser-carousel-item-view-model",
    '[section-identifier*="comment"]',
    'ytm-item-section-renderer[section-identifier="comments-entry-point"]',
    'ytm-engagement-panel-section-list-renderer[target-id*="comments-section"]',
    "ytd-comments",
    "#comments"
  ].join(", ") + " { display: none !important; }"
};

let styleEl = null;
let lastSettings = null;
let lastPath = null;

// Page-scoped marker class: some tweaks (home feed) must only apply on "/".
let wideTimer = 0;
function updateWide() {
  wideTimer = 0;
  const s = document.querySelector("ytm-topbar-logo-renderer svg, c3-topbar-logo svg, ytm-home-logo svg");
  if (!s) return;
  document.documentElement.classList.toggle("tubify-wide", s.getBoundingClientRect().width > 60);
}

function updatePathClass() {
  if (!wideTimer) wideTimer = setTimeout(updateWide, 150);
  const path = location.pathname;
  if (path === lastPath) return;
  lastPath = path;
  try { browser.runtime.sendMessage({ type: "tubify-path", path }); } catch (e) {}
  document.documentElement.classList.toggle("tubify-home", path === "/");
  if (lastSettings) apply(lastSettings);
}

function apply(settings) {
  let css = "";
  for (const key of Object.keys(CSS)) {
    if (settings[key]) css += CSS[key] + "\n";
  }
  css += OPENAPP_CSS + "\n" + GEAR_CSS;
  if (!styleEl || !styleEl.isConnected) {
    styleEl = document.createElement("style");
    styleEl.id = "tubify-tweaks";
    (document.head || document.documentElement).appendChild(styleEl);
  }
  if (styleEl.textContent !== css) styleEl.textContent = css;
}

try {
  browser.runtime.sendMessage({ type: "tubify-apply" });
} catch (e) {}

browser.storage.local.get("settings").then((res) => {
  lastSettings = Object.assign({}, DEFAULTS, res.settings || {});
  apply(lastSettings);
  maybeProbe(lastSettings);
  maybeHealTheme(lastSettings);
});

browser.storage.onChanged.addListener((changes, area) => {
  if (area === "local" && changes.settings) {
    lastSettings = Object.assign({}, DEFAULTS, changes.settings.newValue || {});
    apply(lastSettings);
    maybeProbe(lastSettings);
    maybeHealTheme(lastSettings);
  }
});

// QA probe: when the app asks for it (probe flag in settings), report what
// the page actually sees for the color scheme, so emulator runs can prove
// theme behavior.
let probeArmed = false;
function maybeProbe(s) {
  if (probeArmed || !s || !s.probe) return;
  probeArmed = true;
  const probe = () => {
    let mq = "?", bg = "?", hd = "?", xfer = "?", cls = "?", hdr = "?", bar = "?", swc = "?", cssx = "?";
    try { mq = String(matchMedia("(prefers-color-scheme: dark)").matches); } catch (e) {}
    try { bg = String(getComputedStyle(document.body).backgroundColor); } catch (e) {}
    try { hd = String(document.documentElement.hasAttribute("dark")); } catch (e) {}
    try { const n = performance.getEntriesByType("navigation")[0]; xfer = n ? (n.transferSize + "/" + n.encodedBodySize) : "?"; } catch (e) {}
    try { cls = document.documentElement.className || "-"; } catch (e) {}
    try { const el = document.querySelector(".mobile-topbar-header, ytm-mobile-topbar-renderer, header"); hdr = el ? String(getComputedStyle(el).backgroundColor) : "none"; } catch (e) {}
    try { const el2 = document.querySelector("ytm-pivot-bar-renderer, nav, .pivot-bar"); bar = el2 ? String(getComputedStyle(el2).backgroundColor) : "none"; } catch (e) {}
    try { swc = (navigator.serviceWorker && navigator.serviceWorker.controller) ? "y" : "n"; } catch (e) {}
    try { cssx = performance.getEntriesByType("resource").filter((r) => /\.css/.test(r.name)).slice(0, 4).map((r) => r.transferSize).join(","); } catch (e) {}
    try { browser.runtime.sendMessage({ type: "tubify-log", msg: "probe mqDark=" + mq + " htmlDark=" + hd + " bg=" + bg + " xfer=" + xfer + " cls=" + cls + " hdr=" + hdr + " bar=" + bar + " sw=" + swc + " css=" + cssx }); } catch (e) {}
  };
  setTimeout(probe, 8000);
  setTimeout(probe, 20000);
  setTimeout(probe, 35000);
}

// Theme self-heal: right after an app theme switch, YouTube's signed-out
// theme state (server-side, tied to the visitor cookie) can lag and render
// the previous theme even though the device scheme already flipped. Detect
// the mismatch and reload once YouTube should have caught up; at most a few
// tries per page session, only while the mismatch persists, and only on the
// boot that follows the switch (the app passes themeChanged for that boot).
let healArmed = false;
function maybeHealTheme(s) {
  if (healArmed || !s || !s.themeChanged) return;
  healArmed = true;
  setTimeout(() => {
    try {
      const mq = matchMedia("(prefers-color-scheme: dark)").matches;
      const el = document.querySelector(".mobile-topbar-header, ytm-mobile-topbar-renderer, header");
      if (!el) return;
      const m = String(getComputedStyle(el).backgroundColor).match(/\d+/g);
      if (!m) return;
      const dark = (parseInt(m[0], 10) + parseInt(m[1], 10) + parseInt(m[2], 10)) < 300;
      if (dark !== mq) {
        const KEY = "tbThemeHeal";
        let n = 0;
        try { n = parseInt(sessionStorage.getItem(KEY) || "0", 10) || 0; } catch (e) {}
        if (n < 4) {
          try { sessionStorage.setItem(KEY, String(n + 1)); } catch (e) {}
          try { browser.runtime.sendMessage({ type: "tubify-log", msg: "theme-heal reload n=" + (n + 1) + " mqDark=" + mq }); } catch (e) {}
          setTimeout(() => location.reload(), 18000);
        }
      } else {
        try { sessionStorage.removeItem("tbThemeHeal"); } catch (e) {}
        try { browser.runtime.sendMessage({ type: "tubify-log", msg: "theme-heal match mqDark=" + mq }); } catch (e) {}
      }
    } catch (e) {}
  }, 9000);
}

// Forward this extension's JS errors (not page errors) to the app error log
// via the background script.
window.addEventListener("error", (e) => {
  if (e.filename && e.filename.indexOf("moz-extension://") === 0) {
    try {
      browser.runtime.sendMessage({ type: "tubify-log",
        msg: e.message + " @" + e.filename.split("/").pop() + ":" + e.lineno });
    } catch (err) {}
  }
});
window.addEventListener("unhandledrejection", (e) => {
  try {
    browser.runtime.sendMessage({ type: "tubify-log",
      msg: "promise: " + ((e.reason && e.reason.message) || e.reason) });
  } catch (err) {}
});

// --- Tubify settings button: small floating, faint, draggable, remembers its spot ---
(function () {
  if (window.top !== window) return;
  if (window.__tubifyGear) return;
  window.__tubifyGear = 1;
  var ID = "tubify-gear", KEY = "tubify-gear-pos", SZ = 48, TOPBAR = 56, BOTBAR = 56;
  var pos = { side: "l", y: 0.45 };
  try { var sv = JSON.parse(localStorage.getItem(KEY) || "null"); if (sv && (sv.side === "l" || sv.side === "r") && sv.y >= 0 && sv.y <= 1) pos = sv; } catch (e) {}
  var st = document.createElement("style");
  st.id = "tubify-gear-css";
  st.textContent =
    "#tubify-gear{position:fixed;top:0;left:0;width:" + SZ + "px;height:" + SZ + "px;margin:0;padding:0;box-sizing:border-box;" +
    "border-radius:14px;background:#12141C;border:1px solid #2a2e3c;display:flex;align-items:center;justify-content:center;" +
    "opacity:.35;z-index:2147483647;touch-action:none;-webkit-tap-highlight-color:transparent;" +
    "transition:opacity .25s,transform .2s;transform:translateX(-30%)}" +
    "#tubify-gear.r{transform:translateX(30%)}" +
    "#tubify-gear.quiet{opacity:.1}" +
    "#tubify-gear.on{opacity:1;transform:none}" +
    "#tubify-gear.drag{transition:none;opacity:1;transform:none}" +
    "#tubify-gear.off{display:none}" +
    "#tubify-gear svg{width:30px;height:30px;display:block;pointer-events:none}";
  (document.head || document.documentElement).appendChild(st);
  var b = document.createElement("div");
  b.id = ID;
  b.setAttribute("role", "button");
  b.setAttribute("aria-label", "Tubify settings");
  b.innerHTML = '<svg viewBox="0 0 24 24"><g stroke="#E8EAF0" stroke-width="2.4" stroke-linecap="round"><line x1="3" y1="8" x2="21" y2="8"/><line x1="3" y1="16" x2="21" y2="16"/></g><g fill="#E8EAF0"><circle cx="9" cy="8" r="3.4"/><circle cx="15.5" cy="16" r="3.4"/></g></svg>';

  function rectOf(sel) { var e = document.querySelector(sel); if (!e) return null; var r = e.getBoundingClientRect(); return (r.width > 0 && r.height > 0) ? r : null; }
  /* keep the gear out of the top bar, the bottom bar and the video player */
  function clampY(y) {
    var h = window.innerHeight;
    var top = TOPBAR, bot = BOTBAR;
    var tb = rectOf("ytm-mobile-topbar-renderer"); if (tb && tb.bottom > 0 && tb.bottom < h / 2) top = Math.max(top, tb.bottom);
    var pb = rectOf("ytm-pivot-bar-renderer"); if (pb && pb.top > h / 2) bot = Math.max(bot, h - pb.top);
    var lo = top + 4, hi = h - bot - SZ - 4;
    if (hi < lo) hi = lo;
    var py = Math.min(Math.max(y, lo), hi);
    var pl = rectOf("#player-container-id") || rectOf("ytm-player") || rectOf(".player-container");
    if (pl && pl.top < h / 2 && py + SZ > pl.top - 2 && py < pl.bottom + 2) {
      py = pl.bottom + 4;
      if (py > hi) py = hi;
    }
    return py;
  }
  function apply() {
    var py = clampY(pos.y * window.innerHeight);
    b.style.top = py + "px";
    if (pos.side === "r") { b.style.left = "auto"; b.style.right = "0"; b.classList.add("r"); }
    else { b.style.right = "auto"; b.style.left = "0"; b.classList.remove("r"); }
  }
  function openIt() { try { browser.runtime.sendMessage({ type: "tubify-open-settings" }); } catch (e) {}; }
  var moved = false, sx = 0, sy = 0, dragging = false;
  b.addEventListener("touchstart", function (ev) {
    var t = ev.touches[0]; sx = t.clientX; sy = t.clientY; moved = false; dragging = true;
    b.classList.add("on");
  }, { passive: true });
  b.addEventListener("touchmove", function (ev) {
    if (!dragging) return;
    var t = ev.touches[0];
    if (!moved && Math.abs(t.clientX - sx) + Math.abs(t.clientY - sy) < 8) return;
    moved = true; ev.preventDefault();
    b.classList.add("drag");
    b.style.right = "auto";
    b.style.left = Math.max(0, Math.min(window.innerWidth - SZ, t.clientX - SZ / 2)) + "px";
    b.style.top = Math.max(0, Math.min(window.innerHeight - SZ, t.clientY - SZ / 2)) + "px";
  }, { passive: false });
  function endTouch(ev) {
    if (!dragging) return;
    dragging = false;
    b.classList.remove("on"); b.classList.remove("drag");
    if (moved) {
      var r = b.getBoundingClientRect();
      pos = { side: (r.left + SZ / 2 < window.innerWidth / 2) ? "l" : "r", y: Math.max(0, Math.min(1, r.top / window.innerHeight)) };
      apply();
      var fin = b.getBoundingClientRect();
      pos.y = Math.max(0, Math.min(1, fin.top / window.innerHeight));
      try { localStorage.setItem(KEY, JSON.stringify(pos)); } catch (e) {}
    } else {
      if (ev && ev.cancelable) ev.preventDefault();
      openIt();
    }
  }
  b.addEventListener("touchend", endTouch, false);
  b.addEventListener("touchcancel", function () { dragging = false; b.classList.remove("on"); b.classList.remove("drag"); apply(); }, false);
  b.addEventListener("click", function (ev) { ev.preventDefault(); ev.stopPropagation(); }, true);

  var scrolling = 0, playing = false, typing = false, full = false;
  function fade() { b.classList.toggle("quiet", !!(scrolling || playing || typing)); }
  function tick() {
    if (!document.getElementById(ID)) document.documentElement.appendChild(b);
    full = !!(document.fullscreenElement || document.webkitFullscreenElement);
    b.classList.toggle("off", full);
    var v = document.querySelectorAll("video"), p = false, i;
    for (i = 0; i < v.length; i++) { if (!v[i].paused && !v[i].ended && v[i].readyState > 2) { p = true; break; } }
    playing = p;
    var a = document.activeElement;
    typing = !!(a && (a.tagName === "INPUT" || a.tagName === "TEXTAREA" || a.isContentEditable));
    fade();
    if (!dragging) apply();
  }
  window.addEventListener("scroll", function () {
    scrolling = 1; fade();
    clearTimeout(window.__tubifyGearT);
    window.__tubifyGearT = setTimeout(function () { scrolling = 0; fade(); }, 700);
  }, { passive: true, capture: true });
  window.addEventListener("resize", function () { if (!dragging) apply(); });
  document.addEventListener("fullscreenchange", tick);
  document.addEventListener("webkitfullscreenchange", tick);
  document.addEventListener("focusin", tick);
  document.addEventListener("focusout", function () { setTimeout(tick, 50); });
  document.documentElement.appendChild(b);
  apply();
  setInterval(tick, 1000);
})();

// The masthead renders after document_start and YouTube's SPA re-renders it
// on navigation; re-insert the gear whenever it disappears.
// Remove any "Open App" pill the CSS selectors missed (markup changes).
function sweepOpenApp() {
  const els = document.querySelectorAll(
    "ytm-mobile-topbar-renderer a, ytm-mobile-topbar-renderer button, " +
    "ytm-topbar-menu-button-renderer a, ytm-topbar-menu-button-renderer button");
  for (const el of els) {
    const t = (el.textContent || "").trim().toLowerCase();
    if (t === "open app" || t === "open in app" || t === "get the app") {
      el.remove();
    }
  }
}

updatePathClass();
new MutationObserver(() => {
  sweepOpenApp();
  updatePathClass();
}).observe(document.documentElement, { childList: true, subtree: true });


// --- Structural Shorts hider (same logic as Tubify Lite) ---
const SHORTS_SEL = 'a[href*="/shorts"],ytm-shorts-lockup-view-model,ytm-shorts-lockup-view-model-v2';
function hideEl(el) { el.style.display = "none"; el.setAttribute("data-tubify-shorts", "1"); }
function killShorts() {
  if (!lastSettings || !lastSettings.shorts) {
    document.querySelectorAll("[data-tubify-shorts]").forEach((el) => {
      el.style.display = "";
      el.removeAttribute("data-tubify-shorts");
    });
    return;
  }
  document.querySelectorAll("ytm-pivot-bar-item-renderer").forEach((el) => {
    if (el.querySelector('a[href*="/shorts"],.pivot-shorts')) hideEl(el);
  });
  // Only single video cells, never feed containers.
  document.querySelectorAll(
    "ytm-video-with-context-renderer,ytd-video-renderer,ytm-rich-item-renderer," +
    "ytd-rich-item-renderer,ytm-compact-video-renderer").forEach((el) => {
    if (el.querySelector(SHORTS_SEL)) hideEl(el);
  });
  // Shelves are hidden only when titled Shorts.
  document.querySelectorAll(
    "ytm-rich-section-renderer,ytm-item-section-renderer,ytm-shelf-renderer,ytm-rich-shelf-renderer").forEach((el) => {
    const h = el.querySelector("h2,.shelf-title,.rich-shelf-title,ytm-shelf-header-renderer");
    if (h && /^\s*shorts\s*$/i.test(h.textContent || "")) hideEl(el);
  });
}
let killPending = false;
new MutationObserver(() => {
  if (killPending) return;
  killPending = true;
  setTimeout(() => { killPending = false; killShorts(); }, 300);
}).observe(document.documentElement, { childList: true, subtree: true });
setTimeout(killShorts, 1500);

// --- Built-in sponsor skipping (SponsorBlock data, CC BY-NC-SA 4.0) ---
// Segments are fetched by the background script. No SponsorBlock UI is shown.
let sbCur = null, sbSegs = [], sbLast = -1;
function sbVideoId() {
  const m = location.search.match(/[?&]v=([\w-]{11})/);
  return (location.pathname === "/watch" && m) ? m[1] : null;
}
setInterval(() => {
  try {
    if (!lastSettings || !lastSettings.sponsors) return;
    const id = sbVideoId();
    if (id !== sbCur) {
      sbCur = id; sbSegs = []; sbLast = -1;
      if (id) {
        browser.runtime.sendMessage({ type: "tubify-sb", id }).then((segs) => {
          if (sbCur === id && Array.isArray(segs)) sbSegs = segs;
        }).catch(() => {});
      }
    }
    const v = document.querySelector("video");
    if (!v || !sbSegs.length || v.paused) return;
    const t = v.currentTime;
    for (let i = 0; i < sbSegs.length; i++) {
      if (t >= sbSegs[i][0] && t < sbSegs[i][1] - 0.4 && sbLast !== i) {
        sbLast = i;
        v.currentTime = sbSegs[i][1];
        break;
      }
    }
  } catch (e) {}
}, 500);


// --- Background playback: keep the page "visible" so YouTube does not pause ---
let bgOn = false;
function bgSync() { bgOn = !!(lastSettings && lastSettings.bgplay); }
try {
  const pd = document.wrappedJSObject;
  const realVs = Object.getOwnPropertyDescriptor(Document.prototype, "visibilityState");
  const getHidden = exportFunction(function () { return bgOn ? false : (realVs ? realVs.get.call(pd) === "hidden" : false); }, window);
  const getVis = exportFunction(function () { return bgOn ? "visible" : (realVs ? realVs.get.call(pd) : "visible"); }, window);
  Object.defineProperty(pd, "hidden", { get: getHidden, configurable: true });
  Object.defineProperty(pd, "visibilityState", { get: getVis, configurable: true });
} catch (e) {}
["visibilitychange", "webkitvisibilitychange"].forEach((n) => {
  document.addEventListener(n, (e) => { if (bgOn) e.stopImmediatePropagation(); }, true);
});
let bgSeen = "";
setInterval(() => {
  bgSync();
  try {
    const real = document.visibilityState;
    if (real !== bgSeen) {
      bgSeen = real;
      browser.runtime.sendMessage({ type: "tubify-log", msg: "bg real=" + real + " pageSees=" + document.wrappedJSObject.visibilityState + " on=" + bgOn });
    }
  } catch (e) {}
}, 1000);
