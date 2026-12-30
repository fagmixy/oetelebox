package com.ayoub.teleboxplayer;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends ComponentActivity {

    public static final String EXTRA_PLAYLIST_JSON = "playlist_json";
    public static final String EXTRA_START_INDEX = "start_index";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_USER_AGENT = "user_agent";
    public static final String EXTRA_HEADERS_JSON = "headers_json";
    public static final String EXTRA_AUTOPLAY_NEXT = "autoplay_next";
    public static final String EXTRA_FALLBACK_PAGE_URL = "fallback_page_url";

    private static final int SEEK_STEP_MS = 10_000;
    private static final int MAX_AUTO_RETRIES = 1;

    private static final class PlaylistEntry {
        final String title;
        final String url;
        final String mimeHint;
        final Map<String, String> headers;

        PlaylistEntry(String title, String url, String mimeHint, Map<String, String> headers) {
            this.title = title;
            this.url = url;
            this.mimeHint = mimeHint == null ? "" : mimeHint;
            this.headers = headers;
        }
    }

    private final List<PlaylistEntry> playlist = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int currentIndex = 0;
    private long resumePositionMs = C.TIME_UNSET;
    private int autoRetryCount = 0;
    private boolean autoPlayNext = true;
    private String defaultUserAgent = MainActivity.UA;
    private String fallbackPageUrl = "";
    private Map<String, String> globalHeaders = new HashMap<>();

    private ExoPlayer player;
    private PlayerView playerView;
    private LinearLayout topBar;
    private LinearLayout errorOverlay;
    private ProgressBar loadingSpinner;
    private TextView txtTitle;
    private TextView txtSubtitle;
    private TextView txtErrorTitle;
    private TextView txtErrorDetail;
    private Button btnPrev;
    private Button btnNext;
    private Button btnErrorNext;
    private Button btnErrorReextract;
    private Button btnRetry;
    private Button btnTracks;

    private final Runnable retryRunnable = this::prepareCurrentItem;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_player);

        playerView = findViewById(R.id.playerView);
        topBar = findViewById(R.id.topBar);
        errorOverlay = findViewById(R.id.errorOverlay);
        loadingSpinner = findViewById(R.id.loadingSpinner);
        txtTitle = findViewById(R.id.txtTitle);
        txtSubtitle = findViewById(R.id.txtSubtitle);
        txtErrorTitle = findViewById(R.id.txtErrorTitle);
        txtErrorDetail = findViewById(R.id.txtErrorDetail);
        btnPrev = findViewById(R.id.btnPrev);
        btnNext = findViewById(R.id.btnNext);
        btnErrorNext = findViewById(R.id.btnErrorNext);
        btnErrorReextract = findViewById(R.id.btnErrorReextract);
        btnRetry = findViewById(R.id.btnRetry);
        btnTracks = findViewById(R.id.btnTracks);

        Button btnBack = findViewById(R.id.btnBack);
        Button btnTopVlc = findViewById(R.id.btnTopVlc);
        Button btnExternal = findViewById(R.id.btnExternal);
        Button btnCopyLink = findViewById(R.id.btnCopyLink);
        Button btnErrorClose = findViewById(R.id.btnErrorClose);

        btnBack.setOnClickListener(v -> finish());
        btnErrorClose.setOnClickListener(v -> finish());
        btnPrev.setOnClickListener(v -> playRelative(-1));
        btnNext.setOnClickListener(v -> playRelative(1));
        btnErrorNext.setOnClickListener(v -> playRelative(1));
        btnErrorReextract.setOnClickListener(v -> reextractStreamSilently());
        btnTracks.setOnClickListener(v -> showTracksDialog());
        btnRetry.setOnClickListener(v -> {
            autoRetryCount = 0;
            hideError();
            prepareCurrentItem();
        });
        btnTopVlc.setOnClickListener(v -> openInExternalPlayer());
        btnExternal.setOnClickListener(v -> openInExternalPlayer());
        btnCopyLink.setOnClickListener(v -> copyCurrentLink());

        playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> {
            if (errorOverlay.getVisibility() == View.VISIBLE) {
                topBar.setVisibility(View.GONE);
            } else {
                topBar.setVisibility(visibility);
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finish();
            }
        });

        parseIntent(getIntent());
        enterImmersiveMode();
        updateHeaderUi();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        parseIntent(intent);
        resumePositionMs = C.TIME_UNSET;
        autoRetryCount = 0;
        updateHeaderUi();
        if (player != null) {
            prepareCurrentItem();
        }
    }

    private void parseIntent(Intent intent) {
        playlist.clear();
        globalHeaders = new HashMap<>();
        fallbackPageUrl = "";
        if (intent == null) return;

        autoPlayNext = intent.getBooleanExtra(EXTRA_AUTOPLAY_NEXT, true);
        String fb = intent.getStringExtra(EXTRA_FALLBACK_PAGE_URL);
        if (isHttpUrl(fb)) {
            fallbackPageUrl = fb.trim();
        }
        String ua = intent.getStringExtra(EXTRA_USER_AGENT);
        if (ua != null && !ua.trim().isEmpty()) {
            defaultUserAgent = ua.trim();
        }
        String hdrJson = intent.getStringExtra(EXTRA_HEADERS_JSON);
        if (hdrJson != null && !hdrJson.trim().isEmpty()) {
            globalHeaders.putAll(parseHeaders(hdrJson));
        }

        String listJson = intent.getStringExtra(EXTRA_PLAYLIST_JSON);
        if (listJson != null && !listJson.trim().isEmpty()) {
            try {
                JSONArray arr = new JSONArray(listJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String u = o.optString("url", "").trim();
                    if (!isHttpUrl(u)) continue;
                    String t = o.optString("title", "Video " + (i + 1)).trim();
                    if (t.isEmpty()) t = "Video " + (i + 1);
                    String m = o.optString("mime", "").trim();
                    Map<String, String> entryHeaders = new HashMap<>(globalHeaders);
                    JSONObject hObj = o.optJSONObject("headers");
                    if (hObj != null) {
                        entryHeaders.putAll(parseHeadersObject(hObj));
                    }
                    playlist.add(new PlaylistEntry(t, u, m, entryHeaders));
                }
            } catch (Exception ignored) { }
        }

        if (playlist.isEmpty()) {
            String singleUrl = intent.getStringExtra(EXTRA_URL);
            String singleTitle = intent.getStringExtra(EXTRA_TITLE);
            if (isHttpUrl(singleUrl)) {
                playlist.add(new PlaylistEntry(
                        singleTitle == null || singleTitle.trim().isEmpty() ? getString(R.string.player_title) : singleTitle.trim(),
                        singleUrl.trim(),
                        "",
                        new HashMap<>(globalHeaders)
                ));
            }
        }

        int requested = intent.getIntExtra(EXTRA_START_INDEX, 0);
        if (playlist.isEmpty()) {
            currentIndex = 0;
        } else {
            currentIndex = Math.max(0, Math.min(requested, playlist.size() - 1));
        }
    }

    private Map<String, String> parseHeaders(String json) {
        try {
            return parseHeadersObject(new JSONObject(json));
        } catch (Exception ignored) {
            return new HashMap<>();
        }
    }

    private Map<String, String> parseHeadersObject(JSONObject obj) {
        Map<String, String> out = new HashMap<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            String v = obj.optString(k, "").trim();
            if (!k.isEmpty() && !v.isEmpty()) {
                out.put(k, v);
            }
        }
        return out;
    }

    private boolean isHttpUrl(String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(Locale.US);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    @Override
    protected void onStart() {
        super.onStart();
        initializePlayer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        enterImmersiveMode();
        if (player == null) {
            initializePlayer();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null) {
            resumePositionMs = Math.max(0, player.getCurrentPosition());
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        releasePlayer();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        super.onDestroy();
    }

    private void initializePlayer() {
        if (playlist.isEmpty()) {
            showError(getString(R.string.error_no_stream), "No valid HTTP/HTTPS stream URL was provided.");
            return;
        }
        if (player != null) return;

        PlaylistEntry current = playlist.get(currentIndex);
        DefaultHttpDataSource.Factory httpFactory = buildHttpDataSourceFactory(current.headers);
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(httpFactory))
                .build();
        player.setWakeMode(C.WAKE_MODE_NETWORK);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_BUFFERING) {
                    if (errorOverlay.getVisibility() != View.VISIBLE) {
                        loadingSpinner.setVisibility(View.VISIBLE);
                    }
                } else {
                    loadingSpinner.setVisibility(View.GONE);
                }

                if (playbackState == Player.STATE_READY) {
                    autoRetryCount = 0;
                    hideError();
                } else if (playbackState == Player.STATE_ENDED) {
                    if (autoPlayNext && currentIndex < playlist.size() - 1) {
                        playRelative(1);
                    } else {
                        playerView.showController();
                    }
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                loadingSpinner.setVisibility(View.GONE);
                if (autoRetryCount < MAX_AUTO_RETRIES) {
                    autoRetryCount++;
                    resumePositionMs = player != null ? Math.max(0, player.getCurrentPosition()) : C.TIME_UNSET;
                    handler.removeCallbacks(retryRunnable);
                    handler.postDelayed(retryRunnable, 1200);
                    return;
                }
                String detail = error.getErrorCodeName();
                if (error.getMessage() != null && !error.getMessage().isEmpty()) {
                    detail += " — " + error.getMessage();
                }
                showError(getString(R.string.error_no_stream), detail);
            }
        });

        playerView.setPlayer(player);
        prepareCurrentItem();
    }

    private DefaultHttpDataSource.Factory buildHttpDataSourceFactory(Map<String, String> headers) {
        String ua = defaultUserAgent;
        Map<String, String> reqHeaders = new HashMap<>();
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if ("user-agent".equalsIgnoreCase(entry.getKey())) {
                ua = entry.getValue();
            } else {
                reqHeaders.put(entry.getKey(), entry.getValue());
            }
        }
        DefaultHttpDataSource.Factory factory = new DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000);
        if (!reqHeaders.isEmpty()) {
            factory.setDefaultRequestProperties(reqHeaders);
        }
        return factory;
    }

    private void prepareCurrentItem() {
        handler.removeCallbacks(retryRunnable);
        if (playlist.isEmpty()) return;
        PlaylistEntry entry = playlist.get(currentIndex);
        updateHeaderUi();
        hideError();
        loadingSpinner.setVisibility(View.VISIBLE);

        // Recreate MediaSourceFactory when entry-specific headers differ
        DefaultHttpDataSource.Factory httpFactory = buildHttpDataSourceFactory(entry.headers);
        DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(httpFactory);

        MediaItem.Builder builder = new MediaItem.Builder().setUri(Uri.parse(entry.url));
        String mime = guessMimeType(entry.url, entry.mimeHint);
        if (mime != null) {
            builder.setMimeType(mime);
        }
        MediaItem item = builder.build();

        if (player == null) {
            initializePlayer();
            return;
        }
        player.setMediaSource(mediaSourceFactory.createMediaSource(item));
        if (resumePositionMs != C.TIME_UNSET && resumePositionMs > 0) {
            player.seekTo(resumePositionMs);
        }
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private String normalizeMimeHint(String raw) {
        if (raw == null) return null;
        String norm = raw.split(";")[0].trim().toLowerCase(Locale.US);
        if (norm.contains("mpegurl") || norm.contains("m3u8")) return MimeTypes.APPLICATION_M3U8;
        if (norm.contains("dash") || norm.contains("mpd")) return MimeTypes.APPLICATION_MPD;
        if (norm.contains("matroska") || norm.contains("mkv")) return MimeTypes.VIDEO_MATROSKA;
        if (norm.contains("webm")) return MimeTypes.VIDEO_WEBM;
        if (norm.contains("mp2t")) return MimeTypes.VIDEO_MP2T;
        if (norm.contains("flv")) return "video/x-flv";
        if (norm.contains("quicktime") || norm.contains("mov")) return "video/quicktime";
        if (norm.contains("msvideo") || norm.contains("avi")) return "video/x-msvideo";
        if (norm.contains("mp4")) return MimeTypes.VIDEO_MP4;
        return null;
    }

    private String guessMimeType(String url, String mimeHint) {
        String fromHint = normalizeMimeHint(mimeHint);
        if (fromHint != null) return fromHint;
        String clean = url.split("[?#]")[0].toLowerCase(Locale.US);
        if (clean.endsWith(".m3u8")) return MimeTypes.APPLICATION_M3U8;
        if (clean.endsWith(".mpd")) return MimeTypes.APPLICATION_MPD;
        if (clean.endsWith(".ism") || clean.endsWith(".isml")) return MimeTypes.APPLICATION_SS;
        if (clean.endsWith(".mp4") || clean.endsWith(".m4v")) return MimeTypes.VIDEO_MP4;
        if (clean.endsWith(".mkv")) return MimeTypes.VIDEO_MATROSKA;
        if (clean.endsWith(".webm")) return MimeTypes.VIDEO_WEBM;
        if (clean.endsWith(".ts")) return MimeTypes.VIDEO_MP2T;
        if (clean.endsWith(".avi")) return "video/x-msvideo";
        if (clean.endsWith(".mov")) return "video/quicktime";
        if (clean.endsWith(".flv")) return "video/x-flv";
        // Inspect common query parameters used by extensionless CDN streams
        try {
            Uri u = Uri.parse(url);
            String[] keys = {"ht", "mime", "type", "content-type", "content_type", "format"};
            for (String key : keys) {
                String val = u.getQueryParameter(key);
                String mapped = normalizeMimeHint(val);
                if (mapped != null) return mapped;
            }
        } catch (Exception ignored) { }
        return null;
    }

    private void playRelative(int delta) {
        int target = currentIndex + delta;
        if (target < 0 || target >= playlist.size()) return;
        currentIndex = target;
        resumePositionMs = C.TIME_UNSET;
        autoRetryCount = 0;
        prepareCurrentItem();
    }

    private void updateHeaderUi() {
        boolean hasPrev = currentIndex > 0;
        boolean hasNext = currentIndex < playlist.size() - 1;
        btnPrev.setVisibility(playlist.size() > 1 ? View.VISIBLE : View.GONE);
        btnNext.setVisibility(playlist.size() > 1 ? View.VISIBLE : View.GONE);
        btnErrorNext.setVisibility(hasNext ? View.VISIBLE : View.GONE);
        btnPrev.setEnabled(hasPrev);
        btnNext.setEnabled(hasNext);
        btnPrev.setAlpha(hasPrev ? 1f : 0.4f);
        btnNext.setAlpha(hasNext ? 1f : 0.4f);

        if (!playlist.isEmpty()) {
            PlaylistEntry cur = playlist.get(currentIndex);
            txtTitle.setText(cur.title);
            if (playlist.size() > 1) {
                txtSubtitle.setText(String.format(Locale.US, "%d / %d", currentIndex + 1, playlist.size()));
                txtSubtitle.setVisibility(View.VISIBLE);
            } else {
                txtSubtitle.setVisibility(View.GONE);
            }
        }
    }

    private String resolveFallbackPageUrl() {
        if (isHttpUrl(fallbackPageUrl)) return fallbackPageUrl;
        if (!playlist.isEmpty()) {
            Map<String, String> hdrs = playlist.get(currentIndex).headers;
            for (Map.Entry<String, String> e : hdrs.entrySet()) {
                if ("referer".equalsIgnoreCase(e.getKey()) && isHttpUrl(e.getValue())) {
                    return e.getValue().trim();
                }
            }
        }
        for (Map.Entry<String, String> e : globalHeaders.entrySet()) {
            if ("referer".equalsIgnoreCase(e.getKey()) && isHttpUrl(e.getValue())) {
                return e.getValue().trim();
            }
        }
        return "";
    }

    private void reextractStreamSilently() {
        String siteUrl = resolveFallbackPageUrl();
        if (!isHttpUrl(siteUrl)) return;
        String title = playlist.isEmpty() ? "" : playlist.get(currentIndex).title;
        if (player != null) {
            player.pause();
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(MainActivity.EXTRA_AUTO_EXTRACT_URL, siteUrl);
        intent.putExtra(MainActivity.EXTRA_AUTO_EXTRACT_TITLE, title);
        startActivity(intent);
        finish();
    }

    private void showError(String title, String detail) {
        txtErrorTitle.setText(title);
        txtErrorDetail.setText(detail == null ? "" : detail);
        btnErrorReextract.setVisibility(isHttpUrl(resolveFallbackPageUrl()) ? View.VISIBLE : View.GONE);
        topBar.setVisibility(View.GONE);
        loadingSpinner.setVisibility(View.GONE);
        errorOverlay.setVisibility(View.VISIBLE);
        playerView.hideController();
        btnRetry.post(btnRetry::requestFocus);
    }

    private void hideError() {
        errorOverlay.setVisibility(View.GONE);
        topBar.setVisibility(playerView.isControllerFullyVisible() ? View.VISIBLE : View.GONE);
    }

    private void showTracksDialog() {
        if (player == null) return;
        Tracks tracks = player.getCurrentTracks();
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        // Audio tracks
        boolean foundAudio = false;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            TrackGroup mediaGroup = group.getMediaTrackGroup();
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                foundAudio = true;
                String lang = group.getTrackFormat(i).language;
                String label = group.getTrackFormat(i).label;
                String name = getString(R.string.track_audio_section) + ": "
                        + (label != null && !label.isEmpty() ? label : (lang != null ? lang.toUpperCase(Locale.US) : "Track " + (i + 1)));
                if (group.isTrackSelected(i)) name += " ✓";
                final int trackIdx = i;
                labels.add(name);
                actions.add(() -> applyTrackOverride(C.TRACK_TYPE_AUDIO, mediaGroup, trackIdx));
            }
        }
        if (foundAudio) {
            labels.add(getString(R.string.track_audio_section) + ": " + getString(R.string.track_auto));
            actions.add(() -> clearTrackOverrides(C.TRACK_TYPE_AUDIO));
        }

        // Subtitle tracks
        labels.add(getString(R.string.track_subtitle_section) + ": " + getString(R.string.track_off));
        actions.add(() -> disableTrackType(C.TRACK_TYPE_TEXT));

        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) continue;
            TrackGroup mediaGroup = group.getMediaTrackGroup();
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                String lang = group.getTrackFormat(i).language;
                String label = group.getTrackFormat(i).label;
                String name = getString(R.string.track_subtitle_section) + ": "
                        + (label != null && !label.isEmpty() ? label : (lang != null ? lang.toUpperCase(Locale.US) : "Subtitle " + (i + 1)));
                if (group.isTrackSelected(i)) name += " ✓";
                final int trackIdx = i;
                labels.add(name);
                actions.add(() -> applyTrackOverride(C.TRACK_TYPE_TEXT, mediaGroup, trackIdx));
            }
        }

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.tracks_dialog_title)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    private void applyTrackOverride(int trackType, TrackGroup group, int trackIndex) {
        if (player == null) return;
        TrackSelectionParameters.Builder params = player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(trackType, false)
                .setOverrideForType(new TrackSelectionOverride(group, trackIndex));
        player.setTrackSelectionParameters(params.build());
    }

    private void clearTrackOverrides(int trackType) {
        if (player == null) return;
        TrackSelectionParameters.Builder params = player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(trackType, false)
                .clearOverridesOfType(trackType);
        player.setTrackSelectionParameters(params.build());
    }

    private void disableTrackType(int trackType) {
        if (player == null) return;
        TrackSelectionParameters.Builder params = player.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(trackType)
                .setTrackTypeDisabled(trackType, true);
        player.setTrackSelectionParameters(params.build());
    }

    private void openInExternalPlayer() {
        if (playlist.isEmpty()) return;
        PlaylistEntry entry = playlist.get(currentIndex);
        if (!isHttpUrl(entry.url)) return;
        if (player != null) {
            player.pause();
        }
        String mime = guessMimeType(entry.url, entry.mimeHint);
        if (mime == null) mime = "video/*";
        Uri videoUri = Uri.parse(entry.url);
        // 1) Try VLC directly
        try {
            Intent vlc = new Intent(Intent.ACTION_VIEW);
            vlc.setPackage("org.videolan.vlc");
            vlc.setDataAndType(videoUri, mime);
            vlc.putExtra("title", entry.title);
            startActivity(vlc);
            return;
        } catch (Exception ignored) {
            Toast.makeText(this, R.string.msg_vlc_missing, Toast.LENGTH_SHORT).show();
        }
        // 2) Fallback to generic video player chooser
        try {
            Intent chooser = new Intent(Intent.ACTION_VIEW);
            chooser.setDataAndType(videoUri, "video/*");
            chooser.putExtra("title", entry.title);
            startActivity(Intent.createChooser(chooser, getString(R.string.action_external)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.no_external_player, Toast.LENGTH_SHORT).show();
        }
    }

    private void copyCurrentLink() {
        if (playlist.isEmpty()) return;
        String u = playlist.get(currentIndex).url;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("stream", u));
            Toast.makeText(this, R.string.msg_link_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void releasePlayer() {
        handler.removeCallbacks(retryRunnable);
        if (player != null) {
            resumePositionMs = Math.max(0, player.getCurrentPosition());
            playerView.setPlayer(null);
            player.release();
            player = null;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && player != null && errorOverlay.getVisibility() != View.VISIBLE) {
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                if (player.isPlaying()) player.pause(); else player.play();
                playerView.showController();
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_PLAY) {
                player.play();
                playerView.showController();
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_PAUSE) {
                player.pause();
                playerView.showController();
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_NEXT) {
                playRelative(1);
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                playRelative(-1);
                return true;
            } else if (!playerView.isControllerFullyVisible()) {
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    player.seekTo(Math.min(player.getDuration() > 0 ? player.getDuration() : Long.MAX_VALUE, player.getCurrentPosition() + SEEK_STEP_MS));
                    playerView.showController();
                    return true;
                } else if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    player.seekTo(Math.max(0, player.getCurrentPosition() - SEEK_STEP_MS));
                    playerView.showController();
                    return true;
                } else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                    playerView.showController();
                    topBar.setVisibility(View.VISIBLE);
                    btnTracks.post(btnTracks::requestFocus);
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @SuppressWarnings("deprecation")
    private void enterImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
            );
        }
    }
}
