package com.tubify.lite;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.util.Locale;

public class MainActivity extends Activity {
    // Tubify design tokens (Material 3 dark), colors from the launcher icon.
    // Theme palettes (base, card, border, text, text2, accent). Dark is the
    // Tubify classic look; Light is Tubify's own light palette. Accent is the
    // Tubify red in both.
    private static final int[] PALETTE_DARK = {0xFF07080D, 0xFF12141C, 0xFF20232E,
            0xFFE8EAF0, 0xFF8A90A0, 0xFFFF4444};
    private static final int[] PALETTE_LIGHT = {0xFFFAFAFC, 0xFFFFFFFF, 0xFFE2E4EC,
            0xFF14161D, 0xFF5A6072, 0xFFFF4444};
    private int COL_BASE, COL_CARD, COL_BORDER, COL_TEXT, COL_TEXT2, COL_ACCENT;

    // Settings sheet staging: toggles and theme apply only when Done is pressed.
    private final java.util.HashMap<String, Boolean> mPendingToggles = new java.util.HashMap<>();
    private final java.util.HashMap<String, Switch> mSettingSwitches = new java.util.HashMap<>();
    private String mPendingTheme = null;
    private TextView mThemeSubtitle = null;

    private boolean isDark() {
        String t = mPrefs.getString("theme", "auto");
        if (t.equals("dark")) return true;
        if (t.equals("light")) return false;
        return (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }


    /** Makes YouTube itself follow the Tubify theme via its own PREF cookie (f6: 400 dark, 80000 light). */
    private void applyYtTheme() {
        try {
            CookieManager cm = CookieManager.getInstance();
            String all = cm.getCookie("https://m.youtube.com");
            String pref = "";
            if (all != null) {
                for (String part : all.split(";")) {
                    part = part.trim();
                    if (part.startsWith("PREF=")) pref = part.substring(5);
                }
            }
            StringBuilder sb = new StringBuilder();
            for (String kv : pref.split("&")) {
                if (kv.isEmpty() || kv.startsWith("f6=")) continue;
                if (sb.length() > 0) sb.append('&');
                sb.append(kv);
            }
            if (sb.length() > 0) sb.append('&');
            sb.append("f6=").append(isDark() ? "400" : "80000");
            cm.setCookie("https://m.youtube.com", "PREF=" + sb
                    + "; Domain=.youtube.com; Path=/; Max-Age=31536000; Secure");
            cm.flush();
        } catch (Exception ignored) { }
    }

    private void resolveTheme() {
        int[] p = isDark() ? PALETTE_DARK : PALETTE_LIGHT;
        COL_BASE = p[0];
        COL_CARD = p[1];
        COL_BORDER = p[2];
        COL_TEXT = p[3];
        COL_TEXT2 = p[4];
        COL_ACCENT = p[5];
    }

    private static String hex(int c) {
        return String.format("#%06X", c & 0xFFFFFF);
    }


    private static final String HOME = "https://m.youtube.com";

    // Network-level ad blocking: substrings matched against every request URL.
    private static final String[] AD_PATTERNS = {
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "adservice.google.",
            "ads.youtube.com",
            "youtube.com/api/stats/ads",
            "youtube.com/pagead/",
            "youtube.com/ptracking",
            "youtube.com/get_midroll",
            "youtube.com/ad_break",
            "youtube.com/ytcs/ad",
            "youtube.com/ads/",
            "googletagservices.com",
            "google.com/pagead"
    };

    private WebView mWeb;
    private Chrome mChrome;
    private View mCustomView;
    private WebChromeClient.CustomViewCallback mCustomCallback;
    private SharedPreferences mPrefs;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(android.R.style.Theme_Material_NoActionBar_Fullscreen);
        super.onCreate(savedInstanceState);
        ErrLog.init(this);
        logPreviousExits();
        UpdateManager.get(this).purgeInstalled(installedVersionName());
        mPrefs = getSharedPreferences("tubify_lite", MODE_PRIVATE);
        String forcedTheme = getIntent().getStringExtra("tubify_theme");
        if (forcedTheme != null) mPrefs.edit().putString("theme", forcedTheme).apply();
        for (String k : new String[]{"shorts", "suggestions", "comments", "home", "adblock", "sponsors", "bgplay"}) {
            if (getIntent().hasExtra("tubify_" + k)) {
                mPrefs.edit().putBoolean(k, getIntent().getBooleanExtra("tubify_" + k, false)).apply();
            }
        }
        sBg = mPrefs.getBoolean("bgplay", false);
        resolveTheme();
        applyImmersive();

        PullRefreshLayout root = new PullRefreshLayout(this, new PullRefreshLayout.Host() {
            @Override
            public boolean canPull() {
                if (mWeb == null || mCustomView != null || mWeb.canScrollVertically(-1)) return false;
                String u = mWeb.getUrl();
                return u != null && !u.contains("/watch");
            }

            @Override
            public void onRefresh() {
                if (mWeb != null) mWeb.reload();
            }
        });
        root.setColors(COL_ACCENT, COL_CARD);
        mWeb = new BgWebView(this);
        root.addView(mWeb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        if (getIntent().getBooleanExtra("tubify_open_settings", false)) {
            root.postDelayed(() -> showSettings(), 4000);
        }

        WebSettings s = mWeb.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        // Look like a normal Chrome Mobile browser, not an embedded WebView:
        // Google sign-in refuses WebView user agents ("disallowed_useragent").
        String ua = s.getUserAgentString();
        ua = ua.replace("; wv)", ")");
        ua = ua.replace("Version/4.0 ", "");
        s.setUserAgentString(ua);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(mWeb, true);

        applyYtTheme();
        mWeb.addJavascriptInterface(new TubifyJs(), "Tubify");
        MediaNotif.ctl = new MediaNotif.Ctl() {
            @Override public void play() { mWeb.evaluateJavascript("window.__tbCtl&&__tbCtl.play()", null); }
            @Override public void pause() { mWeb.evaluateJavascript("window.__tbCtl&&__tbCtl.pause()", null); }
            @Override public void next() { mWeb.evaluateJavascript("window.__tbCtl&&__tbCtl.next()", null); }
            @Override public void prev() { mWeb.evaluateJavascript("window.__tbCtl&&__tbCtl.prev()", null); }
        };
        mWeb.setWebViewClient(new Client());
        mChrome = new Chrome();
        mWeb.setWebChromeClient(mChrome);

        if (savedInstanceState != null) {
            mWeb.restoreState(savedInstanceState);
            // A restored page fires no onPageFinished, so injectGear() would
            // never run and the floating gear would be missing. Retry on a
            // timer instead; the injected script guards against duplicates.
            scheduleGearRetries();
        } else {
            String t = ytTarget(getIntent());
            mWeb.loadUrl(t != null ? t : HOME);
        }
    }

    /** Maps an incoming VIEW link (youtube.com, youtu.be) to a m.youtube.com URL, or null. */
    /** QA only (debug builds): fakes a playing video so the notification and buttons can be tested. */
    private static volatile boolean qaLock;
    private void qaMedia() {
        qaLock = true;
        MediaNotif.ctl = new MediaNotif.Ctl() {
            @Override public void play() { android.util.Log.i("QA_MEDIA", "play"); MediaNotif.playing = true; MediaNotif.sync(MainActivity.this); }
            @Override public void pause() { android.util.Log.i("QA_MEDIA", "pause"); MediaNotif.playing = false; MediaNotif.sync(MainActivity.this); }
            @Override public void next() { android.util.Log.i("QA_MEDIA", "next"); MediaNotif.title = "QA Next Video"; MediaNotif.sync(MainActivity.this); }
            @Override public void prev() { android.util.Log.i("QA_MEDIA", "prev"); }
        };
        MediaNotif.title = "QA Test Video";
        MediaNotif.artist = "QA Channel";
        MediaNotif.hasNext = true;
        MediaNotif.hasPrev = true;
        MediaNotif.playing = true;
        MediaNotif.active = true;
        MediaNotif.sync(this);
    }

    private String ytTarget(android.content.Intent in) {
        // QA only: debug builds may open an arbitrary page; release builds ignore this.
        String qa = in == null ? null : in.getStringExtra("qa_url");
        if (in != null && in.hasExtra("qa_action")
                && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            MediaNotif.qaAction(this, in.getStringExtra("qa_action"));
            return null;
        }
        if (in != null && in.hasExtra("qa_media")
                && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) qaMedia();
        if (qa != null && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) return qa;
        if (in == null || !android.content.Intent.ACTION_VIEW.equals(in.getAction())) return null;
        android.net.Uri u = in.getData();
        if (u == null || u.getHost() == null) return null;
        String sch = String.valueOf(u.getScheme());
        if (!sch.equals("https") && !sch.equals("http")) return null;
        String h = u.getHost().toLowerCase(java.util.Locale.US);
        if (h.equals("youtu.be")) {
            String id = u.getLastPathSegment();
            if (id == null) return null;
            String t = u.getQueryParameter("t");
            return "https://m.youtube.com/watch?v=" + android.net.Uri.encode(id)
                    + (t != null ? "&t=" + android.net.Uri.encode(t) : "");
        }
        if (h.equals("youtube.com") || h.endsWith(".youtube.com")) {
            String path = u.getEncodedPath() == null ? "/" : u.getEncodedPath();
            String q = u.getEncodedQuery();
            return "https://m.youtube.com" + path + (q != null ? "?" + q : "");
        }
        return null;
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String t = ytTarget(intent);
        if (t != null && mWeb != null) mWeb.loadUrl(t);
    }

    private class TubifyJs {
        @JavascriptInterface
        public void openSettings() {
            runOnUiThread(() -> showSettings());
        }

        @JavascriptInterface
        public void media(int act, int playing, String title, String artist, String img,
                          int next, int prev, long pos, long dur) {
            if (qaLock) return;
            runOnUiThread(() -> {
                MediaNotif.active = act == 1;
                MediaNotif.playing = playing == 1;
                MediaNotif.title = title == null ? "" : title;
                MediaNotif.artist = artist == null ? "" : artist;
                MediaNotif.hasNext = next == 1;
                MediaNotif.hasPrev = prev == 1;
                MediaNotif.position = pos;
                MediaNotif.duration = dur;
                MediaNotif.setArt(MainActivity.this, img);
                MediaNotif.sync(MainActivity.this);
            });
        }
    }

    private String mLastErrUrl = "";
    private long mLastErrAt = 0;

    private class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            if (request.getUrl() != null && request.getUrl().getHost() != null
                    && request.getUrl().getHost().endsWith("googlevideo.com")) {
                // Media streams: never intercept (range requests, CORS, playback).
                return super.shouldInterceptRequest(view, request);
            }
            if (mPrefs.getBoolean("adblock", true) && request.getUrl() != null) {
                String url = request.getUrl().toString().toLowerCase(Locale.US);
                for (String p : AD_PATTERNS) {
                    if (url.contains(p)) {
                        // 204 + permissive CORS: the page sees a clean empty
                        // response instead of a CORS/network error, so YouTube
                        // scripts do not misbehave or spam the console.
                        java.util.Map<String, String> headers = new java.util.HashMap<>();
                        headers.put("Access-Control-Allow-Origin", "*");
                        return new WebResourceResponse("text/plain", "utf-8",
                                204, "No Content", headers,
                                new ByteArrayInputStream(new byte[0]));
                    }
                }
            }
            return super.shouldInterceptRequest(view, request);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri u = request.getUrl();
            String scheme = u.getScheme() == null ? "" : u.getScheme();
            if (scheme.equals("intent") || scheme.equals("youtube")
                    || scheme.equals("vnd.youtube") || scheme.equals("market")) {
                // Never fire app-launch intents.
                return true;
            }
            String h = u.getHost() == null ? "" : u.getHost();
            if (h.endsWith("youtube.com") || h.endsWith("googlevideo.com")
                    || h.endsWith("ytimg.com") || h.endsWith("ggpht.com")
                    || h.endsWith("google.com") || h.endsWith("gstatic.com")
                    || h.endsWith("googleusercontent.com")) {
                return false;
            }
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, u));
            } catch (Exception ignored) {
            }
            return true;
        }

        @Override
        public boolean onRenderProcessGone(WebView view,
                android.webkit.RenderProcessGoneDetail detail) {
            ErrLog.log("web", "render process gone, didCrash=" + detail.didCrash());
            view.destroy();
            recreate();
            return true;
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request,
                android.webkit.WebResourceError error) {
            if (error != null && request.getUrl() != null) {
                String u = request.getUrl().toString().toLowerCase(Locale.US);
                boolean adNoise = false;
                for (String p : AD_PATTERNS) {
                    if (u.contains(p)) { adNoise = true; break; }
                }
                // YouTube CSP script-inclusion checks (csp.withgoogle.com) are blocked
                // by Chromium ORB on purpose; harmless, so keep them out of the log.
                if (u.contains("csp.withgoogle.com")) adNoise = true;
                if (!adNoise) {
                    String tag = u.contains("googlevideo.com") ? "media" : "page";
                    ErrLog.log(tag, "load error " + error.getErrorCode() + " "
                            + error.getDescription() + " " + request.getUrl());
                }
            }
            int code = error != null ? error.getErrorCode() : 0;
            // Only genuine network failures get the error page: host lookup (-2),
            // connect (-6), I/O (-7), timeout (-8), SSL handshake (-11), too many
            // requests (-15). Everything else (aborted navigations, redirects to
            // app schemes, cache misses) is logged and left alone so a healthy
            // YouTube page is never replaced by a false error.
            boolean network = code == -2 || code == -6 || code == -7 || code == -8
                    || code == -11 || code == -15;
            if (request.isForMainFrame() && network && !isFinishing()) {
                String key = request.getUrl().toString();
                long now = System.currentTimeMillis();
                if (!key.equals(mLastErrUrl) || now - mLastErrAt > 20000) {
                    // First failure: one silent retry (flaky radio, DNS hiccup).
                    mLastErrUrl = key;
                    mLastErrAt = now;
                    final WebView wv = view;
                    wv.postDelayed(() -> wv.loadUrl(key), 1200);
                    return;
                }
                String detail = (error.getDescription() + " (" + code + ")")
                        .replace("<", "").replace(">", "");
                // Themed error page instead of the stock WebView error + dialog.
                String target = request.getUrl().toString().replace("'", "%27");
                String html = "<!doctype html><meta name=viewport content='width=device-width'>"
                        + "<body style='margin:0;background:" + hex(COL_BASE) + ";color:" + hex(COL_TEXT) + ";"
                        + "font-family:sans-serif;display:flex;flex-direction:column;"
                        + "align-items:center;justify-content:center;height:100vh;text-align:center'>"
                        + "<div style='font-size:64px;font-weight:bold;color:" + hex(COL_ACCENT) + "'>T</div>"
                        + "<div style='font-size:20px;font-weight:bold;margin:16px 0 8px'>"
                        + "Couldn't load YouTube</div>"
                        + "<div style='color:" + hex(COL_TEXT2) + ";font-size:14px;margin-bottom:28px'>"
                        + "Check your connection and try again.</div>"
                        + "<div style='color:" + hex(COL_TEXT2) + ";font-size:11px;margin:-18px 24px 24px'>"
                        + detail + "</div>"
                        + "<a href='" + target + "' style='background:" + hex(COL_CARD) + ";"
                        + "border:1px solid " + hex(COL_BORDER) + ";color:" + hex(COL_TEXT) + ";padding:14px 42px;"
                        + "border-radius:28px;text-decoration:none;font-size:16px'>Retry</a>"
                        + "</body>";
                view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
            }
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request,
                WebResourceResponse errorResponse) {
            if (request.isForMainFrame()) {
                ErrLog.log("page", "http " + errorResponse.getStatusCode()
                        + " " + request.getUrl());
            }
        }

        @Override
        public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
            injectAdCleaner();
            injectBgPlay();
            injectMedia();
            super.onPageStarted(view, url, favicon);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            injectAdCleaner();
            injectBgPlay();
            injectMedia();
            injectTweaks();
            injectAdSkipper();
            injectSponsorBlock();
            injectGear();
            scheduleGearRetries();
            if (getIntent().getBooleanExtra("tubify_dump_dom", false)) {
                final WebView wv = view;
                wv.postDelayed(() -> wv.evaluateJavascript(DUMP_JS, null), 9000);
            }
        }
    }

    private static final String DUMP_JS = "(function(){var c={};document.querySelectorAll('*').forEach(function(e){"
            + "var t=e.tagName.toLowerCase();if(t.indexOf('-')>0)c[t]=(c[t]||0)+1;});"
            + "var s=Object.keys(c).sort().map(function(k){return k+':'+c[k];}).join(' ');"
            + "for(var i=0;i<s.length;i+=3000)console.log('TUBIFY_DOM tags '+s.substr(i,3000));"
            + "var m=[];document.querySelectorAll('[id],[section-identifier],[target-id]').forEach(function(e){"
            + "var k=(e.id||'')+'|'+(e.getAttribute('section-identifier')||'')+'|'+(e.getAttribute('target-id')||'');"
            + "if(/comment|related|watch-next|secondary|shorts|reel/i.test(k+e.tagName))m.push(e.tagName.toLowerCase()+'#'+k);});"
            + "console.log('TUBIFY_DOM attrs '+m.slice(0,60).join(' '));"
            + "console.log('TUBIFY_DOM url '+location.href+' dark='+document.documentElement.hasAttribute('dark'));})();";

    private class Chrome extends WebChromeClient {
        @Override
        public boolean onConsoleMessage(android.webkit.ConsoleMessage msg) {
            if (msg.messageLevel() != android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                return false;
            }
            String m = msg.message();
            String low = m.toLowerCase(Locale.US);
            // Harmless YouTube/Google page noise that would bury real errors.
            if (low.contains("require-trusted-types-for")
                    || low.contains("x-frame-options")
                    || low.contains("link preload")
                    || low.contains("is not recognized and ignored")) {
                return false;
            }
            for (String p : AD_PATTERNS) {
                if (low.contains(p)) {
                    // Expected noise from blocked ad requests (CORS, ERR_BLOCKED).
                    return false;
                }
            }
            if ((low.contains("cors") || low.contains("err_blocked"))
                    && (low.contains("doubleclick") || low.contains("pagead")
                            || low.contains("adservice"))) {
                return false;
            }
            ErrLog.log("js", m + " @" + msg.sourceId() + ":" + msg.lineNumber());
            return false;
        }

        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            mCustomView = view;
            mCustomCallback = callback;
            ViewGroup root = (ViewGroup) mWeb.getParent();
            root.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            mWeb.setVisibility(View.GONE);
            setFullscreenUi(true);
        }

        @Override
        public void onHideCustomView() {
            if (mCustomView == null) return;
            ViewGroup root = (ViewGroup) mWeb.getParent();
            root.removeView(mCustomView);
            mCustomView = null;
            if (mCustomCallback != null) mCustomCallback.onCustomViewHidden();
            mWeb.setVisibility(View.VISIBLE);
            setFullscreenUi(false);
        }
    }

    private void setFullscreenUi(boolean full) {
        getWindow().getDecorView().setSystemUiVisibility(full
                ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                : View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    // --- Tweak CSS injection ---------------------------------------------

    private void injectTweaks() {
        boolean shorts = mPrefs.getBoolean("shorts", false);
        boolean suggestions = mPrefs.getBoolean("suggestions", false);
        boolean comments = mPrefs.getBoolean("comments", false);
        StringBuilder css = new StringBuilder();
        if (shorts) css.append(
                "a[href^=\"/shorts\"],a[href*=\"youtube.com/shorts\"],"
                + "ytm-reel-shelf-renderer,"
                + "ytm-shorts-lockup-view-model,ytm-shorts-lockup-view-model-v2,"
                                + "ytd-reel-shelf-renderer,ytd-reel-video-renderer"
                + "{display:none!important}");;
        if (suggestions) css.append(
                "ytm-watch-next-secondary-results-renderer,ytm-related-chip-cloud-renderer,"
                + "ytm-item-section-renderer[section-identifier=\"related-items\"],"
                + "ytm-item-section-renderer[section-identifier=\"watch-next-feed\"],"
                + "ytd-watch-next-secondary-results-renderer,#related{display:none!important}");
        if (mPrefs.getBoolean("home", false)) css.append(
                ".tubify-home ytm-rich-grid-renderer,.tubify-home ytm-rich-section-renderer,"
                + ".tubify-home ytm-single-column-browse-results-renderer{display:none!important}");
        if (comments) css.append(
                "ytm-comment-section-renderer,ytm-comments-entry-point-header-renderer,"
                + "comments-entry-point-teaser-view-model,yt-video-metadata-carousel-view-model,"
                + "yt-comment-teaser-carousel-item-view-model,[section-identifier*=\"comment\"],"
                + "ytm-item-section-renderer[section-identifier=\"comments-entry-point\"],"
                + "ytm-engagement-panel-section-list-renderer[target-id*=\"comments-section\"],"
                + "ytd-comments,#comments{display:none!important}");
        // Cosmetic ad hiding (only while ad blocking is on) and the always-on
        // removal of YouTube's "Open App" prompts.
        if (mPrefs.getBoolean("adblock", true)) {
            css.append("ytm-ad-slot-renderer,ytm-promoted-sparkles-web-renderer,"
                    + "ytm-in-feed-ad-layout-renderer,ytm-promoted-video-renderer,"
                    + "ytm-compact-promoted-video-renderer,ytm-display-ad-renderer,"
                    + ".video-ads,.ytp-ad-module,.ytp-ad-overlay-container,"
                    + ".ytp-ad-message-overlay,#player-ads,"
                    + "ad-slot-renderer,lazy-list>ad-slot-renderer,"
                    + "ytm-rich-item-renderer>ad-slot-renderer,"
                    + "ytm-companion-slot,ytm-companion-ad-renderer{display:none!important}");
        }
        // YouTube logo: about 10% larger, never shrunk or stretched by the header flex row.
        css.append("ytm-home-logo,ytm-topbar-logo-renderer,c3-topbar-logo"
                + "{flex:0 0 auto!important;min-width:fit-content}"
                + "ytm-home-logo svg,ytm-home-logo img,ytm-topbar-logo-renderer svg"
                + "{transform:scale(1.1);transform-origin:left center;margin-right:8px}");
        css.append("a[href^=\"vnd.youtube:\"],a[href^=\"intent:\"],a[href^=\"youtube://\"],"
                + "ytm-watch-metadata-app-promo-renderer,ytm-open-app-button-renderer,"
                + "#open-app-button{display:none!important}");
        String js = "(function(){var e=document.getElementById('tubify-tweaks');"
                + "if(!e){e=document.createElement('style');e.id='tubify-tweaks';"
                + "(document.head||document.documentElement).appendChild(e);}"
                + "e.textContent=" + jsString(css.toString()) + ";})();";
        // Structural Shorts hider (CSS :has() is unsupported on WebView < 105).
        // One persistent observer reads the live config, so turning the toggle
        // off restores everything and never leaves a stale hider running.
        // Home feed hider needs the page marker class on <html>: set only on "/".
        // Nothing in Lite ever set it, so the "Hide home feed" CSS never matched.
        js += "(function(){var f=function(){var on=(location.pathname==='/');"
                + "document.documentElement.classList.toggle('tubify-home',on);"
                + "if(on!==window.__tubifyHomeOn){window.__tubifyHomeOn=on;"
                + "var g=document.querySelector('ytm-rich-grid-renderer,ytm-single-column-browse-results-renderer');"
                + "console.log('TUBIFY_TWEAK homeclass='+on+' feedEl='+(g?getComputedStyle(g).display:'none-found'));}};"
                + "f();if(!window.__tubifyHomeT){window.__tubifyHomeT=setInterval(f,400);}})();";
        js += "window.__tubifyCfg={shorts:" + shorts + "};"
                + "(function(){var SEL='a[href*=\"/shorts\"],ytm-shorts-lockup-view-model,"
                + "ytm-shorts-lockup-view-model-v2';"
                + "var restore=function(){document.querySelectorAll('[data-tubify-shorts]').forEach("
                + "function(el){el.style.display='';el.removeAttribute('data-tubify-shorts');});};"
                + "var hide=function(el){el.style.display='none';el.setAttribute('data-tubify-shorts','1');};"
                + "var kill=function(){if(!window.__tubifyCfg.shorts){restore();return;}"
                + "var p=0,n=0;"
                + "document.querySelectorAll('ytm-pivot-bar-item-renderer').forEach(function(el){"
                + "if(el.querySelector('a[href*=\"/shorts\"],.pivot-shorts')){hide(el);p++;}});"
                // Only single video cells, never feed containers.
                + "document.querySelectorAll('ytm-video-with-context-renderer,ytd-video-renderer,"
                + "ytm-rich-item-renderer,ytd-rich-item-renderer,ytm-compact-video-renderer').forEach(function(el){"
                + "if(el.querySelector(SEL)){hide(el);n++;}});"
                // Shelves are hidden only when titled Shorts.
                + "document.querySelectorAll('ytm-rich-section-renderer,ytm-item-section-renderer,"
                + "ytm-shelf-renderer,ytm-rich-shelf-renderer').forEach(function(el){"
                + "var h=el.querySelector('h2,.shelf-title,.rich-shelf-title,ytm-shelf-header-renderer');"
                + "if(h&&/^\\s*shorts\\s*$/i.test(h.textContent||'')){hide(el);n++;}});"
                + "if(p!==window.__tubifyP){window.__tubifyP=p;"
                + "console.log('TUBIFY_TWEAK shorts pivot='+p+' items='+n);}};"
                + "var pending=false;var sched=function(){if(pending)return;pending=true;"
                + "setTimeout(function(){pending=false;kill();},300);};"
                + "window.__tubifyKill=kill;"
                + "if(!window.__tubifyMO){window.__tubifyMO=new MutationObserver(sched);"
                + "window.__tubifyMO.observe(document.documentElement,{childList:true,subtree:true});}"
                + "kill();})();";
        mWeb.evaluateJavascript(js, null);
    }

    // --- Settings button: small floating, faint, draggable, remembers its spot ---

    private void injectGear() {
        String js = ""
                + "(function () {\n"
                + "if (window.top !== window) return;\n"
                + "if (window.__tubifyGear) return;\n"
                + "try {\n"
                + "window.__tubifyGear = 1;\n"
                + "var ID = \"tubify-gear\", KEY = \"tubify-gear-pos\", SZ = 48, TOPBAR = 56, BOTBAR = 56;\n"
                + "var pos = { side: \"l\", y: 0.45 };\n"
                + "try { var sv = JSON.parse(localStorage.getItem(KEY) || \"null\"); if (sv && (sv.side === \"l\" || sv.side === \"r\") && sv.y >= 0 && sv.y <= 1) pos = sv; } catch (e) {}\n"
                + "var st = document.createElement(\"style\");\n"
                + "st.id = \"tubify-gear-css\";\n"
                + "st.textContent =\n"
                + "\"#tubify-gear{position:fixed;top:0;left:0;width:\" + SZ + \"px;height:\" + SZ + \"px;margin:0;padding:0;box-sizing:border-box;\" +\n"
                + "\"border-radius:14px;background:#12141C;border:1px solid #2a2e3c;display:flex;align-items:center;justify-content:center;\" +\n"
                + "\"opacity:.35;z-index:2147483647;touch-action:none;-webkit-tap-highlight-color:transparent;\" +\n"
                + "\"transition:opacity .25s,transform .2s;transform:translateX(-30%)}\" +\n"
                + "\"#tubify-gear.r{transform:translateX(30%)}\" +\n"
                + "\"#tubify-gear.quiet{opacity:.1}\" +\n"
                + "\"#tubify-gear.on{opacity:1;transform:none}\" +\n"
                + "\"#tubify-gear.drag{transition:none;opacity:1;transform:none}\" +\n"
                + "\"#tubify-gear.off{display:none}\" +\n"
                + "\"#tubify-gear svg{width:30px;height:30px;display:block;pointer-events:none}\";\n"
                + "(document.head || document.documentElement).appendChild(st);\n"
                + "var b = document.createElement(\"div\");\n"
                + "b.id = ID;\n"
                + "b.setAttribute(\"role\", \"button\");\n"
                + "b.setAttribute(\"aria-label\", \"Tubify settings\");\n"
                + "var NS = \"http://www.w3.org/2000/svg\";\n"
                + "function mk(n, at) { var e = document.createElementNS(NS, n); for (var k in at) e.setAttribute(k, at[k]); return e; }\n"
                + "var svg = mk(\"svg\", { viewBox: \"0 0 24 24\" });\n"
                + "var g1 = mk(\"g\", { stroke: \"#E8EAF0\", \"stroke-width\": \"2.4\", \"stroke-linecap\": \"round\" });\n"
                + "g1.appendChild(mk(\"line\", { x1: 3, y1: 8, x2: 21, y2: 8 })); g1.appendChild(mk(\"line\", { x1: 3, y1: 16, x2: 21, y2: 16 }));\n"
                + "var g2 = mk(\"g\", { fill: \"#E8EAF0\" });\n"
                + "g2.appendChild(mk(\"circle\", { cx: 9, cy: 8, r: 3.4 })); g2.appendChild(mk(\"circle\", { cx: 15.5, cy: 16, r: 3.4 }));\n"
                + "svg.appendChild(g1); svg.appendChild(g2); b.appendChild(svg);"
                + "function rectOf(sel) { var e = document.querySelector(sel); if (!e) return null; var r = e.getBoundingClientRect(); return (r.width > 0 && r.height > 0) ? r : null; }\n"
                + "/* keep the gear out of the top bar, the bottom bar and the video player */\n"
                + "function clampY(y) {\n"
                + "var h = window.innerHeight;\n"
                + "var top = TOPBAR, bot = BOTBAR;\n"
                + "var tb = rectOf(\"ytm-mobile-topbar-renderer\"); if (tb && tb.bottom > 0 && tb.bottom < h / 2) top = Math.max(top, tb.bottom);\n"
                + "var pb = rectOf(\"ytm-pivot-bar-renderer\"); if (pb && pb.top > h / 2) bot = Math.max(bot, h - pb.top);\n"
                + "var lo = top + 4, hi = h - bot - SZ - 4;\n"
                + "if (hi < lo) hi = lo;\n"
                + "var py = Math.min(Math.max(y, lo), hi);\n"
                + "var pl = rectOf(\"#player-container-id\") || rectOf(\"ytm-player\") || rectOf(\".player-container\");\n"
                + "if (pl && pl.top < h / 2 && py + SZ > pl.top - 2 && py < pl.bottom + 2) {\n"
                + "py = pl.bottom + 4;\n"
                + "if (py > hi) py = hi;\n"
                + "}\n"
                + "return py;\n"
                + "}\n"
                + "function apply() {\n"
                + "var py = clampY(pos.y * window.innerHeight);\n"
                + "b.style.top = py + \"px\";\n"
                + "if (pos.side === \"r\") { b.style.left = \"auto\"; b.style.right = \"0\"; b.classList.add(\"r\"); }\n"
                + "else { b.style.right = \"auto\"; b.style.left = \"0\"; b.classList.remove(\"r\"); }\n"
                + "}\n"
                + "function openIt() { try{Tubify.openSettings();}catch(e){}; }\n"
                + "var moved = false, sx = 0, sy = 0, dragging = false;\n"
                + "b.addEventListener(\"touchstart\", function (ev) {\n"
                + "var t = ev.touches[0]; sx = t.clientX; sy = t.clientY; moved = false; dragging = true;\n"
                + "b.classList.add(\"on\");\n"
                + "}, { passive: true });\n"
                + "b.addEventListener(\"touchmove\", function (ev) {\n"
                + "if (!dragging) return;\n"
                + "var t = ev.touches[0];\n"
                + "if (!moved && Math.abs(t.clientX - sx) + Math.abs(t.clientY - sy) < 8) return;\n"
                + "moved = true; ev.preventDefault();\n"
                + "b.classList.add(\"drag\");\n"
                + "b.style.right = \"auto\";\n"
                + "b.style.left = Math.max(0, Math.min(window.innerWidth - SZ, t.clientX - SZ / 2)) + \"px\";\n"
                + "b.style.top = Math.max(0, Math.min(window.innerHeight - SZ, t.clientY - SZ / 2)) + \"px\";\n"
                + "}, { passive: false });\n"
                + "function endTouch(ev) {\n"
                + "if (!dragging) return;\n"
                + "dragging = false;\n"
                + "b.classList.remove(\"on\"); b.classList.remove(\"drag\");\n"
                + "if (moved) {\n"
                + "var r = b.getBoundingClientRect();\n"
                + "pos = { side: (r.left + SZ / 2 < window.innerWidth / 2) ? \"l\" : \"r\", y: Math.max(0, Math.min(1, r.top / window.innerHeight)) };\n"
                + "apply();\n"
                + "var fin = b.getBoundingClientRect();\n"
                + "pos.y = Math.max(0, Math.min(1, fin.top / window.innerHeight));\n"
                + "try { localStorage.setItem(KEY, JSON.stringify(pos)); } catch (e) {}\n"
                + "} else {\n"
                + "if (ev && ev.cancelable) ev.preventDefault();\n"
                + "openIt();\n"
                + "}\n"
                + "}\n"
                + "b.addEventListener(\"touchend\", endTouch, false);\n"
                + "b.addEventListener(\"touchcancel\", function () { dragging = false; b.classList.remove(\"on\"); b.classList.remove(\"drag\"); apply(); }, false);\n"
                + "b.addEventListener(\"click\", function (ev) { ev.preventDefault(); ev.stopPropagation(); }, true);\n"
                + "var scrolling = 0, playing = false, typing = false, full = false;\n"
                + "function fade() { b.classList.toggle(\"quiet\", !!(scrolling || playing || typing)); }\n"
                + "function tick() {\n"
                + "if (!document.getElementById(ID)) document.documentElement.appendChild(b);\n"
                + "full = !!(document.fullscreenElement || document.webkitFullscreenElement);\n"
                + "b.classList.toggle(\"off\", full);\n"
                + "var v = document.querySelectorAll(\"video\"), p = false, i;\n"
                + "for (i = 0; i < v.length; i++) { if (!v[i].paused && !v[i].ended && v[i].readyState > 2) { p = true; break; } }\n"
                + "playing = p;\n"
                + "var a = document.activeElement;\n"
                + "typing = !!(a && (a.tagName === \"INPUT\" || a.tagName === \"TEXTAREA\" || a.isContentEditable));\n"
                + "fade();\n"
                + "if (!dragging) apply();\n"
                + "}\n"
                + "window.addEventListener(\"scroll\", function () {\n"
                + "scrolling = 1; fade();\n"
                + "clearTimeout(window.__tubifyGearT);\n"
                + "window.__tubifyGearT = setTimeout(function () { scrolling = 0; fade(); }, 700);\n"
                + "}, { passive: true, capture: true });\n"
                + "window.addEventListener(\"resize\", function () { if (!dragging) apply(); });\n"
                + "document.addEventListener(\"fullscreenchange\", tick);\n"
                + "document.addEventListener(\"webkitfullscreenchange\", tick);\n"
                + "document.addEventListener(\"focusin\", tick);\n"
                + "document.addEventListener(\"focusout\", function () { setTimeout(tick, 50); });\n"
                + "document.documentElement.appendChild(b);\n"
                + "apply();\n"
                + "setInterval(tick, 1000);\n"
                + "} catch (e) { window.__tubifyGear = 0; console.log(\"TUBIFY_GEAR_ERR \" + e); }\n"
                + "})();\n";
        mWeb.evaluateJavascript(js, null);
    }

    // --- Ad skipper: mute + fast-forward skippable/unskippable video ads ---

    private void injectAdCleaner() {
        if (!mPrefs.getBoolean("adblock", true)) return;
        // Strips ad payloads from YouTube data before page scripts see it
        // (uBlock's approach): adPlacements/adSlots -> no_ads in XHR/fetch
        // text, playerAds/adPlacements/adSlots/adBreakHeartbeatParams deleted
        // from parsed JSON and ytInitialPlayerResponse. ES5-compatible so it
        // runs on any WebView. Limit: server-stitched (SABR) ads baked into
        // the video stream cannot be removed in a WebView.
        String js = "(function(){if(window.__tubifyClean)return;window.__tubifyClean=1;"
                + "var KEYS=['playerAds','adPlacements','adSlots','adBreakHeartbeatParams'];"
                + "var Q=String.fromCharCode(34);"
                + "function strip(o,d){if(!o||typeof o!=='object'||d>4)return o;"
                + "for(var i=0;i<KEYS.length;i++){if(o[KEYS[i]]!==undefined){"
                + "try{delete o[KEYS[i]];}catch(e){o[KEYS[i]]=undefined;}}}"
                + "if(d<4){for(var k in o){if(o.hasOwnProperty(k)&&o[k]&&typeof o[k]==='object'){strip(o[k],d+1);}}}"
                + "return o;}"
                + "function cleanText(t){if(typeof t!=='string')return t;"
                + "if(t.indexOf('adPlacements')<0&&t.indexOf('adSlots')<0)return t;"
                + "return t.split(Q+'adPlacements'+Q).join(Q+'no_ads'+Q)"
                + ".split(Q+'adSlots'+Q).join(Q+'no_ads'+Q);}"
                + "try{var O=window.XMLHttpRequest.prototype;"
                + "var gt=Object.getOwnPropertyDescriptor(O,'responseText').get;"
                + "Object.defineProperty(O,'responseText',{configurable:true,"
                + "get:function(){return cleanText(gt.call(this));}});"
                + "var gr=Object.getOwnPropertyDescriptor(O,'response').get;"
                + "Object.defineProperty(O,'response',{configurable:true,"
                + "get:function(){var r=gr.call(this);return typeof r==='string'?cleanText(r):r;}});"
                + "}catch(e){}"
                + "try{if(window.Response){var t=window.Response.prototype.text;"
                + "window.Response.prototype.text=function(){return t.call(this).then(cleanText);};"
                + "var j=window.Response.prototype.json;"
                + "window.Response.prototype.json=function(){return j.call(this).then(function(o){return strip(o,0);});};}"
                + "}catch(e){}"
                + "try{var JP=JSON.parse;JSON.parse=function(s){var o=JP.apply(this,arguments);"
                + "if(typeof s==='string'&&(s.indexOf('playerAds')>=0||s.indexOf('adPlacements')>=0"
                + "||s.indexOf('adSlots')>=0||s.indexOf('adBreakHeartbeatParams')>=0)){strip(o,0);}"
                + "return o;};}catch(e){}"
                + "try{var ypr;Object.defineProperty(window,'ytInitialPlayerResponse',"
                + "{configurable:true,get:function(){return ypr;},set:function(v){ypr=strip(v,0);}});}catch(e){}"
                + "console.log('TUBIFY_TWEAK adclean on');})();";
        mWeb.evaluateJavascript(js, null);
    }

    private void injectAdSkipper() {
        if (!mPrefs.getBoolean("adblock", true)) return;
        // Reacts fast to ad pods: mute + fast-forward the ad video, click any
        // skip/close control. Limit: the ad may play muted for a fraction of a
        // second before the timer catches it; streamed (SABR) ads baked into
        // the media cannot be removed by a WebView at all.
        String js = "(function(){if(window.__tubifySkip)return;window.__tubifySkip=1;"
                + "setInterval(function(){try{"
                + "var ad=document.querySelector('.ad-showing,.ad-interrupting');"
                + "var v=document.querySelector('video');"
                + "if(ad&&v){v.muted=true;if(isFinite(v.duration)&&v.duration>0){"
                + "v.currentTime=v.duration;}v.playbackRate=16;}"
                + "var b=document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,"
                + ".ytp-ad-skip-button-modern,.ytp-ad-skip-button-slot button,"
                + "button.ytp-ad-overlay-close-button');"
                + "if(b){b.click();}"
                + "var ov=document.querySelector('.ytp-ad-overlay-close-button');"
                + "if(ov){ov.click();}"
                + "}catch(e){}},350);})();";
        mWeb.evaluateJavascript(js, null);
    }

    // --- SponsorBlock: skip crowd-sourced sponsor segments inside videos ---

    // WebView hides the page (and YouTube then pauses) when the window goes
    // away. Keep it "visible" while Background playback is on.
    private static volatile boolean sBg = false;

    private static class BgWebView extends WebView {
        BgWebView(android.content.Context c) {
            super(c);
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(sBg ? View.VISIBLE : visibility);
        }
    }

    private static final String MEDIA_JS =
            "(function(){" +
            "if(window.__tbMedia)return;window.__tbMedia=1;" +
            "var H={};" +
            "try{var ms=navigator.mediaSession;var o=ms.setActionHandler.bind(ms);" +
            "ms.setActionHandler=function(n,f){H[n]=f;return o(n,f);};}catch(e){}" +
            "function V(){return document.querySelector('video');}" +
            "window.__tbCtl={" +
            "play:function(){var v=V();if(v)v.play();}," +
            "pause:function(){var v=V();if(v)v.pause();}," +
            "next:function(){try{if(H.nexttrack)H.nexttrack({action:'nexttrack'});}catch(e){}}," +
            "prev:function(){try{if(H.previoustrack){H.previoustrack({action:'previoustrack'});return;}}catch(e){}var v=V();if(v)v.currentTime=0;}" +
            "};" +
            "var last='';" +
            "function push(){" +
            "var v=V(),m=null;try{m=navigator.mediaSession.metadata;}catch(e){}" +
            "var watch=location.pathname.indexOf('/watch')===0;" +
            "var playing=!!v&&!v.paused&&!v.ended;" +
            "var act=!!v&&v.readyState>0&&(playing||watch);" +
            "var t=(m&&m.title)||document.title.replace(/ - YouTube$/,'');" +
            "var a=(m&&m.artist)||'';" +
            "var img='';" +
            "if(m&&m.artwork&&m.artwork.length)img=m.artwork[m.artwork.length-1].src;" +
            "var pos=(v&&isFinite(v.currentTime))?Math.round(v.currentTime*1000):-1;" +
            "var dur=(v&&isFinite(v.duration))?Math.round(v.duration*1000):-1;" +
            "var k=[act,playing,t,a,img,!!H.nexttrack,!!H.previoustrack].join('|');" +
            "if(k===last)return;last=k;" +
            "Tubify.media(act?1:0,playing?1:0,t,a,img,H.nexttrack?1:0,H.previoustrack?1:0,pos,dur);" +
            "}" +
            "setInterval(push,1500);" +
            "['play','pause','ended','loadedmetadata','emptied'].forEach(function(n){document.addEventListener(n,function(){setTimeout(push,50);},true);});" +
            "})();";

    /** Reports the page's video state to the media notification (see MediaNotif). */
    private void injectMedia() {
        mWeb.evaluateJavascript(MEDIA_JS, null);
    }

    private void injectBgPlay() {
        if (!sBg) return;
        String js = "(function(){if(window.__tubifyBG)return;window.__tubifyBG=1;try{"
                + "var vs=Object.getOwnPropertyDescriptor(Document.prototype,'visibilityState').get;"
                + "Object.defineProperty(document,'hidden',{get:function(){return false;},configurable:true});"
                + "Object.defineProperty(document,'visibilityState',{get:function(){return 'visible';},configurable:true});"
                + "['visibilitychange','webkitvisibilitychange'].forEach(function(n){"
                + "document.addEventListener(n,function(e){e.stopImmediatePropagation();},true);});"
                + "var last='';setInterval(function(){var r=vs.call(document);"
                + "if(r!==last){last=r;console.log('TUBIFY_TWEAK bg real='+r);}},1000);}catch(e){}})();";
        mWeb.evaluateJavascript(js, null);
    }

    private void injectSponsorBlock() {
        if (!mPrefs.getBoolean("sponsors", true)) return;
        // Segment data: SponsorBlock (sponsor.ajay.app), CC BY-NC-SA 4.0.
        // Only the first 4 hex chars of sha256(videoId) are sent, so the
        // server never learns exactly which video is being watched.
        String js = "(function(){if(window.__tubifySB)return;window.__tubifySB=1;"
                + "var cur=null,segs=[],last=-1;"
                + "function vid(){var m=location.search.match(/[?&]v=([\\w-]{11})/);"
                + "return (location.pathname==='/watch'&&m)?m[1]:null;}"
                + "function load(id){segs=[];"
                + "if(!window.crypto||!crypto.subtle||!window.TextEncoder)return;"
                + "crypto.subtle.digest('SHA-256',new TextEncoder().encode(id)).then(function(b){"
                + "var a=new Uint8Array(b),h='';for(var i=0;i<2;i++){h+=('0'+a[i].toString(16)).slice(-2);}"
                + "return fetch('https://sponsor.ajay.app/api/skipSegments/'+h"
                + "+'?categories='+encodeURIComponent('[\"sponsor\",\"selfpromo\",\"interaction\"]')"
                + "+'&actionTypes='+encodeURIComponent('[\"skip\"]'));})"
                + ".then(function(r){return r.ok?r.json():[];})"
                + ".then(function(l){if(cur!==id)return;for(var i=0;i<l.length;i++){"
                + "if(l[i].videoID===id){segs=l[i].segments.map(function(x){return x.segment;});}}"
                + "console.log('TUBIFY_TWEAK sponsor segments='+segs.length+' id='+id);})"
                + ".catch(function(){});}"
                + "setInterval(function(){try{var id=vid();"
                + "if(id!==cur){cur=id;segs=[];last=-1;if(id)load(id);}"
                + "var v=document.querySelector('video');if(!v||!segs.length||v.paused)return;"
                + "var t=v.currentTime;for(var i=0;i<segs.length;i++){"
                + "if(t>=segs[i][0]&&t<segs[i][1]-0.4&&last!==i){last=i;"
                + "v.currentTime=segs[i][1];console.log('TUBIFY_TWEAK sponsor skip '+segs[i][0]+'-'+segs[i][1]);break;}}"
                + "}catch(e){}},500);})();";
        mWeb.evaluateJavascript(js, null);
    }

    private static String jsString(String s) {
        StringBuilder b = new StringBuilder("'");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\'': b.append("\\'"); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': break;
                default: b.append(c);
            }
        }
        return b.append('\'').toString();
    }

    // --- Settings sheet (dark, rounded cards, switches) --------------------

    private void showSettings() {
        mPendingToggles.clear();
        mPendingTheme = null;
        mSettingSwitches.clear();
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(COL_BASE);
        float sheetR = dp(28);
        sheetBg.setCornerRadii(new float[]{sheetR, sheetR, sheetR, sheetR, 0, 0, 0, 0});
        sheet.setBackground(sheetBg);
        sheet.setPadding(dp(22), dp(12), dp(22), dp(84));
        View handle = new View(this);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(COL_BORDER);
        handleBg.setCornerRadius(dp(2));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(32), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(14);
        sheet.addView(handle, hlp);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new android.widget.ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        
        TextView title = new TextView(this);
        title.setText("Tubify settings");
        title.setTextColor(COL_TEXT);
        title.setTextSize(21);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        content.addView(title);

        title.setPadding(0, 0, 0, dp(16));

        content.addView(sectionLabel("BLOCKING"));
        content.addView(settingRow("adblock", "Block ads", "Blocks ads on YouTube",
                mPrefs.getBoolean("adblock", true), (checked) -> mPendingToggles.put("adblock", checked)));
        content.addView(settingRow("sponsors", "Block sponsors", "Skips sponsor segments inside videos",
                mPrefs.getBoolean("sponsors", true), (checked) -> mPendingToggles.put("sponsors", checked)));

content.addView(sectionLabel("PLAYBACK"));
        content.addView(settingRow("bgplay", "Background playback", "Keeps playing when you leave the app or turn off the screen",
                mPrefs.getBoolean("bgplay", false), (checked) -> mPendingToggles.put("bgplay", checked)));

        content.addView(sectionLabel("INTERFACE"));
        content.addView(themeRow(dialog));
        content.addView(settingRow("shorts", "Hide Shorts", "Removes Shorts from feeds and search",
                mPrefs.getBoolean("shorts", false),
                (checked) -> mPendingToggles.put("shorts", checked)));
        content.addView(settingRow("suggestions", "Hide suggestions", "Hides suggested videos next to the player",
                mPrefs.getBoolean("suggestions", false),
                (checked) -> mPendingToggles.put("suggestions", checked)));
        content.addView(settingRow("comments", "Hide comments", "Hides the comments under videos",
                mPrefs.getBoolean("comments", false),
                (checked) -> mPendingToggles.put("comments", checked)));
        content.addView(settingRow("home", "Hide home feed", "Start on a blank home",
                mPrefs.getBoolean("home", false),
                (checked) -> mPendingToggles.put("home", checked)));

        content.addView(actionRow("Reset to defaults", "Auto theme, ads and sponsors blocked, nothing hidden", () -> {
            mPendingToggles.put("adblock", true);
            mPendingToggles.put("sponsors", true);
            mPendingToggles.put("shorts", false);
            mPendingToggles.put("suggestions", false);
            mPendingToggles.put("bgplay", false);
            mPendingToggles.put("comments", false);
            mPendingToggles.put("home", false);
            mPendingTheme = "auto";
            for (java.util.Map.Entry<String, Boolean> e : mPendingToggles.entrySet()) {
                Switch sw = mSettingSwitches.get(e.getKey());
                if (sw != null) sw.setChecked(e.getValue());
            }
            updateThemeRowSubtitle();
        }));

        content.addView(sectionLabel("ABOUT"));
        content.addView(actionRow("Check for updates", "Look for a newer version and install it", this::showUpdateDialog));
        content.addView(linkRow(dialog, "Source code", "github.com/ctmhod/Tubify", "https://github.com/ctmhod/Tubify"));
        content.addView(linkRow(dialog, "Report an issue", "github.com/ctmhod/Tubify/issues", "https://github.com/ctmhod/Tubify/issues"));
        content.addView(linkRow(dialog, "Contact developer", "@ctmhod on Telegram", "https://t.me/ctmhod"));
        content.addView(actionRow("Share the app", "Send the download link", () -> { dialog.dismiss(); shareApp(); }));
        content.addView(actionRow("Privacy policy", "What Tubify does with your data", () -> { dialog.dismiss(); showPrivacyPolicy(); }));
        // The error log shows only on phones with Android Developer options enabled.
        if (android.provider.Settings.Global.getInt(getContentResolver(),
                android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1) {
        content.addView(actionRow("Error log", "View, copy or clear recent app errors", () -> {
            dialog.dismiss();
            showErrorLog();
        }));
        }

                TextView done = new TextView(this);
        done.setText("Done");
        done.setTextColor(Color.WHITE);
        done.setTextSize(16);
        done.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        done.setGravity(Gravity.CENTER);
        done.setPadding(dp(26), dp(13), dp(26), dp(13));
        done.setMinimumHeight(dp(48));
        GradientDrawable doneBg = new GradientDrawable();
        doneBg.setColor(COL_ACCENT);
        doneBg.setCornerRadius(dp(24));
        done.setBackground(doneBg);
        done.setElevation(dp(6));
        done.setOnClickListener(v -> {
            applyPendingSettings();
            dialog.dismiss();
        });

        FrameLayout frame = new FrameLayout(this);
        frame.addView(sheet, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.gravity = Gravity.BOTTOM | Gravity.END;
        flp.rightMargin = dp(20);
        flp.bottomMargin = dp(16);
        frame.addView(done, flp);
        dialog.setContentView(frame);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private void showErrorLog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(COL_BASE);
        float boxR = dp(28);
        boxBg.setCornerRadii(new float[]{boxR, boxR, boxR, boxR, 0, 0, 0, 0});
        box.setBackground(boxBg);
        box.setPadding(dp(16), dp(10), dp(16), dp(8));
        View handle = new View(this);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(COL_BORDER);
        handleBg.setCornerRadius(dp(2));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(32), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(14);
        box.addView(handle, hlp);


        TextView title = new TextView(this);
        title.setText("Error log");
        title.setTextColor(COL_TEXT);
        title.setTextSize(19);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        box.addView(title);

        TextView body = new TextView(this);
        body.setText(ErrLog.read());
        body.setTextColor(COL_TEXT);
        body.setTextSize(12);
        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        body.setPadding(0, dp(8), 0, dp(8));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(body);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        box.addView(sv, slp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        TextView copy = logButton("Copy");
        TextView clear = logButton("Clear");
        TextView close = logButton("Close");
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText(
                    "Tubify error log", ErrLog.read()));
            android.widget.Toast.makeText(this, "Error log copied",
                    android.widget.Toast.LENGTH_SHORT).show();
        });
        clear.setOnClickListener(v -> {
            ErrLog.clear();
            body.setText(ErrLog.read());
        });
        close.setOnClickListener(v -> dialog.dismiss());
        btns.addView(copy);
        btns.addView(clear);
        btns.addView(close);
        box.addView(btns);

        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.75f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height);
        }
        dialog.show();
    }

    /** The system share sheet, with a short description and the download page (never the repository). */
    private void shareApp() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT,
                "Tubify: a lightweight YouTube app for Android, with ads and sponsor segments blocked. "
                        + UpdateChecker.DOWNLOAD_PAGE);
        try {
            startActivity(Intent.createChooser(send, "Share the app"));
        } catch (Throwable ignored) { }
    }

    /** A plain text sheet, the same shape as the error log: title, scrolling body, one Close. */
    private void showInfoSheet(String titleText, String[] lines) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(COL_BASE);
        float boxR = dp(28);
        boxBg.setCornerRadii(new float[]{boxR, boxR, boxR, boxR, 0, 0, 0, 0});
        box.setBackground(boxBg);
        box.setPadding(dp(16), dp(10), dp(16), dp(8));
        View handle = new View(this);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(COL_BORDER);
        handleBg.setCornerRadius(dp(2));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(32), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(14);
        box.addView(handle, hlp);

        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextColor(COL_TEXT);
        title.setTextSize(19);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        box.addView(title);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(0, dp(10), 0, dp(4));
        for (String line : lines) {
            TextView p = new TextView(this);
            p.setText(line);
            p.setTextColor(COL_TEXT);
            p.setTextSize(14);
            p.setLineSpacing(dp(3), 1f);
            p.setPadding(0, 0, 0, dp(12));
            texts.addView(p);
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(texts);
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        TextView close = logButton("Close");
        close.setOnClickListener(v -> dialog.dismiss());
        btns.addView(close);
        box.addView(btns);

        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.75f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height);
        }
        dialog.show();
    }

    private void showPrivacyPolicy() {
        showInfoSheet("Privacy policy", new String[]{
                "Tubify collects nothing about you. There is no account of its own, no analytics and no advertising.",
                "YouTube opens inside the app the way it does in a browser, so what you do there is covered by Google's own terms and privacy policy.",
                "Your settings stay on this phone.",
                "The app uses the network to load YouTube, to ask the public SponsorBlock database for sponsor segments when sponsor blocking is on (only the first four characters of the video's hash are sent), and to check GitHub for a newer version.",
                "Nothing is sent to the developer.",
        });
    }

    private TextView logButton(String text) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(COL_ACCENT);
        b.setTextSize(15);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        b.setMinimumHeight(dp(48));
        b.setGravity(Gravity.CENTER);
        return b;
    }

    private void setTweak(String key, boolean checked) {
        mPrefs.edit().putBoolean(key, checked).apply();
        injectTweaks();
        injectAdSkipper();
        if (mWeb != null) mWeb.reload();
    }


    private void updateThemeRowSubtitle() {
        if (mThemeSubtitle == null) return;
        String cur = mPendingTheme != null ? mPendingTheme : mPrefs.getString("theme", "auto");
        mThemeSubtitle.setText(cur.equals("dark") ? "Dark"
                : cur.equals("light") ? "Light" : "Auto (follow system)");
    }

    // Applies the staged settings (Done pressed) and refreshes the page once.
    private void applyPendingSettings() {
        if (mPendingToggles.isEmpty() && mPendingTheme == null) return;
        SharedPreferences.Editor ed = mPrefs.edit();
        for (java.util.Map.Entry<String, Boolean> e : mPendingToggles.entrySet())
            ed.putBoolean(e.getKey(), e.getValue());
        if (mPendingTheme != null) ed.putString("theme", mPendingTheme);
        ed.apply();
        if (mPendingToggles.containsKey("bgplay")) {
            sBg = mPendingToggles.get("bgplay");
            if (sBg) askBgPermissions();
        }
        resolveTheme();
        applyYtTheme();
        injectTweaks();
        injectAdSkipper();
        if (mWeb != null) mWeb.reload();
        mPendingToggles.clear();
        mPendingTheme = null;
    }

    private View themeRow(final Dialog dialog) {
        String cur = mPrefs.getString("theme", "auto");
        String sub = cur.equals("dark") ? "Dark"
                : cur.equals("light") ? "Light" : "Auto (follow system)";
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COL_CARD);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), COL_BORDER);
        row.setBackground(bg);
        row.setPadding(dp(18), dp(16), dp(16), dp(16));
        row.setMinimumHeight(dp(72));
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText("Theme");
        t.setTextColor(COL_TEXT);
        t.setTextSize(17);
        row.addView(t);
        TextView s = new TextView(this);
        s.setText(sub);
        mThemeSubtitle = s;
        s.setTextColor(COL_TEXT2);
        s.setTextSize(13);
        s.setPadding(0, dp(2), 0, 0);
        row.addView(s);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> showThemeChooser(dialog));
        return row;
    }

    private void showThemeChooser(final Dialog settingsDialog) {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(COL_BASE);
        boxBg.setCornerRadius(dp(18));
        box.setBackground(boxBg);
        box.setPadding(dp(22), dp(18), dp(22), dp(18));
        TextView title = new TextView(this);
        title.setText("Theme");
        title.setTextColor(COL_TEXT);
        title.setTextSize(19);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, 0, dp(10));
        box.addView(title);
        final String[] keys = {"auto", "dark", "light"};
        final String[] names = {"Auto (follow system)", "Dark", "Light"};
        for (int i = 0; i < keys.length; i++) {
            final int idx = i;
            TextView opt = new TextView(this);
            opt.setText(names[i]);
            opt.setTextColor(COL_TEXT);
            opt.setTextSize(16);
            opt.setPadding(dp(12), dp(14), dp(12), dp(14));
            opt.setMinimumHeight(dp(48));
            opt.setGravity(Gravity.CENTER_VERTICAL);
            box.addView(opt);
            opt.setOnClickListener(v -> {
                mPendingTheme = keys[idx];
                updateThemeRowSubtitle();
                dialog.dismiss();
            });
        }
        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int dlgWidth = (int) (getResources().getDisplayMetrics().widthPixels * 0.90f);
            w.setLayout(dlgWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }


    private View actionRow(String title, String subtitle, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COL_CARD);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), COL_BORDER);
        row.setBackground(bg);
        row.setPadding(dp(18), dp(16), dp(16), dp(16));
        row.setMinimumHeight(dp(72));
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(COL_TEXT);
        t.setTextSize(17);
        row.addView(t);
        TextView s = new TextView(this);
        s.setText(subtitle);
        s.setTextColor(COL_TEXT2);
        s.setTextSize(13);
        s.setPadding(0, dp(2), 0, 0);
        row.addView(s);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private View linkRow(Dialog dialog, String title, String subtitle, String url) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COL_CARD);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), COL_BORDER);
        row.setBackground(bg);
        row.setPadding(dp(18), dp(16), dp(16), dp(16));
        row.setMinimumHeight(dp(72));
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(COL_TEXT);
        t.setTextSize(17);
        row.addView(t);
        if (subtitle != null) {
            TextView s = new TextView(this);
            s.setText(subtitle);
            s.setTextColor(COL_TEXT2);
            s.setTextSize(13);
            s.setPadding(0, dp(2), 0, 0);
            row.addView(s);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> {
            dialog.dismiss();
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignored) {
            }
        });
        return row;
    }

    private TextView sectionLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(COL_ACCENT);
        label.setTextSize(13);
        label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        label.setLetterSpacing(0.08f);
        label.setPadding(dp(4), dp(10), 0, dp(8));
        return label;
    }

    private interface ToggleHandler {
        void onToggle(boolean checked);
    }

    private View settingRow(String key, String title, String subtitle,
            boolean checked, ToggleHandler handler) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable rowBg = new GradientDrawable();
        rowBg.setColor(COL_CARD);
        rowBg.setCornerRadius(dp(18));
        rowBg.setStroke(dp(1), COL_BORDER);
        row.setBackground(rowBg);
        row.setPadding(dp(18), dp(16), dp(16), dp(16));
        row.setMinimumHeight(dp(72));
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(COL_TEXT);
        label.setTextSize(17);
        texts.addView(label);
        if (subtitle != null) {
            TextView sub = new TextView(this);
            sub.setText(subtitle);
            sub.setTextColor(COL_TEXT2);
            sub.setTextSize(13);
            sub.setPadding(0, dp(2), 0, 0);
            texts.addView(sub);
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(texts, tlp);

        Switch sw = new Switch(this);
        mSettingSwitches.put(key, sw);
        sw.setShowText(false);
        sw.setSwitchMinWidth(dp(54));
        sw.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Color.WHITE, COL_TEXT2}));
        {
            GradientDrawable on = new GradientDrawable();
            on.setColor(COL_ACCENT);
            on.setCornerRadius(dp(15));
            on.setSize(dp(54), dp(30));
            GradientDrawable off = new GradientDrawable();
            off.setColor((COL_TEXT2 & 0x00FFFFFF) | 0x66000000);
            off.setCornerRadius(dp(15));
            off.setSize(dp(54), dp(30));
            android.graphics.drawable.StateListDrawable track =
                    new android.graphics.drawable.StateListDrawable();
            track.addState(new int[]{android.R.attr.state_checked}, on);
            track.addState(new int[]{}, off);
            sw.setTrackDrawable(track);
            sw.setTrackTintList(null);
        }
        sw.setOnCheckedChangeListener((button, isChecked) -> handler.onToggle(isChecked));
        row.addView(sw);

        sw.setChecked(checked);
        row.setOnClickListener(v -> sw.toggle());

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(row);
        wrap.setPadding(0, 0, 0, dp(10));
        return wrap;
    }

    // --- Activity plumbing ------------------------------------------------

    private void applyImmersive() {
        Window w = getWindow();
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        w.setStatusBarColor(COL_BASE);
        w.setNavigationBarColor(COL_BASE);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    public void onBackPressed() {
        if (mCustomView != null) {
            mChrome.onHideCustomView();
            return;
        }
        if (mWeb.canGoBack()) {
            mWeb.goBack();
        } else {
            moveTaskToBack(true);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        mWeb.saveState(outState);
    }


    // --- Background playback ---

    // Permissions Background playback needs: notifications, then Unrestricted battery use.
    private void askBgPermissions() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 71);
            return;
        }
        askBattery();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 71) askBattery();
    }

    private void askBattery() {
        try {
            android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) return;
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        MediaNotif.bgMode = mPrefs != null && mPrefs.getBoolean("bgplay", false);
        if (mPrefs != null && mPrefs.getBoolean("bgplay", false) && !isFinishing()) {
            try {
                startForegroundService(new Intent(this, PlaybackService.class));
            } catch (Exception e) {
                ErrLog.log("bgplay", "service start failed: " + e);
            }
        }
        // Persist cookies (sign-in) without pausing the page.
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onResume() {
        super.onResume();
        MediaNotif.bgMode = false;
        if (MediaNotif.active) MediaNotif.sync(this);
        else stopService(new Intent(this, PlaybackService.class));
        // Returning from the unknown-apps permission screen: if an install was
        // waiting, UpdateManager launches the system installer directly, once.
        UpdateManager.get(this).onHostResume(this);
        scheduleGearRetries();
    }

    /** Re-runs the gear injection a few times; the JS guards against duplicates. */
    private void scheduleGearRetries() {
        if (mWeb == null) return;
        for (int d : new int[]{1500, 5000, 12000}) {
            mWeb.postDelayed(this::injectGear, d);
        }
    }

    @Override
    protected void onDestroy() {
        MediaNotif.active = false;
        MediaNotif.playing = false;
        MediaNotif.bgMode = false;
        MediaNotif.ctl = null;
        MediaNotif.sync(this);
        if (mWeb != null) {
            ViewGroup parent = (ViewGroup) mWeb.getParent();
            if (parent != null) {
                parent.removeView(mWeb);
            }
            mWeb.destroy();
        }
        super.onDestroy();
    }

    private void logPreviousExits() {
        // Native/child-process crashes bypass the Java crash handler; on the
        // next launch, ApplicationExitInfo (API 30+) still tells us what died.
        if (android.os.Build.VERSION.SDK_INT < 30) {
            return;
        }
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            java.util.List<android.app.ApplicationExitInfo> exits =
                    am.getHistoricalProcessExitReasons(getPackageName(), 0, 5);
            for (android.app.ApplicationExitInfo info : exits) {
                ErrLog.log("exit", "reason=" + info.getReason() + " status="
                        + info.getStatus() + " process=" + info.getProcessName()
                        + " importance=" + info.getImportance()
                        + (info.getDescription() != null ? " desc=" + info.getDescription() : ""));
                try {
                    java.io.InputStream trace = info.getTraceInputStream();
                    if (trace != null) {
                        byte[] buf = new byte[700];
                        int n = trace.read(buf);
                        trace.close();
                        if (n > 0) {
                            ErrLog.log("trace", new String(buf, 0, n, "UTF-8"));
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // --- Check for updates -------------------------------------------------
    // The dialog only renders UpdateManager's process-wide state: closing it
    // never cancels a download and reopening it never restarts one.

    private String installedVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    private String currentVersionForUpdate() {
        String fake = getIntent().getStringExtra("tubify_fake_version");
        if (fake != null) return fake;
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    private void showUpdateDialog() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COL_BASE);
        bg.setCornerRadius(dp(24));
        box.setBackground(bg);
        box.setPadding(dp(24), dp(22), dp(24), dp(18));

        TextView title = new TextView(this);
        title.setText("Check updates");
        title.setTextColor(COL_TEXT);
        title.setTextSize(20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        box.addView(title);

        final TextView status = new TextView(this);
        status.setTextColor(COL_TEXT2);
        status.setTextSize(15);
        status.setPadding(0, dp(12), 0, dp(8));
        box.addView(status);

        final android.widget.ProgressBar bar = new android.widget.ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setVisibility(View.GONE);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(COL_ACCENT));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        blp.topMargin = dp(10);
        box.addView(bar, blp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        buttons.setPadding(0, dp(16), 0, 0);
        final TextView action = new TextView(this);
        action.setTextColor(COL_ACCENT);
        action.setTextSize(16);
        action.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        action.setPadding(dp(18), dp(10), dp(10), dp(10));
        action.setMinimumHeight(dp(48));
        action.setGravity(Gravity.CENTER);
        action.setVisibility(View.GONE);
        TextView close = new TextView(this);
        close.setText("Close");
        close.setTextColor(COL_TEXT);
        close.setTextSize(16);
        close.setPadding(dp(18), dp(10), dp(10), dp(10));
        close.setMinimumHeight(dp(48));
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> d.dismiss());
        buttons.addView(action);
        buttons.addView(close);
        // Fallback for any failed update step: the page where the newest APK can be downloaded by hand.
        final TextView page = new TextView(this);
        page.setText("Open download page");
        page.setTextColor(COL_ACCENT);
        page.setTextSize(16);
        page.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        page.setPadding(dp(18), dp(10), dp(10), dp(10));
        page.setMinimumHeight(dp(48));
        page.setGravity(Gravity.CENTER);
        page.setVisibility(View.GONE);
        page.setOnClickListener(v -> UpdateChecker.openDownloadPage(MainActivity.this));
        buttons.addView(page, 0);
        box.addView(buttons);

        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int dlgWidth = (int) (getResources().getDisplayMetrics().widthPixels * 0.90f);
            w.setLayout(dlgWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        final UpdateManager um = UpdateManager.get(this);
        UpdateManager.slowDownloadForTesting = getIntent().hasExtra("tubify_slow_download");
        final boolean[] autoLaunched = {false};
        final UpdateManager.Listener listener = () -> {
            String t = um.getTag() == null ? "" : um.getTag();
            if (um.getState() != UpdateManager.State.READY) autoLaunched[0] = false;
            boolean needPerm = um.getState() == UpdateManager.State.NEED_PERMISSION;
            title.setText(needPerm ? "Allow installation" : "Check updates");
            close.setText(needPerm ? "Cancel" : "Close");
            boolean err = um.getState() == UpdateManager.State.ERROR;
            page.setVisibility(err ? View.VISIBLE : View.GONE);
            // Same button style in every update state: main action filled, the rest framed, stacked full width.
            UpdateManager.State stt = um.getState();
            boolean mainFilled = err || stt == UpdateManager.State.AVAILABLE
                    || stt == UpdateManager.State.READY || stt == UpdateManager.State.NEED_PERMISSION;
            TextView main = err ? page : action;
            buttons.removeAllViews();
            buttons.setOrientation(LinearLayout.VERTICAL);
            TextView[] bs = err ? new TextView[]{page, action, close} : new TextView[]{action, close};
            for (int i = 0; i < bs.length; i++) {
                TextView b = bs[i];
                buttons.addView(b);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
                if (i > 0) lp.topMargin = dp(8);
                b.setLayoutParams(lp);
                b.setGravity(Gravity.CENTER);
                b.setPadding(dp(18), dp(10), dp(18), dp(10));
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(24));
                boolean filled = mainFilled && b == main;
                g.setColor(filled ? COL_ACCENT : Color.TRANSPARENT);
                if (!filled) g.setStroke(dp(1), COL_TEXT2);
                b.setBackground(g);
                b.setTextColor(filled ? COL_BASE : (b == close ? COL_TEXT : COL_ACCENT));
            }
            switch (um.getState()) {
                case IDLE:
                case CHECKING:
                    status.setText("Checking for updates...");
                    bar.setVisibility(View.GONE);
                    action.setVisibility(View.GONE);
                    break;
                case LATEST:
                    status.setText("You are on the latest version");
                    bar.setVisibility(View.GONE);
                    action.setVisibility(View.GONE);
                    break;
                case AVAILABLE: {
                    status.setText("A new version is available");
                    bar.setVisibility(View.GONE);
                    action.setText("Download");
                    action.setVisibility(View.VISIBLE);
                    action.setOnClickListener(v -> um.startDownload());
                    break;
                }
                case DOWNLOADING:
                    bar.setVisibility(View.VISIBLE);
                    bar.setProgress(um.getPercent());
                    status.setText("Downloading update... " + um.getPercent() + "%");
                    action.setText("Cancel");
                    action.setVisibility(View.VISIBLE);
                    action.setOnClickListener(v -> um.cancelDownload());
                    break;
                case READY:
                    bar.setVisibility(View.GONE);
                    status.setText("Ready to install");
                    action.setText("Install");
                    action.setVisibility(View.VISIBLE);
                    action.setOnClickListener(v -> um.onInstallClicked(MainActivity.this));
                    // No separate "ready" step: after the download, go straight to Android's installer.
                    if (!autoLaunched[0]) {
                        autoLaunched[0] = true;
                        um.autoInstallAfterDownload(MainActivity.this);
                    }
                    break;
                case NEED_PERMISSION:
                    bar.setVisibility(View.GONE);
                    status.setText("To install the update, allow Tubify to install other apps. Open Settings?");
                    action.setText("Open Settings");
                    action.setVisibility(View.VISIBLE);
                    action.setOnClickListener(v -> um.onInstallClicked(MainActivity.this));
                    break;
                case ERROR:
                    bar.setVisibility(View.GONE);
                    status.setText(um.wasDownloadError()
                            ? "Download failed. Check your connection and try again."
                            : "Could not check for updates. Check your connection and try again.");
                    action.setText("Retry");
                    action.setVisibility(View.VISIBLE);
                    action.setOnClickListener(v -> {
                        if (um.wasDownloadError()) {
                            um.startDownload();
                        } else {
                            um.startCheck(currentVersionForUpdate());
                        }
                    });
                    break;
            }
        };
        d.setOnDismissListener(di -> um.removeListener(listener));
        d.show();
        um.addListener(listener);
        um.startCheck(currentVersionForUpdate());
    }

}
