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
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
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
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends ComponentActivity {

    /** Standard modern Android Chrome UA for API/login compatibility. */
    static final String UA =
            "Mozilla/5.0 (Linux; Android 13; TV) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/128.0.0.0 Mobile Safari/537.36";

    /** Modern Desktop Chrome UA for the sniffer WebView to prevent mobile linkbox:// redirects. */
    static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/128.0.0.0 Safari/537.36";

    private static final String PREFS_NAME = "telebox";
    private static final String LOGIN_URL = "https://www.linkbox.to/admin/account";
    private static final String FALLBACK_WEB_HOST = "https://www.linkbox.to";
    private static final int MAX_HTTP_BYTES = 8_000_000;
    private static final int TV_TEXT_ZOOM = 100;

    public static final String EXTRA_AUTO_EXTRACT_URL = "auto_extract_url";
    public static final String EXTRA_AUTO_EXTRACT_TITLE = "auto_extract_title";
    private static final long SILENT_EXTRACT_MULTI_TIMEOUT_MS = 32_000L;
    private static final long CANDIDATE_STALL_MS = 7_500L;
    private static final long AUTO_CLICK_INTERVAL_MS = 1_500L;

    private static final Pattern UNIVERSAL_MEDIA_EXT_PATTERN = Pattern.compile(
            "\\.(m3u8|mpd|mp4|m4v|mkv|avi|mov|webm|ts|flv)(\\?|#|$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIVERSAL_MEDIA_HINT_PATTERN = Pattern.compile(
            "([?&](ht|type|mime|content[-_]?type)=video(?:\\/|%2f|[_-])"
                    + "|[?&]format=(m3u8|mp4|mpd|mkv|webm|flv|ts)"
                    + "|\\/(stream|play|video|hls|dash|live|pool\\/pub)\\/)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NON_VIDEO_EXT_PATTERN = Pattern.compile(
            "\\.(jpe?g|png|webp|gif|svg|ico|bmp|css|m?js|map|json|xml|txt|html?|php|aspx?|woff2?|ttf|otf|eot|pdf|zip|rar|7z|wasm)(\\?|#|$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SKIP_HOST_OR_PATH_PATTERN = Pattern.compile(
            "doubleclick|googlesyndication|adservice|adsystem|popads|analytics|tracking|pixel|beacon|telemetry|avatar|thumb|poster|cover|banner|logo|icon|sprite|x-image-process|eo-img|\\/image\\/",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SKIP_API_PATH_PATTERN = Pattern.compile(
            "\\/api\\/", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTTP_LINK_PATTERN = Pattern.compile("https?://\\S+");
    private static final Pattern FALLBACK_URL_PATTERN = Pattern.compile(
            "S\\.browser_fallback_url=([^;]+)", Pattern.CASE_INSENSITIVE);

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

    /**
     * Injected into the sniffer WebView to:
     * 1) Stop linkbox:// / intent:// redirects triggered by JavaScript window.open.
     * 2) Add clear D-pad focus rings on remote-navigable controls.
     * 3) Report media stream URLs discovered via fetch(), XMLHttpRequest, or <video>.
     */
    private static final String TV_SNIFF_HOOK_JS =
            "(function(){try{"
            + "if(!document.getElementById('oe_tv_sniff_css')){"
            + "  var st=document.createElement('style');st.id='oe_tv_sniff_css';"
            + "  st.textContent='a:focus,button:focus,input:focus,[role=\"button\"]:focus,video:focus{outline:3px solid #60A5FA!important;outline-offset:2px!important;box-shadow:0 0 0 4px rgba(61,139,255,.35)!important;}';"
            + "  (document.head||document.documentElement).appendChild(st);"
            + "}"
            + "if(window.__oeSniffHooked)return;window.__oeSniffHooked=true;"
            + "window.__oeJsonHits=window.__oeJsonHits||0;"
            + "window.__oeLastApiPath=window.__oeLastApiPath||'';"
            + "var MEDIA_EXT_RE=/\\.(m3u8|mpd|mp4|m4v|mkv|avi|mov|webm|ts|flv)(\\?|#|$)/i;"
            + "var MEDIA_HINT_RE=/([?&](ht|type|mime|content[-_]?type)=video(?:\\/|%2f|[_-])|[?&]format=(m3u8|mp4|mpd|mkv|webm|flv|ts)|\\/(stream|play|video|hls|dash|live|pool\\/pub)\\/)/i;"
            + "var SKIP_EXT_RE=/\\.(jpe?g|png|webp|gif|svg|ico|bmp|css|m?js|map|json|xml|txt|html?|php|aspx?|woff2?|ttf|otf|eot|pdf|zip|rar|7z|wasm)(\\?|#|$)/i;"
            + "var SKIP_AD_RE=/doubleclick|googlesyndication|adservice|adsystem|popads|analytics|tracking|pixel|beacon|telemetry|avatar|thumb|poster|cover|banner|logo|icon|sprite|x-image-process|eo-img|\\/image\\//i;"
            + "var SKIP_API_RE=/\\/api\\//i;"
            + "var VIDEO_MIME_RE=/^(video\\/|application\\/vnd\\.apple\\.mpegurl|application\\/x-mpegurl|application\\/dash\\+xml)/i;"
            + "var VIDEO_KEY_RE=/^(url|play_?url|download_?url|down_?url|dlink|video_?url|stream_?url|file_?url|media_?url|origin_?url|src|m3u8|hls|mpd|dash|mp4|hd|sd|ld|play|link)$/i;"
            + "var BASE_HOST_KEY_RE=/^(domain|host|cdn|cdn_?host|cdn_?url|base_?url|server|origin)$/i;"
            + "var SKIP_KEY_RE=/cover|avatar|thumb|poster|icon|image|img|pic|photo|logo|banner/i;"
            + "function normUrl(u){if(!u||typeof u!=='string')return '';u=u.trim();if(u.indexOf('//')===0)return 'https:'+u;return u;}"
            + "function safeOrigin(u){try{var m=String(u||'').match(/^(https?:\\/\\/[^/]+)/i);return m?m[1]:location.origin;}catch(_){return location.origin;}}"
            + "function safePath(u){try{return new URL(String(u||''),location.href).pathname||'';}catch(_){return String(u||'').split('?')[0].slice(0,80);}}"
            + "function report(raw,mime,fromJson){try{"
            + "  var u=normUrl(raw);"
            + "  if(!u||/^blob:/i.test(u)||!/^https?:\\/\\//i.test(u))return false;"
            + "  var m=String(mime||'').split(';')[0].trim().toLowerCase();"
            + "  var mimeOk=VIDEO_MIME_RE.test(m);"
            + "  if(SKIP_AD_RE.test(u))return false;"
            + "  if(!mimeOk&&(SKIP_EXT_RE.test(u)||SKIP_API_RE.test(u)))return false;"
            + "  if(mimeOk||MEDIA_EXT_RE.test(u)||MEDIA_HINT_RE.test(u)){"
            + "    if(fromJson)window.__oeJsonHits=(window.__oeJsonHits||0)+1;"
            + "    if(window.SniffBridge&&SniffBridge.reportMedia){"
            + "      SniffBridge.reportMedia(u,location.href,document.title||'',m);"
            + "    }"
            + "    return true;"
            + "  }"
            + "}catch(_){}return false;}"
            + "function scanJsonForMedia(rawObj,fallbackBase){try{"
            + "  var budget=450;var base=fallbackBase||location.origin;"
            + "  function findBase(o,d){if(!o||typeof o!=='object'||d>5||budget<=0)return '';"
            + "    for(var k in o){if(budget--<=0)return '';var v=o[k];"
            + "      if(typeof v==='string'&&BASE_HOST_KEY_RE.test(k)&&/^(https?:)?\\/\\//i.test(v.trim())){return normUrl(v).replace(/\\/+$/,'');}"
            + "      if(v&&typeof v==='object'){var r=findBase(v,d+1);if(r)return r;}}return '';}"
            + "  var detected=findBase(rawObj,0);if(detected)base=detected;"
            + "  budget=450;"
            + "  function walk(o,d,pkey){if(o==null||d>8||budget--<=0)return;"
            + "    if(typeof o==='string'){var s=o.trim();if(!s||s.length>4096)return;"
            + "      if(SKIP_KEY_RE.test(pkey||''))return;"
            + "      var cand=s;"
            + "      if(cand.indexOf('//')===0)cand='https:'+cand;"
            + "      else if(cand.charAt(0)==='/'&&(MEDIA_EXT_RE.test(cand)||MEDIA_HINT_RE.test(cand)))cand=base+cand;"
            + "      if(/^https?:\\/\\//i.test(cand)&&(VIDEO_KEY_RE.test(pkey||'')||MEDIA_EXT_RE.test(cand)||MEDIA_HINT_RE.test(cand))){"
            + "        report(cand,'',true);}"
            + "      return;}"
            + "    if(Array.isArray(o)){for(var i=0;i<o.length&&i<100;i++)walk(o[i],d+1,pkey);return;}"
            + "    if(typeof o==='object'){for(var k in o){if(SKIP_KEY_RE.test(k))continue;walk(o[k],d+1,k);}}}"
            + "  walk(rawObj,0,'');"
            + "}catch(_){}}"
            + "function tryScanJsonText(txt,reqUrl){try{"
            + "  if(!txt||typeof txt!=='string'||txt.length>1500000)return;"
            + "  var t=txt.trim();if(!t||(t.charAt(0)!=='{'&&t.charAt(0)!=='['))return;"
            + "  window.__oeLastApiPath=safePath(reqUrl);"
            + "  var obj=JSON.parse(t);"
            + "  scanJsonForMedia(obj,safeOrigin(reqUrl));"
            + "}catch(_){}}"
            + "var origOpen=window.open;"
            + "window.open=function(u){try{if(typeof u==='string'&&!/^https?:\\/\\//i.test(u)&&!u.startsWith('/'))return null;}catch(_){}"
            + "  return origOpen?origOpen.apply(window,arguments):null;};"
            + "if(window.fetch){var origFetch=window.fetch;window.fetch=function(input){"
            + "  var u='';try{u=typeof input==='string'?input:(input&&input.url)||'';report(u,'',false);}catch(_){}"
            + "  var p=origFetch.apply(this,arguments);"
            + "  try{if(p&&p.then){p.then(function(res){try{"
            + "    if(!res)return;var ru=res.url||u;"
            + "    var ct=(res.headers&&res.headers.get('content-type'))||'';"
            + "    if(ct)report(ru,ct,false);"
            + "    if(res.ok&&/json/i.test(ct)&&res.clone){"
            + "      res.clone().text().then(function(txt){tryScanJsonText(txt,ru);}).catch(function(){});"
            + "    }"
            + "  }catch(_){}}).catch(function(){});}}catch(_){}"
            + "  return p;};}"
            + "if(window.XMLHttpRequest){"
            + "  var origXhrOpen=XMLHttpRequest.prototype.open;"
            + "  var origXhrSend=XMLHttpRequest.prototype.send;"
            + "  XMLHttpRequest.prototype.open=function(m,u){try{this.__oeUrl=String(u||'');report(this.__oeUrl,'',false);}catch(_){}return origXhrOpen.apply(this,arguments);};"
            + "  XMLHttpRequest.prototype.send=function(){try{var self=this;"
            + "    this.addEventListener('readystatechange',function(){try{if(self.readyState>=2){var ct=self.getResponseHeader('content-type');if(ct)report(self.responseURL||self.__oeUrl,ct,false);}}catch(_){}});"
            + "    this.addEventListener('load',function(){try{"
            + "      var ru=self.responseURL||self.__oeUrl;"
            + "      var ct=self.getResponseHeader('content-type')||'';"
            + "      if(ct)report(ru,ct,false);"
            + "      if(/json/i.test(ct)){"
            + "        if((!self.responseType||self.responseType==='text')&&self.responseText&&self.responseText.length<1500000){"
            + "          tryScanJsonText(self.responseText,ru);"
            + "        }else if(self.responseType==='json'&&self.response){"
            + "          window.__oeLastApiPath=safePath(ru);"
            + "          scanJsonForMedia(self.response,safeOrigin(ru));"
            + "        }"
            + "      }"
            + "    }catch(_){}});}catch(_){}return origXhrSend.apply(this,arguments);};"
            + "}"
            + "if(window.HTMLMediaElement){var origPlay=HTMLMediaElement.prototype.play;"
            + "  HTMLMediaElement.prototype.play=function(){try{report(this.currentSrc||this.src,'',false);var srcEl=this.querySelector&&this.querySelector('source[src]');if(srcEl)report(srcEl.src,srcEl.type||'',false);}catch(_){}"
            + "  return origPlay.apply(this,arguments);};}"
            + "setInterval(function(){try{document.querySelectorAll('video,source').forEach(function(el){report(el.currentSrc||el.src,el.type||'',false);});}catch(_){}},1200);"
            + "}catch(e){}})()";

    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());

    private FrameLayout root;
    private WebView web;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private LinearLayout loginPanel;
    private WebView loginWeb;
    private LinearLayout peekPanel;
    private WebView peekWeb;
    private volatile boolean peekActive;
    private WebView hiddenExtractWeb;
    private volatile boolean extractDone;
    private final List<String> extractCandidates = new ArrayList<>();
    private volatile int extractCandidateIndex = 0;
    private volatile long extractCandidateStartedAt = 0L;
    private volatile String extractFolderNamesJson = "[]";
    private volatile String extractShareToken = "";
    private volatile String extractLastPageUrl = "";
    private volatile String extractTargetTitle = "";
    private volatile String extractTargetItemId = "";
    private volatile String extractLastDiag = "";
    private volatile int extractTickCount = 0;
    private volatile long extractGen = 0L;
    private String pendingShared;
    private String pendingAutoExtractUrl;
    private String pendingAutoExtractTitle;

    private final Runnable extractTimeoutRunnable = () -> {
        if (!isAlive() || extractDone || hiddenExtractWeb == null) return;
        int tried = Math.min(extractCandidates.size(), extractCandidateIndex + 1);
        int total = Math.max(1, extractCandidates.size());
        String diag = "Timed out after " + (SILENT_EXTRACT_MULTI_TIMEOUT_MS / 1000) + "s"
                + " (tried=" + tried + "/" + total
                + ", ticks=" + extractTickCount
                + (extractLastDiag.isEmpty() ? "" : ", " + extractLastDiag)
                + ")";
        stopSilentExtract();
        evalJs("window.onExtractFailed && window.onExtractFailed("
                + JSONObject.quote("Could not capture a direct video stream in time.") + ","
                + JSONObject.quote(diag) + ")");
    };

    private final Runnable autoClickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isAlive() || extractDone || hiddenExtractWeb == null) return;
            extractTickCount++;
            final long gen = extractGen;
            final int candIdx = extractCandidateIndex;
            final String requestedUrl = (candIdx >= 0 && candIdx < extractCandidates.size())
                    ? extractCandidates.get(candIdx) : extractLastPageUrl;
            String js = buildAutoClickJs(extractTargetTitle, extractTargetItemId, extractFolderNamesJson);
            hiddenExtractWeb.evaluateJavascript(js, value -> {
                if (!isAlive() || extractDone || gen != extractGen || candIdx != extractCandidateIndex) return;
                String unquoted = "";
                try {
                    if (value != null && !"null".equals(value)) {
                        unquoted = new JSONArray("[" + value + "]").getString(0);
                    }
                } catch (Exception ignored) {
                    unquoted = value == null ? "" : value;
                }
                if (!unquoted.isEmpty()) {
                    extractLastDiag = "c" + (candIdx + 1) + "=" + unquoted;
                }
                long elapsed = SystemClock.elapsedRealtime() - extractCandidateStartedAt;
                boolean hasNext = (candIdx + 1) < extractCandidates.size();
                if (hasNext && elapsed >= CANDIDATE_STALL_MS) {
                    boolean noVideo = unquoted.contains("|v=0|") && unquoted.contains("|json=0|");
                    boolean complete = unquoted.contains("|rs=complete|");
                    boolean redirectedRoot = requestedUrl.contains("/f-detail/")
                            && unquoted.startsWith("path=/|");
                    if (redirectedRoot
                            || (complete && noVideo && unquoted.contains("|item=0|"))
                            || (noVideo && elapsed >= CANDIDATE_STALL_MS + 3_500L)) {
                        advanceToNextCandidate(redirectedRoot ? "redirected_root" : "stall");
                        return;
                    }
                }
            });
            main.postDelayed(this, AUTO_CLICK_INTERVAL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0B0E14"));

        web = new WebView(this);
        configureWebView(web, true, UA);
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
                    return true;
                }
                String converted = resolveCustomSchemeToHttps(url, FALLBACK_WEB_HOST);
                if (converted != null) {
                    startSilentExtract(converted, "", "", "");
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
        captureAutoExtractIntent(getIntent());
        web.loadUrl("file:///android_asset/index.html");
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView target, boolean autoplayAllowed, String userAgent) {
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
        s.setUserAgentString(userAgent);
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

    /**
     * Converts custom app deep links (linkbox://, telebox://, intent://, etc.)
     * into safe https:// web URLs so WebView never displays ERR_UNKNOWN_URL_SCHEME.
     */
    private String resolveCustomSchemeToHttps(String rawUrl, String currentPageUrl) {
        if (rawUrl == null) return null;
        String trimmed = rawUrl.trim();
        String lower = trimmed.toLowerCase(Locale.US);
        if (isHttpUrl(trimmed)) return trimmed;

        // 1) intent://...#Intent;...;S.browser_fallback_url=...;end
        if (lower.startsWith("intent://")) {
            Matcher m = FALLBACK_URL_PATTERN.matcher(trimmed);
            if (m.find()) {
                try {
                    String decoded = URLDecoder.decode(m.group(1), "UTF-8");
                    if (isHttpUrl(decoded)) return decoded;
                } catch (Exception ignored) { }
            }
            int hashIdx = trimmed.indexOf('#');
            String body = hashIdx > 0 ? trimmed.substring("intent://".length(), hashIdx) : trimmed.substring("intent://".length());
            if (body.contains("linkbox") || body.contains("telebox")) {
                return resolveCustomSchemeToHttps("linkbox://" + body, currentPageUrl);
            }
            return null;
        }

        // 2) linkbox:// or telebox:// deep links
        if (lower.startsWith("linkbox://") || lower.startsWith("telebox://")) {
            Uri uri = Uri.parse(trimmed);
            String hostBase = extractOrigin(currentPageUrl);
            if (hostBase == null) hostBase = FALLBACK_WEB_HOST;

            String[] urlKeys = {"browser_fallback_url", "url", "link", "target", "web_url", "redirect", "fallback"};
            for (String key : urlKeys) {
                String val = uri.getQueryParameter(key);
                if (val != null && !val.trim().isEmpty()) {
                    try {
                        String decoded = val.trim();
                        if (!isHttpUrl(decoded)) decoded = URLDecoder.decode(decoded, "UTF-8");
                        if (isHttpUrl(decoded)) return decoded;
                    } catch (Exception ignored) { }
                }
            }

            String shareToken = firstNonEmpty(
                    uri.getQueryParameter("shareToken"),
                    uri.getQueryParameter("share_token"),
                    uri.getQueryParameter("s"),
                    uri.getQueryParameter("token")
            );
            if (shareToken != null) {
                return hostBase + "/s/" + Uri.encode(shareToken);
            }

            String itemId = firstNonEmpty(
                    uri.getQueryParameter("itemId"),
                    uri.getQueryParameter("item_id"),
                    uri.getQueryParameter("id")
            );
            if (itemId != null) {
                return hostBase + "/f/" + Uri.encode(itemId);
            }

            String path = uri.getPath();
            if (path != null && !path.trim().isEmpty() && !"/".equals(path.trim())) {
                String cleanPath = path.startsWith("/") ? path : "/" + path;
                if (cleanPath.matches(".*\\/(s|i|d|f)\\/[A-Za-z0-9_\\-]+.*")) {
                    String query = uri.getEncodedQuery();
                    return hostBase + cleanPath + (query != null && !query.isEmpty() ? "?" + query : "");
                }
            }
            return null;
        }

        // Ignore market://, mailto:, tel:, or other unsupported schemes cleanly
        return null;
    }

    private String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return null;
    }

    private String extractOrigin(String url) {
        if (!isHttpUrl(url)) return null;
        try {
            Uri u = Uri.parse(url);
            if (u.getScheme() == null || u.getAuthority() == null) return null;
            return u.getScheme() + "://" + u.getAuthority();
        } catch (Exception e) {
            return null;
        }
    }

    private boolean handleWebNavigation(WebView view, String rawUrl) {
        if (isHttpUrl(rawUrl)) {
            return false;
        }
        String current = view.getUrl();
        String converted = resolveCustomSchemeToHttps(rawUrl, current);
        if (converted != null && !converted.equals(current)) {
            view.loadUrl(converted);
        }
        return true; // Always block unknown schemes to avoid ERR_UNKNOWN_URL_SCHEME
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
        configureWebView(loginWeb, false, UA);
        loginWeb.setBackgroundColor(Color.parseColor("#0B0E14"));
        loginWeb.setFocusable(true);
        loginWeb.setFocusableInTouchMode(true);
        loginWeb.setWebChromeClient(new WebChromeClient());
        loginWeb.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleWebNavigation(view, request.getUrl().toString());
            }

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

    /**
     * Collects merged cookies across the stream URL, active page URL, and known TeleBox hosts
     * so ExoPlayer can authenticate CDN requests that require WebView session cookies.
     */
    private String collectCookiesForPlayback(String mediaUrl, String pageUrl) {
        CookieManager cm = CookieManager.getInstance();
        cm.flush();
        Map<String, String> merged = new LinkedHashMap<>();
        String[] targets = {
                mediaUrl,
                extractOrigin(mediaUrl),
                pageUrl,
                extractOrigin(pageUrl),
                "https://www.linkbox.to",
                "https://www.linkbox.zone",
                "https://lbx.zone",
                "https://www.linkbox.cloud",
                "https://www.telebox.online"
        };
        for (String target : targets) {
            if (!isHttpUrl(target)) continue;
            try {
                String ck = cm.getCookie(target);
                if (ck == null || ck.trim().isEmpty()) continue;
                for (String pair : ck.split(";")) {
                    String p = pair.trim();
                    int eq = p.indexOf('=');
                    if (eq > 0) {
                        merged.put(p.substring(0, eq).trim(), p.substring(eq + 1).trim());
                    }
                }
            } catch (Exception ignored) { }
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : merged.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private boolean isVideoMimeType(String mimeHint) {
        if (mimeHint == null) return false;
        String m = mimeHint.split(";")[0].trim().toLowerCase(Locale.US);
        return m.startsWith("video/")
                || "application/vnd.apple.mpegurl".equals(m)
                || "application/x-mpegurl".equals(m)
                || "application/dash+xml".equals(m);
    }

    private boolean isCandidateMediaUrl(String url, String mimeHint) {
        if (!isHttpUrl(url)) return false;
        if (SKIP_HOST_OR_PATH_PATTERN.matcher(url).find()) return false;
        if (isVideoMimeType(mimeHint)) return true;
        if (NON_VIDEO_EXT_PATTERN.matcher(url).find()) return false;
        if (UNIVERSAL_MEDIA_EXT_PATTERN.matcher(url).find()) return true;
        if (SKIP_API_PATH_PATTERN.matcher(url).find()) return false;
        return UNIVERSAL_MEDIA_HINT_PATTERN.matcher(url).find();
    }

    private boolean isCandidateMediaRequest(WebResourceRequest request) {
        if (request == null || request.getUrl() == null) return false;
        String url = request.getUrl().toString();
        if (!isHttpUrl(url)) return false;
        if (SKIP_HOST_OR_PATH_PATTERN.matcher(url).find()) return false;
        if (UNIVERSAL_MEDIA_EXT_PATTERN.matcher(url).find()) return true;
        if (NON_VIDEO_EXT_PATTERN.matcher(url).find()) return false;
        if (request.isForMainFrame()) return false;

        Map<String, String> hdrs = request.getRequestHeaders();
        if (hdrs != null) {
            for (Map.Entry<String, String> e : hdrs.entrySet()) {
                String k = e.getKey() == null ? "" : e.getKey().toLowerCase(Locale.US);
                String v = e.getValue() == null ? "" : e.getValue().toLowerCase(Locale.US);
                if ("sec-fetch-dest".equals(k) && "video".equals(v)) {
                    return true;
                }
                if ("accept".equals(k) && (v.contains("video/")
                        || v.contains("application/vnd.apple.mpegurl")
                        || v.contains("application/x-mpegurl")
                        || v.contains("application/dash+xml"))) {
                    return true;
                }
                if ("range".equals(k) && v.startsWith("bytes=") && !SKIP_API_PATH_PATTERN.matcher(url).find()) {
                    return true;
                }
            }
        }
        return !SKIP_API_PATH_PATTERN.matcher(url).find()
                && UNIVERSAL_MEDIA_HINT_PATTERN.matcher(url).find();
    }

    private boolean isCatalogLink(String url) {
        if (!isHttpUrl(url) || isCandidateMediaUrl(url, "")) return false;
        String lower = url.toLowerCase(Locale.US);
        return lower.matches("^https?://[^/]*(linkbox|telebox|lbx)\\.[^/]+/(i|s|d|f)/.*")
                || lower.contains("sharetoken=");
    }

    private void deliverSniffedStream(final String mediaUrl, final String pageUrl, final String titleHint, final String mimeHint) {
        if (extractDone || !isCandidateMediaUrl(mediaUrl, mimeHint)) return;
        final long gen = extractGen;
        extractDone = true;

        main.post(() -> {
            if (!isAlive() || gen != extractGen) return;
            String effectivePage = isHttpUrl(pageUrl) ? pageUrl : extractLastPageUrl;
            String safeTitle = titleHint == null ? "" : titleHint.trim();
            String safeMime = mimeHint == null ? "" : mimeHint.split(";")[0].trim().toLowerCase(Locale.US);
            if (!isVideoMimeType(safeMime)) safeMime = "";
            JSONObject headers = new JSONObject();
            try {
                String cookies = collectCookiesForPlayback(mediaUrl, effectivePage);
                if (!cookies.isEmpty()) headers.put("Cookie", cookies);
                if (isHttpUrl(effectivePage)) {
                    headers.put("Referer", effectivePage);
                    String origin = extractOrigin(effectivePage);
                    if (origin != null) headers.put("Origin", origin);
                }
                headers.put("User-Agent", DESKTOP_UA);
            } catch (Exception ignored) { }

            stopSilentExtract();
            hidePeek();
            String js = "window.onSniffed && window.onSniffed("
                    + JSONObject.quote(mediaUrl) + ","
                    + JSONObject.quote(headers.toString()) + ","
                    + JSONObject.quote(DESKTOP_UA) + ","
                    + JSONObject.quote(safeTitle) + ","
                    + JSONObject.quote(safeMime) + ")";
            evalJs(js);
        });
    }

    /**
     * Builds the injected script that silently dismisses popups, navigates nested folders,
     * selects the target movie with full pointer/mouse events, and triggers Play.
     */
    private String buildAutoClickJs(String targetTitle, String targetItemId, String folderNamesJson) {
        String safeTitle = JSONObject.quote(targetTitle == null ? "" : targetTitle.trim());
        String safeId = JSONObject.quote(targetItemId == null ? "" : targetItemId.trim());
        String safeFolders = (folderNamesJson == null || folderNamesJson.trim().isEmpty())
                ? "[]" : folderNamesJson.trim();
        return "(function(){try{"
                + "var targetTitle=" + safeTitle + ";"
                + "var targetId=" + safeId + ";"
                + "var folders=" + safeFolders + ";"
                + "if(!Array.isArray(folders))folders=[];"
                + "window.__oeFolderIdx=window.__oeFolderIdx||0;"
                + "function norm(s){s=String(s||'').replace(/\\.(mp4|m4v|mkv|avi|mov|webm|ts|flv|3gp|m3u8|mpd)$/i,'');"
                + "  try{s=s.replace(/[^\\p{L}\\p{N}]+/gu,' ');}catch(_){s=s.replace(/[\\uD800-\\uDBFF][\\uDC00-\\uDFFF]/g,' ').replace(/[_\\.\\-\\W]+/g,' ');}"
                + "  return s.replace(/\\s+/g,' ').trim().toLowerCase();}"
                + "function vis(el){if(!el)return false;var r=el.getBoundingClientRect();return r.width>6&&r.height>6;}"
                + "function txt(el){return ((el&&el.innerText)||'').replace(/\\s+/g,' ').trim();}"
                + "function smartClick(el){if(!el)return;try{el.scrollIntoView({block:'center'});}catch(_){}"
                + "  try{var opts={bubbles:true,cancelable:true,view:window};"
                + "    if(window.PointerEvent){el.dispatchEvent(new PointerEvent('pointerdown',opts));el.dispatchEvent(new PointerEvent('pointerup',opts));}"
                + "    el.dispatchEvent(new MouseEvent('mousedown',opts));el.dispatchEvent(new MouseEvent('mouseup',opts));"
                + "  }catch(_){}try{el.click();}catch(_){}}"
                + "function diag(btn){"
                + "  var p='';try{p=location.pathname||'/';}catch(_){p='/';}"
                + "  var dt=String(document.title||'').replace(/[|\\r\\n]+/g,' ').trim().slice(0,36);"
                + "  var vs=document.querySelectorAll('video').length;"
                + "  return 'path='+p+'|title='+dt+'|rs='+document.readyState+'|v='+vs"
                + "    +'|f='+(window.__oeFolderIdx||0)+'/'+folders.length"
                + "    +'|item='+(window.__oeItemClicked?'1':'0')"
                + "    +'|json='+(window.__oeJsonHits||0)"
                + "    +(window.__oeLastApiPath?'|api='+window.__oeLastApiPath:'')"
                + "    +'|btn='+btn;}"
                + "var dismiss=document.querySelectorAll('button,[role=\"button\"],a,[class*=\"close\" i],[aria-label*=\"close\" i]');"
                + "for(var i=0;i<dismiss.length;i++){var d=dismiss[i];if(!vis(d))continue;var t=txt(d).toLowerCase();"
                + "  var ar=((d.getAttribute('aria-label')||'')+' '+(d.className||'')).toLowerCase();"
                + "  if(/^(close|later|skip|no thanks|not now|dismiss|got it|accept|accept all|continue in browser|watch in browser|stay on web|×|✕)$/.test(t)"
                + "     ||(/close/.test(ar)&&/modal|popup|dialog|banner|overlay|app/.test(ar))){"
                + "    smartClick(d);return diag('dismiss');}}"
                + "var onDetail=false;try{onDetail=/\\/f-detail\\//i.test(location.pathname||'');}catch(_){}"
                + "var folderWaitDone=!window.__oeFolderClickedAt||(Date.now()-window.__oeFolderClickedAt>1200);"
                + "if(!onDetail&&window.__oeFolderIdx<folders.length&&folderWaitDone){"
                + "  var fNorm=norm(folders[window.__oeFolderIdx]);"
                + "  if(fNorm.length>=2){"
                + "    var fItems=document.querySelectorAll('a,button,[role=\"button\"],[data-id],[class*=\"folder\" i],[class*=\"item\" i],[class*=\"card\" i],[class*=\"row\" i],li,tr');"
                + "    var fBest=null,fScore=0;"
                + "    for(var fi=0;fi<fItems.length;fi++){var fel=fItems[fi];if(!vis(fel))continue;"
                + "      var fRaw=txt(fel);if(fRaw.length>180)continue;var feNorm=norm(fRaw);if(!feNorm)continue;"
                + "      var fs=0;if(feNorm===fNorm)fs=90;else if(feNorm.indexOf(fNorm)>=0)fs=70-Math.min(20,Math.floor(feNorm.length/15));"
                + "      else if(fNorm.length>=5&&feNorm.length>=5&&fNorm.indexOf(feNorm)>=0)fs=45;"
                + "      if(fs>fScore){fScore=fs;fBest=fel;}}"
                + "    if(fBest&&fScore>=45){window.__oeFolderIdx++;window.__oeFolderClickedAt=Date.now();smartClick(fBest);return diag('folder:'+window.__oeFolderIdx);}}"
                + "  else{window.__oeFolderIdx++;}}"
                + "if(!onDetail&&!window.__oeItemClicked&&folderWaitDone&&(targetId||targetTitle)){"
                + "  var normTarget=norm(targetTitle);"
                + "  var items=document.querySelectorAll('a,button,[role=\"button\"],[data-id],[data-item-id],[class*=\"item\" i],[class*=\"file\" i],[class*=\"card\" i],[class*=\"row\" i],li,tr');"
                + "  var best=null,bestScore=0;"
                + "  for(var j=0;j<items.length;j++){var el=items[j];if(!vis(el))continue;"
                + "    var s=0;var rawTxt=txt(el);if(rawTxt.length>240)continue;"
                + "    var href=el.getAttribute('href')||'';"
                + "    var did=el.getAttribute('data-id')||el.getAttribute('data-item-id')||'';"
                + "    if(targetId&&(did===targetId||href.indexOf(targetId)>=0))s=100;"
                + "    else if(normTarget&&normTarget.length>=3){"
                + "      var normEl=norm(rawTxt);"
                + "      if(normEl===normTarget)s=90;"
                + "      else if(normEl.indexOf(normTarget)>=0)s=70-Math.min(20,Math.floor(normEl.length/15));"
                + "      else if(normTarget.length>=6&&normEl.length>=6&&normTarget.indexOf(normEl)>=0)s=45;}"
                + "    if(s>bestScore){bestScore=s;best=el;}}"
                + "  if(best&&bestScore>=45){window.__oeItemClicked=true;window.__oeItemClickedAt=Date.now();smartClick(best);return diag('item:'+bestScore);}}"
                + "var videos=document.querySelectorAll('video');"
                + "for(var v=0;v<videos.length;v++){try{videos[v].muted=true;videos[v].play().catch(function(){});}catch(_){}}"
                + "if(videos.length>0)return diag('video_play');"
                + "var waitDone=!window.__oeItemClickedAt||(Date.now()-window.__oeItemClickedAt>1200);"
                + "if(waitDone){"
                + "  var playBtns=document.querySelectorAll('.vjs-big-play-button,.plyr__control--overlaid,[class*=\"play-btn\" i],[class*=\"btn-play\" i],[class*=\"playbtn\" i],[aria-label*=\"play\" i],button,[role=\"button\"],a');"
                + "  for(var p=0;p<playBtns.length;p++){var pb=playBtns[p];if(!vis(pb))continue;"
                + "    var pt=txt(pb).toLowerCase();var pa=((pb.getAttribute('aria-label')||'')+' '+(pb.className||'')).toLowerCase();"
                + "    if(/vjs-big-play|plyr__control--overlaid|play-btn|btn-play|playbtn/.test(pa)"
                + "       ||/^play(\\s+video|\\s+now)?$|^watch(\\s+now|\\s+online)?$/.test(pt)"
                + "       ||(/\\bplay\\b/.test(pa)&&pt.length<24)){"
                + "      smartClick(pb);return diag('play_btn');}}}"
                + "return diag('none');"
                + "}catch(e){return 'err:'+String(e);}})()";
    }

    private void advanceToNextCandidate(String why) {
        if (!isAlive() || extractDone || hiddenExtractWeb == null) return;
        int nextIdx = extractCandidateIndex + 1;
        if (nextIdx >= extractCandidates.size()) return;
        extractCandidateIndex = nextIdx;
        extractCandidateStartedAt = SystemClock.elapsedRealtime();
        String nextUrl = extractCandidates.get(nextIdx);
        extractLastPageUrl = nextUrl;
        extractLastDiag = "switched_to_c" + (nextIdx + 1) + "(" + why + ")";
        hiddenExtractWeb.stopLoading();
        hiddenExtractWeb.loadUrl(nextUrl);
    }

    private void startSilentExtract(String pageUrl, String itemId, String itemName, String shareToken) {
        JSONArray arr = new JSONArray();
        if (isHttpUrl(pageUrl)) arr.put(pageUrl.trim());
        startSilentExtractList(arr.toString(), itemId, itemName, shareToken, "[]");
    }

    /**
     * Runs a headless/invisible WebView behind the UI to load ordered candidate URLs
     * (/f-detail/<itemId> first, then share page fallback with subfolder navigation)
     * and intercept fresh signed CDN streams or JSON API media URLs.
     */
    private void startSilentExtractList(String candidatesJson, String itemId, String itemName,
                                        String shareToken, String folderNamesJson) {
        if (!isAlive()) return;
        List<String> parsed = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(candidatesJson == null ? "[]" : candidatesJson);
            for (int i = 0; i < arr.length(); i++) {
                String u = arr.optString(i, "").trim();
                if (isHttpUrl(u) && !parsed.contains(u)) {
                    parsed.add(u);
                }
            }
        } catch (Exception ignored) { }
        if (parsed.isEmpty()) return;

        stopSilentExtract();
        hidePeek();

        extractGen++;
        final long myGen = extractGen;
        extractDone = false;
        extractCandidates.clear();
        extractCandidates.addAll(parsed);
        extractCandidateIndex = 0;
        extractCandidateStartedAt = SystemClock.elapsedRealtime();
        extractLastPageUrl = parsed.get(0);
        extractTargetItemId = itemId == null ? "" : itemId.trim();
        extractTargetTitle = itemName == null ? "" : itemName.trim();
        extractShareToken = shareToken == null ? "" : shareToken.trim();
        extractFolderNamesJson = (folderNamesJson == null || folderNamesJson.trim().isEmpty())
                ? "[]" : folderNamesJson.trim();
        extractLastDiag = "loading_c1";
        extractTickCount = 0;

        hiddenExtractWeb = new WebView(this);
        configureWebView(hiddenExtractWeb, true, DESKTOP_UA);
        hiddenExtractWeb.setAlpha(0f);
        hiddenExtractWeb.setFocusable(false);
        hiddenExtractWeb.setFocusableInTouchMode(false);
        hiddenExtractWeb.setClickable(false);
        hiddenExtractWeb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        hiddenExtractWeb.addJavascriptInterface(new SniffBridge(), "SniffBridge");
        hiddenExtractWeb.setWebChromeClient(new WebChromeClient());
        hiddenExtractWeb.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String u = request.getUrl().toString();
                if (!extractDone && myGen == extractGen && isCandidateMediaUrl(u, "")) {
                    deliverSniffedStream(u, extractLastPageUrl, view.getTitle(), "");
                    return true;
                }
                return handleWebNavigation(view, u);
            }

            @Override
            public void onLoadResource(WebView view, String url) {
                if (!extractDone && myGen == extractGen && isCandidateMediaUrl(url, "")) {
                    deliverSniffedStream(url, extractLastPageUrl, view.getTitle(), "");
                }
                super.onLoadResource(view, url);
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                if (myGen != extractGen) return;
                if (isHttpUrl(url)) extractLastPageUrl = url;
                view.evaluateJavascript(TV_SNIFF_HOOK_JS, null);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (myGen != extractGen) return;
                if (isHttpUrl(url)) extractLastPageUrl = url;
                CookieManager.getInstance().flush();
                view.evaluateJavascript(TV_SNIFF_HOOK_JS, null);
                main.removeCallbacks(autoClickRunnable);
                main.postDelayed(autoClickRunnable, 700);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (myGen != extractGen || extractDone) return;
                if (request.isForMainFrame()) {
                    String failing = request.getUrl().toString();
                    if (!isHttpUrl(failing)) {
                        String converted = resolveCustomSchemeToHttps(failing, extractLastPageUrl);
                        if (converted != null && !converted.equals(extractLastPageUrl)) {
                            view.loadUrl(converted);
                        }
                    } else if (error != null) {
                        extractLastDiag = "c" + (extractCandidateIndex + 1) + "_err=" + error.getErrorCode();
                        if (extractCandidateIndex + 1 < extractCandidates.size()) {
                            main.post(() -> {
                                if (myGen == extractGen && !extractDone) {
                                    advanceToNextCandidate("err:" + error.getErrorCode());
                                }
                            });
                        }
                    }
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
                if (myGen != extractGen || extractDone) return;
                if (request.isForMainFrame() && errorResponse != null && errorResponse.getStatusCode() >= 400) {
                    int code = errorResponse.getStatusCode();
                    extractLastDiag = "c" + (extractCandidateIndex + 1) + "_http=" + code;
                    if (extractCandidateIndex + 1 < extractCandidates.size()) {
                        main.post(() -> {
                            if (myGen == extractGen && !extractDone) {
                                advanceToNextCandidate("http:" + code);
                            }
                        });
                    }
                }
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (!extractDone && myGen == extractGen && isCandidateMediaRequest(request)) {
                    deliverSniffedStream(request.getUrl().toString(), extractLastPageUrl, "", "");
                }
                return null;
            }
        });

        // Insert behind the main opaque UI WebView with real layout bounds so Chromium runs layout & clicks
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(360), dp(640));
        root.addView(hiddenExtractWeb, 0, lp);

        main.postDelayed(extractTimeoutRunnable, SILENT_EXTRACT_MULTI_TIMEOUT_MS);
        hiddenExtractWeb.loadUrl(extractLastPageUrl);
        if (web != null) web.requestFocus();
    }

    private void stopSilentExtract() {
        main.removeCallbacks(extractTimeoutRunnable);
        main.removeCallbacks(autoClickRunnable);
        if (hiddenExtractWeb != null) {
            destroyWebView(hiddenExtractWeb);
            hiddenExtractWeb = null;
        }
    }

    /**
     * Failure-only temporary visible WebView overlay so the user can bypass an unexpected gate
     * or captcha while the exact same universal stream + JSON sniffer captures the video automatically.
     */
    private void showPeekOverlay(String pageUrl, String itemId, String itemName,
                                 String shareToken, String folderNamesJson) {
        if (!isAlive() || !isHttpUrl(pageUrl)) return;
        stopSilentExtract();
        hidePeek();

        extractGen++;
        final long myGen = extractGen;
        extractDone = false;
        peekActive = true;
        extractLastPageUrl = pageUrl.trim();
        extractTargetItemId = itemId == null ? "" : itemId.trim();
        extractTargetTitle = itemName == null ? "" : itemName.trim();
        extractShareToken = shareToken == null ? "" : shareToken.trim();
        extractFolderNamesJson = (folderNamesJson == null || folderNamesJson.trim().isEmpty())
                ? "[]" : folderNamesJson.trim();

        peekPanel = new LinearLayout(this);
        peekPanel.setOrientation(LinearLayout.VERTICAL);
        peekPanel.setBackgroundColor(Color.parseColor("#0B0E14"));

        LinearLayout bar = createOverlayBar(
                getString(R.string.peek_banner),
                () -> {
                    if (peekWeb != null) peekWeb.reload();
                },
                this::hidePeek
        );
        peekPanel.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        peekWeb = new WebView(this);
        configureWebView(peekWeb, true, DESKTOP_UA);
        peekWeb.setBackgroundColor(Color.parseColor("#0B0E14"));
        peekWeb.setFocusable(true);
        peekWeb.setFocusableInTouchMode(true);
        peekWeb.addJavascriptInterface(new SniffBridge(), "SniffBridge");
        peekWeb.setWebChromeClient(new WebChromeClient());
        peekWeb.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String u = request.getUrl().toString();
                if (!extractDone && myGen == extractGen && isCandidateMediaUrl(u, "")) {
                    deliverSniffedStream(u, extractLastPageUrl, view.getTitle(), "");
                    return true;
                }
                return handleWebNavigation(view, u);
            }

            @Override
            public void onLoadResource(WebView view, String url) {
                if (!extractDone && myGen == extractGen && isCandidateMediaUrl(url, "")) {
                    deliverSniffedStream(url, extractLastPageUrl, view.getTitle(), "");
                }
                super.onLoadResource(view, url);
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                if (myGen != extractGen) return;
                if (isHttpUrl(url)) extractLastPageUrl = url;
                view.evaluateJavascript(TV_SNIFF_HOOK_JS, null);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (myGen != extractGen) return;
                if (isHttpUrl(url)) extractLastPageUrl = url;
                CookieManager.getInstance().flush();
                view.evaluateJavascript(TV_SNIFF_HOOK_JS, null);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (myGen != extractGen || !request.isForMainFrame()) return;
                String failing = request.getUrl().toString();
                if (!isHttpUrl(failing)) {
                    String converted = resolveCustomSchemeToHttps(failing, extractLastPageUrl);
                    if (converted != null && !converted.equals(extractLastPageUrl)) {
                        view.loadUrl(converted);
                    }
                }
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (!extractDone && myGen == extractGen && isCandidateMediaRequest(request)) {
                    deliverSniffedStream(request.getUrl().toString(), extractLastPageUrl, "", "");
                }
                return null;
            }
        });
        peekPanel.addView(peekWeb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(peekPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        peekWeb.loadUrl(extractLastPageUrl);
        peekWeb.requestFocus();
    }

    private void hidePeek() {
        peekActive = false;
        if (peekPanel == null) return;
        root.removeView(peekPanel);
        destroyWebView(peekWeb);
        peekWeb = null;
        peekPanel = null;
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
        if (peekPanel != null) {
            if (peekWeb != null && peekWeb.canGoBack()) peekWeb.goBack();
            else hidePeek();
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
        if (handleAutoExtractIntent(intent)) return;
        String link = extractShared(intent);
        if (link != null) {
            evalJs("window.openShare && window.openShare(" + JSONObject.quote(link) + ")");
        }
    }

    private void captureAutoExtractIntent(Intent intent) {
        if (intent == null) return;
        String url = intent.getStringExtra(EXTRA_AUTO_EXTRACT_URL);
        if (isHttpUrl(url)) {
            pendingAutoExtractUrl = url.trim();
            String t = intent.getStringExtra(EXTRA_AUTO_EXTRACT_TITLE);
            pendingAutoExtractTitle = t == null ? "" : t.trim();
            intent.removeExtra(EXTRA_AUTO_EXTRACT_URL);
            intent.removeExtra(EXTRA_AUTO_EXTRACT_TITLE);
        }
    }

    private boolean handleAutoExtractIntent(Intent intent) {
        if (intent == null) return false;
        String url = intent.getStringExtra(EXTRA_AUTO_EXTRACT_URL);
        if (isHttpUrl(url)) {
            String t = intent.getStringExtra(EXTRA_AUTO_EXTRACT_TITLE);
            String safeTitle = t == null ? "" : t.trim();
            intent.removeExtra(EXTRA_AUTO_EXTRACT_URL);
            intent.removeExtra(EXTRA_AUTO_EXTRACT_TITLE);
            evalJs("window.onRequestReextract && window.onRequestReextract("
                    + JSONObject.quote(url.trim()) + ","
                    + JSONObject.quote(safeTitle) + ")");
            return true;
        }
        return false;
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
        if (peekWeb != null) peekWeb.onResume();
        if (hiddenExtractWeb != null) hiddenExtractWeb.onResume();
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        if (web != null) web.onPause();
        if (loginWeb != null) loginWeb.onPause();
        if (peekWeb != null) peekWeb.onPause();
        if (hiddenExtractWeb != null) hiddenExtractWeb.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        pool.shutdownNow();
        stopSilentExtract();
        hidePeek();
        destroyWebView(loginWeb);
        loginWeb = null;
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

    /** Dedicated minimal bridge for the hidden stream extractor WebView. */
    final class SniffBridge {
        @JavascriptInterface
        public void reportMedia(String mediaUrl, String pageUrl) {
            deliverSniffedStream(mediaUrl, pageUrl, "", "");
        }

        @JavascriptInterface
        public void reportMedia(String mediaUrl, String pageUrl, String title, String mimeHint) {
            deliverSniffedStream(mediaUrl, pageUrl, title, mimeHint);
        }
    }

    /** Methods callable from index.html as window.Native.* */
    final class Bridge {

        @JavascriptInterface
        public void fetch(final String id, final String url) {
            fetch(id, url, "");
        }

        @JavascriptInterface
        public void fetch(final String id, final String url, final String referer) {
            if (!isHttpUrl(url)) {
                main.post(() -> evalJs("window.__native(" + JSONObject.quote(id)
                        + ",{\"status\":0,\"error\":\"Blocked non-HTTP URL\"})"));
                return;
            }
            pool.execute(() -> {
                JSONObject res = new JSONObject();
                HttpURLConnection c = null;
                try {
                    CookieManager cm = CookieManager.getInstance();
                    String current = url.trim();
                    String safeReferer = isHttpUrl(referer) ? referer.trim() : "";
                    for (int hop = 0; hop < 8; hop++) {
                        if (!isHttpUrl(current)) {
                            String converted = resolveCustomSchemeToHttps(current, url);
                            if (converted != null) {
                                current = converted;
                                continue;
                            }
                            throw new IllegalArgumentException("Blocked redirect to non-HTTP URL");
                        }
                        c = (HttpURLConnection) new URL(current).openConnection();
                        c.setInstanceFollowRedirects(false);
                        c.setConnectTimeout(15_000);
                        c.setReadTimeout(20_000);
                        c.setRequestProperty("User-Agent", DESKTOP_UA);
                        c.setRequestProperty("Accept", "application/json, text/plain, text/html, */*");
                        String effectiveRef = !safeReferer.isEmpty() ? safeReferer : extractOrigin(current);
                        if (effectiveRef != null && !effectiveRef.isEmpty()) {
                            c.setRequestProperty("Referer", effectiveRef);
                            String orig = extractOrigin(effectiveRef);
                            if (orig != null) c.setRequestProperty("Origin", orig);
                        }
                        try {
                            String ck = collectCookiesForPlayback(current, effectiveRef);
                            if (ck != null && !ck.isEmpty()) {
                                c.setRequestProperty("Cookie", ck);
                            }
                        } catch (Exception ignored) { }

                        int code = c.getResponseCode();
                        // Sync Set-Cookie headers back into WebView CookieManager
                        try {
                            Map<String, List<String>> hdrs = c.getHeaderFields();
                            if (hdrs != null) {
                                List<String> setCookies = hdrs.get("Set-Cookie");
                                if (setCookies == null) setCookies = hdrs.get("set-cookie");
                                if (setCookies != null) {
                                    for (String sc : setCookies) {
                                        cm.setCookie(current, sc);
                                    }
                                    cm.flush();
                                }
                            }
                        } catch (Exception ignored) { }

                        String loc = c.getHeaderField("Location");
                        if (code >= 300 && code < 400 && loc != null && !loc.isEmpty()) {
                            String next = new URL(new URL(current), loc).toString();
                            c.disconnect();
                            c = null;
                            current = next;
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
            playVideo(playlistJson, startIndex, userAgent, headersJson, autoPlayNext, "");
        }

        @JavascriptInterface
        public void playVideo(final String playlistJson, final int startIndex, final String userAgent, final String headersJson, final boolean autoPlayNext, final String fallbackPageUrl) {
            main.post(() -> {
                if (!isAlive()) return;
                Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_PLAYLIST_JSON, playlistJson == null ? "[]" : playlistJson);
                intent.putExtra(PlayerActivity.EXTRA_START_INDEX, startIndex);
                intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, userAgent == null || userAgent.trim().isEmpty() ? DESKTOP_UA : userAgent.trim());
                intent.putExtra(PlayerActivity.EXTRA_HEADERS_JSON, headersJson == null ? "" : headersJson);
                intent.putExtra(PlayerActivity.EXTRA_AUTOPLAY_NEXT, autoPlayNext);
                if (isHttpUrl(fallbackPageUrl)) {
                    intent.putExtra(PlayerActivity.EXTRA_FALLBACK_PAGE_URL, fallbackPageUrl.trim());
                }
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
                intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, DESKTOP_UA);
                startActivity(intent);
            });
        }

        @JavascriptInterface
        public void openExternal(final String url, final String title) {
            if (!isHttpUrl(url)) return;
            main.post(() -> {
                if (!isAlive()) return;
                String trimmed = url.trim();
                if (isCatalogLink(trimmed)) {
                    Toast.makeText(MainActivity.this, R.string.msg_catalog_link_not_stream, Toast.LENGTH_LONG).show();
                    return;
                }
                Uri videoUri = Uri.parse(trimmed);
                String safeTitle = title == null ? "" : title;
                String mime = "video/*";
                try {
                    String[] keys = {"ht", "mime", "type", "content-type"};
                    for (String key : keys) {
                        String val = videoUri.getQueryParameter(key);
                        if (val != null && val.toLowerCase(Locale.US).contains("video/")) {
                            mime = val.trim().toLowerCase(Locale.US);
                            break;
                        }
                    }
                    if ("video/*".equals(mime)) {
                        String clean = trimmed.split("[?#]")[0].toLowerCase(Locale.US);
                        if (clean.endsWith(".m3u8")) mime = "application/vnd.apple.mpegurl";
                        else if (clean.endsWith(".mpd")) mime = "application/dash+xml";
                        else if (clean.endsWith(".mp4") || clean.endsWith(".m4v")) mime = "video/mp4";
                        else if (clean.endsWith(".mkv")) mime = "video/x-matroska";
                        else if (clean.endsWith(".webm")) mime = "video/webm";
                        else if (clean.endsWith(".ts")) mime = "video/mp2t";
                        else if (clean.endsWith(".avi")) mime = "video/x-msvideo";
                        else if (clean.endsWith(".mov")) mime = "video/quicktime";
                        else if (clean.endsWith(".flv")) mime = "video/x-flv";
                    }
                } catch (Exception ignored) { }
                // 1) Try VLC directly
                try {
                    Intent vlc = new Intent(Intent.ACTION_VIEW);
                    vlc.setPackage("org.videolan.vlc");
                    vlc.setDataAndType(videoUri, mime);
                    vlc.putExtra("title", safeTitle);
                    startActivity(vlc);
                    return;
                } catch (Exception ignored) {
                    Toast.makeText(MainActivity.this, R.string.msg_vlc_missing, Toast.LENGTH_SHORT).show();
                }
                // 2) Fallback to generic video player chooser
                try {
                    Intent chooser = new Intent(Intent.ACTION_VIEW);
                    chooser.setDataAndType(videoUri, "video/*");
                    chooser.putExtra("title", safeTitle);
                    startActivity(Intent.createChooser(chooser, getString(R.string.action_external)));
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
            main.post(() -> startSilentExtract(pageUrl.trim(), "", "", ""));
        }

        @JavascriptInterface
        public void extractStream(final String pageUrl, final String itemId, final String itemName, final String shareToken) {
            if (!isHttpUrl(pageUrl)) return;
            main.post(() -> startSilentExtract(pageUrl.trim(), itemId, itemName, shareToken));
        }

        @JavascriptInterface
        public void extractStreamList(final String candidatesJson, final String itemId, final String itemName,
                                      final String shareToken, final String folderNamesJson) {
            main.post(() -> startSilentExtractList(candidatesJson, itemId, itemName, shareToken, folderNamesJson));
        }

        @JavascriptInterface
        public void showExtractPage(final String pageUrl, final String itemId, final String itemName,
                                    final String shareToken, final String folderNamesJson) {
            if (!isHttpUrl(pageUrl)) return;
            main.post(() -> showPeekOverlay(pageUrl.trim(), itemId, itemName, shareToken, folderNamesJson));
        }

        @JavascriptInterface
        public void cancelExtract() {
            extractGen++;
            extractDone = true;
            main.post(() -> {
                stopSilentExtract();
                hidePeek();
            });
        }

        @JavascriptInterface
        public String takePendingAutoExtract() {
            if (pendingAutoExtractUrl == null || pendingAutoExtractUrl.isEmpty()) return "";
            JSONObject o = new JSONObject();
            try {
                o.put("url", pendingAutoExtractUrl);
                o.put("title", pendingAutoExtractTitle == null ? "" : pendingAutoExtractTitle);
            } catch (Exception ignored) { }
            pendingAutoExtractUrl = null;
            pendingAutoExtractTitle = null;
            return o.toString();
        }

        @JavascriptInterface
        public void logout() {
            prefs().edit().remove("token").remove("tokens").apply();
            main.post(() -> {
                CookieManager.getInstance().removeAllCookies(null);
                CookieManager.getInstance().flush();
                WebStorage.getInstance().deleteOrigin("https://www.linkbox.to");
                WebStorage.getInstance().deleteOrigin("https://www.linkbox.zone");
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
