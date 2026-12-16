package com.tcl.darkglass.browser;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class BrowserActivity extends Activity {

    private static final String PREFS = "cinema_browser_prefs";
    private static final String KEY_SEARCH = "search_engine";
    private static final String KEY_UA = "ua_mode";
    private static final String KEY_ADBLOCK = "adblock";
    private static final String KEY_CURSOR_SPEED = "cursor_speed";

    private static final String UA_DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36";
    private static final String UA_MOBILE = "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36";

    private static final Set<String> AD_DOMAINS = new HashSet<>(Arrays.asList(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "adservice.google.com", "an.yandex.ru", "mc.yandex.ru", "yastatic.net/pcode",
            "ads.yahoo.com", "adnxs.com", "taboola.com", "outbrain.com",
            "criteo.com", "amazon-adsystem.com", "popads.net", "propellerads.com",
            "mgid.com", "adfox.ru", "adriver.ru", "begun.ru", "rtb.sape.ru"
    ));

    private FrameLayout rootLayout;
    private FrameLayout webContainer;
    private LinearLayout homeContainer;
    private FrameLayout overlayContainer;
    private EditText urlInput;
    private ProgressBar progressBar;
    private TextView btnCursor, btnAdblock, btnTabs, infoBlockedText;
    private View cursorView;

    private final List<WebView> tabs = new ArrayList<>();
    private int currentTab = 0;
    private boolean isHomeVisible = true;
    private boolean cursorMode = false;
    private boolean adblockEnabled = true;
    private int blockedCount = 0;
    private int cursorX = 480;
    private int cursorY = 270;
    private int cursorStep = 28;
    private String searchEngine = "google";
    private String uaMode = "desktop";

    private static class Bookmark {
        final String title;
        final String url;
        final String glyph;
        final int colorStart;
        final int colorEnd;
        Bookmark(String title, String url, String glyph, int colorStart, int colorEnd) {
            this.title = title;
            this.url = url;
            this.glyph = glyph;
            this.colorStart = colorStart;
            this.colorEnd = colorEnd;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loadPrefs();
        buildUi();
        createNewTab(null);

        Intent intent = getIntent();
        if (intent != null && intent.getData() != null) {
            openUrl(intent.getData().toString());
        } else {
            showHome();
        }
    }

    private void loadPrefs() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        searchEngine = sp.getString(KEY_SEARCH, "google");
        uaMode = sp.getString(KEY_UA, "desktop");
        adblockEnabled = sp.getBoolean(KEY_ADBLOCK, true);
        cursorStep = sp.getInt(KEY_CURSOR_SPEED, 28);
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable makeGlass(int fill, int stroke, int radDp, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radDp));
        if (strokeDp > 0) gd.setStroke(dp(strokeDp), stroke);
        return gd;
    }

    private void buildUi() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#070A12"));

        // Background image
        ImageView bg = new ImageView(this);
        bg.setImageResource(R.drawable.cinema_bg_gold);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        rootLayout.addView(bg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View darkOverlay = new View(this);
        darkOverlay.setBackgroundColor(Color.parseColor("#B3060912"));
        rootLayout.addView(darkOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        rootLayout.addView(mainCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // === TOP TOOLBAR ===
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(16), dp(10), dp(16), dp(10));
        toolbar.setBackgroundColor(Color.parseColor("#CC0A0E1A"));
        mainCol.addView(toolbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        toolbar.addView(makeBarButton("←", Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) { goBackAction(); }
        }));
        toolbar.addView(makeBarButton("→", Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) {
                WebView w = currentWeb();
                if (!isHomeVisible && w != null && w.canGoForward()) w.goForward();
            }
        }));
        toolbar.addView(makeBarButton("↻", Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) {
                WebView w = currentWeb();
                if (!isHomeVisible && w != null) w.reload();
            }
        }));
        toolbar.addView(makeBarButton("⌂", Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) { showHome(); }
        }));

        // Address / Search input
        urlInput = new EditText(this);
        urlInput.setHint("Поиск или адрес сайта (например: 4pda.to)...");
        urlInput.setHintTextColor(Color.parseColor("#88FFFFFF"));
        urlInput.setTextColor(Color.WHITE);
        urlInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        urlInput.setSingleLine(true);
        urlInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlInput.setPadding(dp(16), dp(8), dp(16), dp(8));
        urlInput.setBackground(makeGlass(Color.parseColor("#99141A2C"), Color.parseColor("#38FFFFFF"), 20, 1));
        LinearLayout.LayoutParams urlLp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        urlLp.leftMargin = dp(8);
        urlLp.rightMargin = dp(8);
        urlInput.setLayoutParams(urlLp);

        urlInput.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                urlInput.setBackground(makeGlass(Color.parseColor("#CC182036"),
                        hasFocus ? Color.parseColor("#38BDF8") : Color.parseColor("#38FFFFFF"), 20, hasFocus ? 2 : 1));
            }
        });
        urlInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    navigateQuery(urlInput.getText().toString().trim());
                    hideKeyboard();
                    return true;
                }
                return false;
            }
        });
        toolbar.addView(urlInput);

        // Virtual Cursor toggle
        btnCursor = makeBarButton("🖱 Курсор", Color.parseColor("#94A3B8"), new View.OnClickListener() {
            @Override public void onClick(View v) { toggleCursorMode(); }
        });
        toolbar.addView(btnCursor);

        // AdBlock toggle
        btnAdblock = makeBarButton("🛡 AdBlock", adblockEnabled ? Color.parseColor("#6EE7B7") : Color.parseColor("#94A3B8"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                adblockEnabled = !adblockEnabled;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ADBLOCK, adblockEnabled).apply();
                updateToggleColors();
                Toast.makeText(BrowserActivity.this, adblockEnabled ? "AdBlock включён" : "AdBlock выключен", Toast.LENGTH_SHORT).show();
            }
        });
        toolbar.addView(btnAdblock);

        // Tabs button
        btnTabs = makeBarButton("❐ 1", Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) { showTabsOverlay(); }
        });
        toolbar.addView(btnTabs);

        // Settings button
        toolbar.addView(makeBarButton("⚙", Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) { showSettingsOverlay(); }
        }));

        // Thin progress bar
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        mainCol.addView(progressBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        // === CONTENT STACK (WebView container + Home Screen) ===
        FrameLayout contentStack = new FrameLayout(this);
        mainCol.addView(contentStack, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        webContainer = new FrameLayout(this);
        contentStack.addView(webContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Home Page UI
        homeContainer = new LinearLayout(this);
        homeContainer.setOrientation(LinearLayout.VERTICAL);
        homeContainer.setGravity(Gravity.CENTER);
        homeContainer.setPadding(dp(36), dp(20), dp(36), dp(20));
        contentStack.addView(homeContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        buildHomePage();

        // Virtual Mouse Cursor overlay
        cursorView = new View(this);
        GradientDrawable curBg = new GradientDrawable();
        curBg.setShape(GradientDrawable.OVAL);
        curBg.setColor(Color.parseColor("#CC38BDF8"));
        curBg.setStroke(dp(2), Color.WHITE);
        cursorView.setBackground(curBg);
        cursorView.setVisibility(View.GONE);
        rootLayout.addView(cursorView, new FrameLayout.LayoutParams(dp(20), dp(20)));

        // Overlay for Settings / Tabs
        overlayContainer = new FrameLayout(this);
        overlayContainer.setBackgroundColor(Color.parseColor("#D9060912"));
        overlayContainer.setVisibility(View.GONE);
        overlayContainer.setPadding(dp(40), dp(30), dp(40), dp(30));
        rootLayout.addView(overlayContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(rootLayout);
        updateToggleColors();
    }

    private void buildHomePage() {
        homeContainer.removeAllViews();

        // Info strip
        LinearLayout infoRow = new LinearLayout(this);
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.bottomMargin = dp(22);
        homeContainer.addView(infoRow, infoLp);

        String nowStr = new SimpleDateFormat("HH:mm • EEE, d MMM", new Locale("ru")).format(new Date());
        infoRow.addView(makeInfoChip("🕒 " + nowStr));
        infoBlockedText = makeInfoChip("🛡 Заблокировано рекламы: " + blockedCount);
        infoRow.addView(infoBlockedText);
        infoRow.addView(makeInfoChip("⚡ Cinema Browser • WebView"));

        TextView heading = new TextView(this);
        heading.setText("БЫСТРЫЕ ЗАКЛАДКИ");
        heading.setTextColor(Color.parseColor("#AAFFFFFF"));
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        heading.setLetterSpacing(0.18f);
        heading.setGravity(Gravity.CENTER);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = dp(16);
        homeContainer.addView(heading, hLp);

        LinearLayout bmRow = new LinearLayout(this);
        bmRow.setOrientation(LinearLayout.HORIZONTAL);
        bmRow.setGravity(Gravity.CENTER);
        bmRow.setClipChildren(false);
        bmRow.setClipToPadding(false);
        bmRow.setPadding(dp(12), dp(10), dp(12), dp(14));
        homeContainer.addView(bmRow);

        Bookmark[] bookmarks = new Bookmark[] {
            new Bookmark("Google", "https://www.google.com", "G", 0xFF1E293B, 0xFF0F172A),
            new Bookmark("Яндекс", "https://ya.ru", "Я", 0xFFDC2626, 0xFF7F1D1D),
            new Bookmark("YouTube", "https://www.youtube.com", "▶", 0xFFEF4444, 0xFF991B1B),
            new Bookmark("4PDA", "https://4pda.to", "4PDA", 0xFF0284C7, 0xFF0C4A6E),
            new Bookmark("Кинопоиск", "https://www.kinopoisk.ru", "КП", 0xFFEA580C, 0xFF18181B),
            new Bookmark("Википедия", "https://ru.wikipedia.org", "W", 0xFF475569, 0xFF1E293B)
        };

        View firstBm = null;
        for (final Bookmark bm : bookmarks) {
            View tile = makeBookmarkTile(bm);
            bmRow.addView(tile);
            if (firstBm == null) firstBm = tile;
        }

        // Helper hint bar
        TextView hint = new TextView(this);
        hint.setText("Совет: на сайтах включите «🖱 Курсор» в верхней панели, чтобы управлять мышкой со стрелок пульта (ОК = клик)");
        hint.setTextColor(Color.parseColor("#99FFFFFF"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(16), dp(20), dp(16), 0);
        homeContainer.addView(hint);

        if (firstBm != null) firstBm.requestFocus();
    }

    private TextView makeInfoChip(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#E6FFFFFF"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(dp(14), dp(6), dp(14), dp(6));
        tv.setBackground(makeGlass(Color.parseColor("#99121828"), Color.parseColor("#2AFFFFFF"), 20, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(5);
        lp.rightMargin = dp(5);
        tv.setLayoutParams(lp);
        return tv;
    }

    private View makeBookmarkTile(final Bookmark bm) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.setFocusable(true);
        wrap.setFocusableInTouchMode(true);
        wrap.setClickable(true);
        wrap.setClipChildren(false);
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT);
        wLp.leftMargin = dp(8);
        wLp.rightMargin = dp(8);
        wrap.setLayoutParams(wLp);

        FrameLayout sq = new FrameLayout(this);
        final int size = dp(78);
        sq.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        sq.setClipToOutline(true);
        sq.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(16));
            }
        });
        sq.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] { bm.colorStart, bm.colorEnd }));

        TextView glyph = new TextView(this);
        glyph.setText(bm.glyph);
        glyph.setTextColor(Color.WHITE);
        glyph.setTextSize(TypedValue.COMPLEX_UNIT_SP, bm.glyph.length() > 2 ? 18 : 26);
        glyph.setTypeface(Typeface.DEFAULT_BOLD);
        glyph.setGravity(Gravity.CENTER);
        sq.addView(glyph, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final View border = new View(this);
        border.setBackground(makeGlass(Color.TRANSPARENT, Color.parseColor("#40FFFFFF"), 16, 2));
        sq.addView(border, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        wrap.addView(sq);

        final TextView title = new TextView(this);
        title.setText(bm.title);
        title.setTextColor(Color.parseColor("#E6FFFFFF"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(6);
        wrap.addView(title, tLp);

        wrap.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.12f : 1.0f).scaleY(hasFocus ? 1.12f : 1.0f).setDuration(140).start();
                border.setBackground(makeGlass(hasFocus ? Color.parseColor("#1AFFFFFF") : Color.TRANSPARENT,
                        hasFocus ? Color.WHITE : Color.parseColor("#40FFFFFF"), 16, hasFocus ? 3 : 2));
            }
        });
        wrap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl(bm.url); }
        });
        return wrap;
    }

    private TextView makeBarButton(String text, final int textColor, View.OnClickListener click) {
        final TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(11), dp(7), dp(11), dp(7));
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        b.setClickable(true);
        b.setBackground(makeGlass(Color.parseColor("#99141A2C"), Color.parseColor("#30FFFFFF"), 18, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        b.setLayoutParams(lp);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                b.setBackground(makeGlass(hasFocus ? Color.parseColor("#44FFFFFF") : Color.parseColor("#99141A2C"),
                        hasFocus ? Color.WHITE : Color.parseColor("#30FFFFFF"), 18, hasFocus ? 2 : 1));
            }
        });
        b.setOnClickListener(click);
        return b;
    }

    private WebView createNewTab(String initialUrl) {
        final WebView wv = new WebView(this);
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setBuiltInZoomControls(false);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setAllowFileAccessFromFileURLs(false);
        ws.setAllowUniversalAccessFromFileURLs(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        ws.setSafeBrowsingEnabled(true);
        ws.setUserAgentString("desktop".equals(uaMode) ? UA_DESKTOP : UA_MOBILE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);

        wv.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (adblockEnabled && request != null && request.getUrl() != null) {
                    String host = request.getUrl().getHost();
                    if (host != null) {
                        String lower = host.toLowerCase(Locale.US);
                        for (String ad : AD_DOMAINS) {
                            if (lower.equals(ad) || lower.endsWith("." + ad)) {
                                blockedCount++;
                                return new WebResourceResponse("text/plain", "utf-8",
                                        new ByteArrayInputStream(new byte[0]));
                            }
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (view == currentWeb() && !isHomeVisible) {
                    urlInput.setText(url);
                }
            }
        });

        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (view == currentWeb() && !isHomeVisible) {
                    progressBar.setProgress(newProgress);
                    progressBar.setVisibility(newProgress < 100 ? View.VISIBLE : View.GONE);
                }
            }
        });

        wv.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimetype, long contentLength) {
                if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) {
                    return;
                }
                try {
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                    String fname = URLUtil.guessFileName(url, contentDisposition, mimetype);
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fname);
                    DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                    if (dm != null) {
                        dm.enqueue(req);
                        Toast.makeText(BrowserActivity.this, "Загрузка начата: " + fname, Toast.LENGTH_LONG).show();
                    }
                } catch (Exception e) {
                    Toast.makeText(BrowserActivity.this, "Ошибка загрузки файла", Toast.LENGTH_SHORT).show();
                }
            }
        });

        tabs.add(wv);
        switchToTab(tabs.size() - 1);
        if (!TextUtils.isEmpty(initialUrl)) {
            openUrl(initialUrl);
        }
        return wv;
    }

    private WebView currentWeb() {
        if (tabs.isEmpty()) return null;
        return tabs.get(Math.max(0, Math.min(currentTab, tabs.size() - 1)));
    }

    private void switchToTab(int idx) {
        currentTab = idx;
        webContainer.removeAllViews();
        WebView w = currentWeb();
        if (w != null) {
            webContainer.addView(w, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            String u = w.getUrl();
            urlInput.setText(u != null ? u : "");
        }
        btnTabs.setText("❐ " + tabs.size());
    }

    private void showHome() {
        isHomeVisible = true;
        cursorMode = false;
        cursorView.setVisibility(View.GONE);
        updateToggleColors();
        homeContainer.setVisibility(View.VISIBLE);
        webContainer.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        urlInput.setText("");
        if (infoBlockedText != null) {
            infoBlockedText.setText("🛡 Заблокировано рекламы: " + blockedCount);
        }
    }

    private void navigateQuery(String raw) {
        if (TextUtils.isEmpty(raw)) return;
        String url;
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            url = raw;
        } else if (raw.contains(".") && !raw.contains(" ")) {
            url = "https://" + raw;
        } else {
            try {
                String q = URLEncoder.encode(raw, "UTF-8");
                if ("yandex".equals(searchEngine)) url = "https://ya.ru/search/?text=" + q;
                else if ("ddg".equals(searchEngine)) url = "https://duckduckgo.com/?q=" + q;
                else url = "https://www.google.com/search?q=" + q;
            } catch (Exception e) {
                url = "https://www.google.com";
            }
        }
        openUrl(url);
    }

    private void openUrl(String url) {
        if (TextUtils.isEmpty(url)) return;
        String lower = url.toLowerCase(Locale.US).trim();
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            Toast.makeText(this, "Разрешены только адреса http:// и https://", Toast.LENGTH_SHORT).show();
            return;
        }
        isHomeVisible = false;
        homeContainer.setVisibility(View.GONE);
        webContainer.setVisibility(View.VISIBLE);
        WebView w = currentWeb();
        if (w == null) w = createNewTab(null);
        urlInput.setText(url);
        w.loadUrl(url);
        // Auto-enable cursor mode on websites for easy remote control
        cursorMode = true;
        cursorView.setVisibility(View.VISIBLE);
        positionCursor();
        updateToggleColors();
    }

    private void toggleCursorMode() {
        if (isHomeVisible) {
            Toast.makeText(this, "Курсор работает при открытом сайте", Toast.LENGTH_SHORT).show();
            return;
        }
        cursorMode = !cursorMode;
        cursorView.setVisibility(cursorMode ? View.VISIBLE : View.GONE);
        if (cursorMode) positionCursor();
        updateToggleColors();
        Toast.makeText(this, cursorMode ? "Режим курсора ВКЛ (Назад — выход)" : "Режим курсора ВЫКЛ", Toast.LENGTH_SHORT).show();
    }

    private void positionCursor() {
        int maxW = Math.max(dp(400), rootLayout.getWidth() - dp(24));
        int maxH = Math.max(dp(250), rootLayout.getHeight() - dp(24));
        cursorX = Math.max(dp(10), Math.min(cursorX, maxW));
        cursorY = Math.max(dp(54), Math.min(cursorY, maxH));
        cursorView.setX(cursorX);
        cursorView.setY(cursorY);
    }

    private void simulateTapAtCursor() {
        WebView w = currentWeb();
        if (w == null) return;
        int[] loc = new int[2];
        w.getLocationOnScreen(loc);
        float tx = cursorX - loc[0] + dp(10);
        float ty = cursorY - loc[1] + dp(10);
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, tx, ty, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, tx, ty, 0);
        w.dispatchTouchEvent(down);
        w.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
    }

    private void updateToggleColors() {
        btnCursor.setTextColor(cursorMode ? Color.parseColor("#38BDF8") : Color.parseColor("#94A3B8"));
        btnAdblock.setTextColor(adblockEnabled ? Color.parseColor("#6EE7B7") : Color.parseColor("#94A3B8"));
    }

    private void goBackAction() {
        if (overlayContainer.getVisibility() == View.VISIBLE) {
            overlayContainer.setVisibility(View.GONE);
            return;
        }
        WebView w = currentWeb();
        if (!isHomeVisible && w != null && w.canGoBack()) {
            w.goBack();
        } else if (!isHomeVisible) {
            showHome();
        } else {
            finish();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (cursorMode && !isHomeVisible && overlayContainer.getVisibility() != View.VISIBLE
                && event.getAction() == KeyEvent.ACTION_DOWN) {
            int code = event.getKeyCode();
            WebView w = currentWeb();
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                cursorX -= cursorStep;
                positionCursor();
                return true;
            } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                cursorX += cursorStep;
                positionCursor();
                return true;
            } else if (code == KeyEvent.KEYCODE_DPAD_UP) {
                if (cursorY <= dp(74) && w != null && w.getScrollY() > 0) {
                    w.scrollBy(0, -dp(120));
                } else if (cursorY <= dp(62)) {
                    // Jump back up to toolbar
                    cursorMode = false;
                    cursorView.setVisibility(View.GONE);
                    updateToggleColors();
                    urlInput.requestFocus();
                } else {
                    cursorY -= cursorStep;
                    positionCursor();
                }
                return true;
            } else if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (cursorY >= rootLayout.getHeight() - dp(54) && w != null) {
                    w.scrollBy(0, dp(120));
                } else {
                    cursorY += cursorStep;
                    positionCursor();
                }
                return true;
            } else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                simulateTapAtCursor();
                return true;
            } else if (code == KeyEvent.KEYCODE_BACK) {
                goBackAction();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            goBackAction();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void showSettingsOverlay() {
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(28), dp(22), dp(28), dp(22));
        panel.setBackground(makeGlass(Color.parseColor("#EB101626"), Color.parseColor("#38FFFFFF"), 20, 1));
        overlayContainer.addView(panel, new FrameLayout.LayoutParams(
                dp(580), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView title = new TextView(this);
        title.setText("⚙ НАСТРОЙКИ CINEMA BROWSER");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(14));
        panel.addView(title);

        View firstBtn = makeSettingRow(panel, "Поисковик по умолчанию", searchEngine.toUpperCase(), new View.OnClickListener() {
            @Override public void onClick(View v) {
                if ("google".equals(searchEngine)) searchEngine = "yandex";
                else if ("yandex".equals(searchEngine)) searchEngine = "ddg";
                else searchEngine = "google";
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_SEARCH, searchEngine).apply();
                showSettingsOverlay();
            }
        });

        makeSettingRow(panel, "Режим сайтов (User-Agent)", "desktop".equals(uaMode) ? "ПК (Desktop)" : "Мобильный", new View.OnClickListener() {
            @Override public void onClick(View v) {
                uaMode = "desktop".equals(uaMode) ? "mobile" : "desktop";
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_UA, uaMode).apply();
                for (WebView w : tabs) {
                    w.getSettings().setUserAgentString("desktop".equals(uaMode) ? UA_DESKTOP : UA_MOBILE);
                }
                showSettingsOverlay();
            }
        });

        makeSettingRow(panel, "🛡 Блокировка рекламы (AdBlock)", adblockEnabled ? "Включена" : "Выключена", new View.OnClickListener() {
            @Override public void onClick(View v) {
                adblockEnabled = !adblockEnabled;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ADBLOCK, adblockEnabled).apply();
                updateToggleColors();
                showSettingsOverlay();
            }
        });

        makeSettingRow(panel, "🖱 Скорость курсора пульта", cursorStep + " px", new View.OnClickListener() {
            @Override public void onClick(View v) {
                cursorStep = cursorStep == 20 ? 28 : (cursorStep == 28 ? 42 : 20);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_CURSOR_SPEED, cursorStep).apply();
                showSettingsOverlay();
            }
        });

        makeSettingRow(panel, "🗑 Очистить кэш и cookies", "Очистить", new View.OnClickListener() {
            @Override public void onClick(View v) {
                for (WebView w : tabs) w.clearCache(true);
                CookieManager.getInstance().removeAllCookies(null);
                Toast.makeText(BrowserActivity.this, "Кэш и cookies очищены", Toast.LENGTH_SHORT).show();
            }
        });

        TextView closeBtn = makeBarButton("✕ Закрыть настройки", Color.parseColor("#FCA5A5"), new View.OnClickListener() {
            @Override public void onClick(View v) { overlayContainer.setVisibility(View.GONE); }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        cLp.gravity = Gravity.CENTER_HORIZONTAL;
        cLp.topMargin = dp(14);
        panel.addView(closeBtn, cLp);

        if (firstBtn != null) firstBtn.requestFocus();
    }

    private View makeSettingRow(LinearLayout parent, String label, String value, View.OnClickListener click) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setPadding(dp(16), dp(11), dp(16), dp(11));
        row.setBackground(makeGlass(Color.parseColor("#88161E34"), Color.parseColor("#2AFFFFFF"), 12, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(Color.WHITE);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        row.addView(lTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView vTv = new TextView(this);
        vTv.setText(value);
        vTv.setTextColor(Color.parseColor("#38BDF8"));
        vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        vTv.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(vTv);

        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                row.setBackground(makeGlass(hasFocus ? Color.parseColor("#33FFFFFF") : Color.parseColor("#88161E34"),
                        hasFocus ? Color.WHITE : Color.parseColor("#2AFFFFFF"), 12, hasFocus ? 2 : 1));
            }
        });
        row.setOnClickListener(click);
        parent.addView(row);
        return row;
    }

    private void showTabsOverlay() {
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(26), dp(22), dp(26), dp(22));
        panel.setBackground(makeGlass(Color.parseColor("#EB101626"), Color.parseColor("#38FFFFFF"), 20, 1));
        overlayContainer.addView(panel, new FrameLayout.LayoutParams(
                dp(520), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView title = new TextView(this);
        title.setText("❐ ВКЛАДКИ (" + tabs.size() + ")");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(12));
        panel.addView(title);

        View first = null;
        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            WebView w = tabs.get(i);
            String t = w.getTitle();
            if (TextUtils.isEmpty(t)) t = "Новая вкладка #" + (i + 1);
            View r = makeSettingRow(panel, t, idx == currentTab ? "Активна" : "Открыть", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    switchToTab(idx);
                    overlayContainer.setVisibility(View.GONE);
                    if (TextUtils.isEmpty(tabs.get(idx).getUrl())) showHome();
                    else {
                        isHomeVisible = false;
                        homeContainer.setVisibility(View.GONE);
                        webContainer.setVisibility(View.VISIBLE);
                    }
                }
            });
            if (first == null) first = r;
        }

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER);
        btns.setPadding(0, dp(10), 0, 0);
        panel.addView(btns);

        btns.addView(makeBarButton("+ Новая вкладка", Color.parseColor("#6EE7B7"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                createNewTab(null);
                overlayContainer.setVisibility(View.GONE);
                showHome();
            }
        }));
        btns.addView(makeBarButton("✕ Закрыть", Color.parseColor("#FCA5A5"), new View.OnClickListener() {
            @Override public void onClick(View v) { overlayContainer.setVisibility(View.GONE); }
        }));

        if (first != null) first.requestFocus();
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && urlInput != null) {
            imm.hideSoftInputFromWindow(urlInput.getWindowToken(), 0);
        }
    }
}
