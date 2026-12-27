package com.ayoub.teleboxplayer;

import android.annotation.SuppressLint;
import android.app.UiModeManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends ComponentActivity {

    static final String UA =
            "Mozilla/5.0 (Linux; Android 13; TV) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0 Mobile Safari/537.36";

    private static final String PREFS_NAME = "telebox";
    private static final String LOGIN_URL = "https://www.linkbox.to/admin/account";
    private static final int MAX_HTTP_BYTES = 8_000_000;
    private static final int TV_TEXT_ZOOM = 100;

    private static final Pattern MEDIA_PATTERN = Pattern.compile(
            "\\.(m3u8|mpd|mp4|mkv|webm|mov)(\\?|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TELEBOX_HOST_PATTERN = Pattern.compile(
            "nuplink|linkbox|telebox|lbx\\.|aht\\.", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTTP_LINK_PATTERN = Pattern.compile("https?://\\S+");

    /** Collects the session/API tokens the signed-in site shows or stores. */
    private static final String FIND_TOKEN_JS =
            "(function(){try{var keys=[],cands=[],best='',src='';"
            + "var txt=(document.body&&document.body.innerText)||'';"
            + "var m=txt.match(/\\bToken\\s*[:\\n\\t ]\\s*([A-Za-z0-9_\\-]{10,64})/);"
            + "if(m&&!/^copy$/i.test(m[1])){best=m[1];src='page';cands.push({k:'page',v:m[1]});}"
            + "function look(k,v,d){if(d>4||v==null)return;"
            + " if(typeof v==='string'){var t=v.trim();"
            + "  if((t[0]==='{'||t[0]==='[')&&d<4){try{look(k,JSON.parse(t),d+1);}catch(e){}return;}"
            + "  if(/^(t|sid)$|token|auth|session|logkey/i.test(k)&&/^[A-Za-z0-9._\\-]{10,300}$/.test(t)&&/[A-Za-z]/.test(t)"
            + "   &&cands.length<10&&!cands.some(function(c){return c.v===t;})){cands.push({k:k,v:t});if(!best){best=t;src='storage';}}return;}"
            + " if(typeof v==='object'){for(var x in v){look(x,v[x],d+1);}}}"
            + "[localStorage,sessionStorage].forEach(function(s){for(var i=0;i<s.length;i++){var k=s.key(i);keys.push(k);look(k,s.getItem(k),0);}});"
            + "document.cookie.split(';').forEach(function(c){var p=c.split('=');var k=(p.shift()||'').trim();keys.push('cookie:'+k);"
            + " look(k,decodeURIComponent(p.join('=')),0);});"
            + "return JSON.stringify({token:best,src:src,keys:keys,cands:cands});}catch(e){return JSON.stringify({token:'',keys:[String(e)],cands:[]});}})()";

    /** Injects TV-friendly centered layout & D-pad focus styles into third-party login pages. */
    private static final String TV_LOGIN_FIX_JS =
            "(function(){try{"
            + "if(!document.getElementById('oe_tv_login_css')){"
            + "  var st=document.createElement('style');st.id='oe_tv_login_css';"
            + "  st.textContent="
            + "    'html,body{background:#0B0E14!important;min-height:100%!important;overflow-x:hidden!important;overflow-y:auto!important;margin:0!important;padding:0!important;}'"
            + "   +'body{display:flex!important;flex-direction:column!important;align-items:center!important;justify-content:flex-start!important;padding:24px 20px 140px!important;box-sizing:border-box!important;}'"
            + "   +'form,[class*=\"login\" i],[class*=\"auth\" i],[class*=\"account\" i],[class*=\"sign\" i]{max-width:540px!important;width:100%!important;margin-left:auto!important;margin-right:auto!important;box-sizing:border-box!important;}'"
            + "   +'[style*=\"position: fixed\"],footer{position:relative!important;}'"
            + "   +'input,button,select,a{font-size:17px!important;min-height:46px!important;box-sizing:border-box!important;}'"
            + "   +'input:focus,button:focus,a:focus,select:focus{outline:3px solid #60A5FA!important;outline-offset:2px!important;box-shadow:0 0 0 4px rgba(61,139,255,.35)!important;}'"
            + "   +'button[type=\"submit\"],[class*=\"submit\" i],[class*=\"btn\" i]{position:relative!important;z-index:2!important;margin-top:10px!important;}';"
            + "  (document.head||document.documentElement).appendChild(st);"
            + "}"
            + "if(!window.__oeTvFocusBound){"
            + "  window.__oeTvFocusBound=true;"
            + "  document.addEventListener('focusin',function(e){"
            + "    try{var el=e.target;if(el&&el.scrollIntoView){setTimeout(function(){el.scrollIntoView({behavior:'smooth',block:'center'});},120);}}catch(_){}"
            + "  },true);"
            + "}"
            + "var vp=document.querySelector('meta[name=\"viewport\"]');"
            + "if(!vp){vp=document.createElement('meta');vp.name='viewport';(document.head||document.documentElement).appendChild(vp);}"
            + "vp.content='width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no';"
            + "}catch(e){}})()";

    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());

    private FrameLayout root;
    private WebView web;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private LinearLayout loginPanel;
    private WebView loginWeb;
    private LinearLayout sniffPanel;
    private WebView sniffWeb;
    private volatile boolean sniffDone;
    private String pendingShared;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0B0E14"));

        web = new WebView(this);
        configureWebView(web, true);
        web.setBackgroundColor(Color.parseColor("#0B0E14"));
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith("file:///android_asset/")) return false;
                if (isHttpUrl(url)) {
                    openInBrowserFallback(url);
                }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customCallback = callback;
                root.addView(view, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                web.setVisibility(View.GONE);
                setFullscreenUi(true);
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            }

            @Override
            public void onHideCustomView() {
                exitFullscreen();
            }
        });

        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        web.requestFocus();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBackNavigation();
            }
        });

        pendingShared = extractShared(getIntent());
        web.loadUrl("file:///android_asset/index.html");
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView target, boolean autoplayAllowed) {
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(target, true);

        WebSettings s = target.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setTextZoom(TV_TEXT_ZOOM);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(!autoplayAllowed);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setUserAgentString(UA);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
    }

    private boolean isAlive() {
        return !isFinishing() && !isDestroyed();
    }

    private void evalJs(String js) {
        if (isAlive() && web != null) {
            web.evaluateJavascript(js, null);
        }
    }

    private boolean isHttpUrl(String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(Locale.US);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private boolean isTvDevice() {
        UiModeManager uiModeManager = (UiModeManager) getSystemService(Context.UI_MODE_SERVICE);
        return uiModeManager != null && uiModeManager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    private void openInBrowserFallback(String url) {
        if (!isHttpUrl(url)) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) { }
    }

    private LinearLayout createOverlayBar(String message, Runnable onReload, Runnable onClose) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor("#141923"));
        int padH = dp(20);
        int padV = dp(12);
        bar.setPadding(padH, padV, padH, padV);

        TextView label = new TextView(this);
        label.setText(message);
        label.setTextColor(Color.parseColor("#F1F5F9"));
        label.setTextSize(15);
        bar.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (onReload != null) {
            Button reload = new Button(this);
            reload.setText("Reload");
            reload.setAllCaps(false);
            reload.setTextColor(Color.parseColor("#F1F5F9"));
            reload.setBackgroundResource(R.drawable.tv_focus_btn);
            reload.setFocusable(true);
            reload.setPadding(dp(16), 0, dp(16), 0);
            reload.setOnClickListener(v -> onReload.run());
            LinearLayout.LayoutParams rlParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
            rlParams.setMarginEnd(dp(10));
            bar.addView(reload, rlParams);
        }

        Button close = new Button(this);
        close.setText(R.string.action_close);
        close.setAllCaps(false);
        close.setTextColor(Color.WHITE);
        close.setBackgroundResource(R.drawable.tv_focus_btn_primary);
        close.setFocusable(true);
        close.setPadding(dp(20), 0, dp(20), 0);
        close.setOnClickListener(v -> onClose.run());
        bar.addView(close, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)));

        return bar;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void showLogin() {
        if (!isAlive() || loginPanel != null) return;

        loginPanel = new LinearLayout(this);
        loginPanel.setOrientation(LinearLayout.VERTICAL);
        loginPanel.setBackgroundColor(Color.parseColor("#0B0E14"));

        LinearLayout bar = createOverlayBar(
                getString(R.string.login_banner),
                () -> {
                    if (loginWeb != null) loginWeb.reload();
                },
                () -> checkLogin(true)
        );
        loginPanel.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        loginWeb = new WebView(this);
        configureWebView(loginWeb, false);
        loginWeb.setBackgroundColor(Color.parseColor("#0B0E14"));
        loginWeb.setFocusable(true);
        loginWeb.setFocusableInTouchMode(true);
        loginWeb.setWebChromeClient(new WebChromeClient());
        loginWeb.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageCommitVisible(WebView view, String url) {
                view.evaluateJavascript(TV_LOGIN_FIX_JS, null);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(TV_LOGIN_FIX_JS, null);
                CookieManager.getInstance().flush();
                main.postDelayed(() -> {
                    if (loginWeb == view && isAlive()) {
                        view.evaluateJavascript(TV_LOGIN_FIX_JS, null);
                        checkLogin(false);
                    }
                }, 1200);
            }
        });
        loginPanel.addView(loginWeb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(loginPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loginWeb.loadUrl(LOGIN_URL);
        loginWeb.requestFocus();
    }

    private void checkLogin(boolean closing) {
        if (!isAlive() || loginWeb == null) return;
        loginWeb.evaluateJavascript(FIND_TOKEN_JS, raw -> {
            if (!isAlive()) return;
            String token = "";
            String keys = "";
            String src = "";
            String cands = "[]";
            try {
                String json = new JSONArray("[" + raw + "]").getString(0);
                JSONObject o = new JSONObject(json);
                token = o.optString("token", "");
                src = o.optString("src", "");
                if (o.optJSONArray("cands") != null) {
                    cands = o.optJSONArray("cands").toString();
                }
                keys = o.optJSONArray("keys") == null ? "" : o.optJSONArray("keys").toString();
            } catch (Exception ignored) { }

            if (!closing && !"page".equals(src)) token = "";
            if (!token.isEmpty()) {
                CookieManager.getInstance().flush();
                prefs().edit().putString("token", token).putString("tokens", cands).apply();
                hideLogin();
                evalJs("window.onLogin && window.onLogin(" + JSONObject.quote(token) + ")");
                Toast.makeText(this, R.string.msg_signed_in, Toast.LENGTH_SHORT).show();
            } else if (closing) {
                CookieManager.getInstance().flush();
                hideLogin();
                evalJs("window.onLoginFailed && window.onLoginFailed(" + JSONObject.quote(keys) + ")");
            }
        });
    }

    private void hideLogin() {
        if (loginPanel == null) return;
        root.removeView(loginPanel);
        destroyWebView(loginWeb);
        loginWeb = null;
        loginPanel = null;
        if (web != null) web.requestFocus();
    }

    private void showSniff(String pageUrl) {
        if (!isAlive() || sniffPanel != null || !isHttpUrl(pageUrl)) return;
        sniffDone = false;

        sniffPanel = new LinearLayout(this);
        sniffPanel.setOrientation(LinearLayout.VERTICAL);
        sniffPanel.setBackgroundColor(Color.parseColor("#0B0E14"));

        LinearLayout bar = createOverlayBar(
                getString(R.string.sniff_banner),
                () -> {
                    if (sniffWeb != null) sniffWeb.reload();
                },
                this::hideSniff
        );
        sniffPanel.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        sniffWeb = new WebView(this);
        configureWebView(sniffWeb, false);
        sniffWeb.setFocusable(true);
        sniffWeb.setFocusableInTouchMode(true);
        sniffWeb.setWebChromeClient(new WebChromeClient());
        sniffWeb.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String u = request.getUrl().toString();
                if (!sniffDone && MEDIA_PATTERN.matcher(u).find() && TELEBOX_HOST_PATTERN.matcher(u).find()) {
                    sniffDone = true;
                    main.post(() -> {
                        if (!isAlive()) return;
                        hideSniff();
                        evalJs("window.onSniffed && window.onSniffed(" + JSONObject.quote(u) + ")");
                    });
                }
                return null;
            }
        });
        sniffPanel.addView(sniffWeb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(sniffPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sniffWeb.loadUrl(pageUrl);
        sniffWeb.requestFocus();
    }

    private void hideSniff() {
        if (sniffPanel == null) return;
        root.removeView(sniffPanel);
        destroyWebView(sniffWeb);
        sniffWeb = null;
        sniffPanel = null;
        if (web != null) web.requestFocus();
    }

    private void exitFullscreen() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        if (customCallback != null) customCallback.onCustomViewHidden();
        customCallback = null;
        if (web != null) web.setVisibility(View.VISIBLE);
        setFullscreenUi(false);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    @SuppressWarnings("deprecation")
    private void setFullscreenUi(boolean on) {
        View d = getWindow().getDecorView();
        if (on) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    private void handleBackNavigation() {
        if (customView != null) {
            exitFullscreen();
            return;
        }
        if (sniffPanel != null) {
            if (sniffWeb != null && sniffWeb.canGoBack()) sniffWeb.goBack();
            else hideSniff();
            return;
        }
        if (loginPanel != null) {
            if (loginWeb != null && loginWeb.canGoBack()) loginWeb.goBack();
            else checkLogin(true);
            return;
        }
        if (web == null) {
            finish();
            return;
        }
        web.evaluateJavascript("window.onAndroidBack ? window.onAndroidBack() : false", value -> {
            if (!isAlive()) return;
            if (!"true".equals(value)) {
                finish();
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String link = extractShared(intent);
        if (link != null) {
            evalJs("window.openShare && window.openShare(" + JSONObject.quote(link) + ")");
        }
    }

    private String extractShared(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return null;
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null) return null;
        Matcher m = HTTP_LINK_PATTERN.matcher(text);
        return m.find() ? m.group() : null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        if (loginWeb != null) loginWeb.onResume();
        if (sniffWeb != null) sniffWeb.onResume();
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        if (web != null) web.onPause();
        if (loginWeb != null) loginWeb.onPause();
        if (sniffWeb != null) sniffWeb.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        pool.shutdownNow();
        destroyWebView(loginWeb);
        loginWeb = null;
        destroyWebView(sniffWeb);
        sniffWeb = null;
        destroyWebView(web);
        web = null;
        super.onDestroy();
    }

    private void destroyWebView(WebView target) {
        if (target == null) return;
        try {
            ViewGroup parent = (ViewGroup) target.getParent();
            if (parent != null) parent.removeView(target);
            target.stopLoading();
            target.loadUrl("about:blank");
            target.setWebChromeClient(null);
            target.setWebViewClient(new WebViewClient());
            target.destroy();
        } catch (Exception ignored) { }
    }

    /** Methods callable from index.html as window.Native.* */
    final class Bridge {

        @JavascriptInterface
        public void fetch(final String id, final String url) {
            if (!isHttpUrl(url)) {
                main.post(() -> evalJs("window.__native(" + JSONObject.quote(id)
                        + ",{\"status\":0,\"error\":\"Blocked non-HTTP URL\"})"));
                return;
            }
            pool.execute(() -> {
                JSONObject res = new JSONObject();
                HttpURLConnection c = null;
                try {
                    String current = url.trim();
                    for (int hop = 0; hop < 8; hop++) {
                        if (!isHttpUrl(current)) {
                            throw new IllegalArgumentException("Blocked redirect to non-HTTP URL");
                        }
                        c = (HttpURLConnection) new URL(current).openConnection();
                        c.setInstanceFollowRedirects(false);
                        c.setConnectTimeout(15_000);
                        c.setReadTimeout(20_000);
                        c.setRequestProperty("User-Agent", UA);
                        c.setRequestProperty("Accept", "application/json, text/html, */*");
                        try {
                            String ck = CookieManager.getInstance().getCookie(current);
                            if (ck != null && !ck.isEmpty()) {
                                c.setRequestProperty("Cookie", ck);
                            }
                        } catch (Exception ignored) { }
                        int code = c.getResponseCode();
                        String loc = c.getHeaderField("Location");
                        if (code >= 300 && code < 400 && loc != null && !loc.isEmpty()) {
                            current = new URL(new URL(current), loc).toString();
                            c.disconnect();
                            c = null;
                            continue;
                        }
                        break;
                    }
                    if (c == null) throw new IllegalStateException("Too many redirects");
                    int code = c.getResponseCode();
                    InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    if (in != null) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0 && out.size() < MAX_HTTP_BYTES) {
                            out.write(buf, 0, n);
                        }
                        in.close();
                    }
                    res.put("status", code);
                    res.put("url", current);
                    res.put("body", out.toString("UTF-8"));
                } catch (Exception e) {
                    try {
                        res.put("status", 0);
                        res.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
                    } catch (Exception ignored) { }
                } finally {
                    if (c != null) c.disconnect();
                }
                final String js = "window.__native(" + JSONObject.quote(id) + "," + res + ")";
                main.post(() -> evalJs(js));
            });
        }

        @JavascriptInterface
        public void playVideo(final String playlistJson, final int startIndex, final String userAgent, final String headersJson, final boolean autoPlayNext) {
            main.post(() -> {
                if (!isAlive()) return;
                Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_PLAYLIST_JSON, playlistJson == null ? "[]" : playlistJson);
                intent.putExtra(PlayerActivity.EXTRA_START_INDEX, startIndex);
                intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, userAgent == null || userAgent.trim().isEmpty() ? UA : userAgent.trim());
                intent.putExtra(PlayerActivity.EXTRA_HEADERS_JSON, headersJson == null ? "" : headersJson);
                intent.putExtra(PlayerActivity.EXTRA_AUTOPLAY_NEXT, autoPlayNext);
                startActivity(intent);
            });
        }

        @JavascriptInterface
        public void playUrl(final String url, final String title) {
            if (!isHttpUrl(url)) return;
            main.post(() -> {
                if (!isAlive()) return;
                Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_URL, url.trim());
                intent.putExtra(PlayerActivity.EXTRA_TITLE, title == null ? "" : title);
                intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, UA);
                startActivity(intent);
            });
        }

        @JavascriptInterface
        public void openExternal(final String url, final String title) {
            if (!isHttpUrl(url)) return;
            main.post(() -> {
                if (!isAlive()) return;
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW);
                    i.setDataAndType(Uri.parse(url.trim()), "video/*");
                    i.putExtra("title", title == null ? "" : title);
                    startActivity(Intent.createChooser(i, getString(R.string.action_external)));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, R.string.no_external_player, Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void copy(final String text) {
            main.post(() -> {
                if (!isAlive()) return;
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("link", text == null ? "" : text));
                    Toast.makeText(MainActivity.this, R.string.msg_link_copied, Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void toast(final String text) {
            main.post(() -> {
                if (isAlive() && text != null) {
                    Toast.makeText(MainActivity.this, text, Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void login() {
            main.post(MainActivity.this::showLogin);
        }

        @JavascriptInterface
        public String getToken() {
            return prefs().getString("token", "");
        }

        @JavascriptInterface
        public void setToken(String t) {
            prefs().edit().putString("token", t == null ? "" : t.trim()).apply();
        }

        @JavascriptInterface
        public String getTokens() {
            return prefs().getString("tokens", "[]");
        }

        @JavascriptInterface
        public void sniff(final String pageUrl) {
            if (!isHttpUrl(pageUrl)) return;
            main.post(() -> showSniff(pageUrl.trim()));
        }

        @JavascriptInterface
        public void logout() {
            prefs().edit().remove("token").remove("tokens").apply();
            main.post(() -> {
                CookieManager.getInstance().removeAllCookies(null);
                CookieManager.getInstance().flush();
                WebStorage.getInstance().deleteOrigin("https://www.linkbox.to");
            });
        }

        @JavascriptInterface
        public boolean isTv() {
            return isTvDevice();
        }

        @JavascriptInterface
        public String takeSharedLink() {
            String s = pendingShared;
            pendingShared = null;
            return s == null ? "" : s;
        }
    }
}
