package com.tcl.darkglass.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final String PREFS = "dark_glass_prefs";
    private static final String KEY_WALLPAPER = "wallpaper_id";
    private static final String KEY_AUTO_CLEAN = "auto_clean_ram";
    private static final String KEY_NIGHT_MODE = "night_mode";
    private static final String KEY_MAIN_ORDER = "main_row_order";
    private static final String KEY_WEATHER_CACHE = "weather_cache";
    private static final String KEY_SPEED_CACHE = "real_speed_mbps";

    private static final List<String> DEFAULT_ORDER = Arrays.asList(
            "io.lift.app",
            "ru.twicker.lampa",
            "ru.kinopoisk.tv",
            "ru.more.play",
            "com.google.android.youtube.tv",
            "com.tcl.darkglass.browser"
    );

    private ImageView bgImage;
    private View nightDimmerOverlay;
    private TextView clockText, dateText, brandSubText, sectionTitleText;
    private TextView torrStatusText, wifiStatusText;
    private TextView weatherIconText, weatherTempText, weatherCityText;
    private View torrDot;
    private LinearLayout torrPill, wifiPillBtn, weatherCard, hudCard, dockRow;
    private LinearLayout nightModeBtn;
    private TextView ramLabelText, romLabelText, ramValueText, romValueText, activeDescText;
    private View ramBarFill, romBarFill;
    private FrameLayout ramBarTrack, romBarTrack;
    private LinearLayout volumeHudPill;
    private TextView volIconText, volPctText;
    private View volBarFill;
    private FrameLayout volBarTrack;
    private FrameLayout rootLayout;
    private LinearLayout mainCol;
    private FrameLayout overlayContainer;
    private LinearLayout mainTilesRow;
    private View firstFocusableTile;

    private final List<View> dockButtons = new ArrayList<>();
    private final Map<String, MainAppSpec> builtinSpecs = new HashMap<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private boolean isRunning = false;
    private boolean hasPausedOnce = false;
    private long lastAutoCleanMs = 0L;
    private boolean nightModeOn = false;
    private long lastRxBytes = -1L;
    private long lastRxTimeMs = 0L;
    private double liveRxMbps = 0.0;

    // Move / Reorder mode state
    private String movingPkg = null;
    private long moveModeStartedAtMs = 0L;

    private static class WallpaperOption {
        final String id;
        final String title;
        final String desc;
        final int resId;
        WallpaperOption(String id, String title, String desc, int resId) {
            this.id = id;
            this.title = title;
            this.desc = desc;
            this.resId = resId;
        }
    }

    private static class MainAppSpec {
        final String label;
        final String pkg;
        final String desc;
        final String fallbackGlyph;
        final int colorStart;
        final int colorEnd;
        final boolean isAllApps;

        MainAppSpec(String label, String pkg, String desc, String fallbackGlyph,
                    int colorStart, int colorEnd, boolean isAllApps) {
            this.label = label;
            this.pkg = pkg;
            this.desc = desc;
            this.fallbackGlyph = fallbackGlyph;
            this.colorStart = colorStart;
            this.colorEnd = colorEnd;
            this.isAllApps = isAllApps;
        }
    }

    private WallpaperOption[] wallpapers;

    private final Runnable telemetryRunnable = new Runnable() {
        @Override public void run() {
            if (!isRunning) return;
            updateClockAndTelemetry();
            handler.postDelayed(this, 2000);
        }
    };

    private final Runnable torrCheckRunnable = new Runnable() {
        @Override public void run() {
            if (!isRunning) return;
            checkTorrServeAsync();
            handler.postDelayed(this, 10000);
        }
    };

    private final Runnable weatherAndSpeedRunnable = new Runnable() {
        @Override public void run() {
            if (!isRunning) return;
            fetchWeatherAsync();
            handler.postDelayed(this, 30 * 60 * 1000);
        }
    };

    private static volatile MainActivity activeInstance;

    public static MainActivity getActiveInstance() {
        return activeInstance;
    }

    public boolean isLauncherForeground() {
        return isRunning && !isFinishing() && !isDestroyed();
    }

    public void showVolumeHudFromService(final AudioManager am) {
        handler.post(new Runnable() {
            @Override public void run() {
                if (isLauncherForeground()) {
                    showCustomVolumeHud(am);
                }
            }
        });
    }

    private final BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            // Volume overlay is now rendered cleanly by CinemaPowerService over the right-edge bar
        }
    };
    private boolean volumeReceiverRegistered = false;

    private final Runnable hideVolumeHudRunnable = new Runnable() {
        @Override public void run() {
            if (volumeHudPill != null) {
                volumeHudPill.animate().alpha(0f).setDuration(220).withEndAction(new Runnable() {
                    @Override public void run() {
                        if (volumeHudPill != null) volumeHudPill.setVisibility(View.GONE);
                    }
                }).start();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        wallpapers = new WallpaperOption[] {
            new WallpaperOption("gold", "Золото и бархат", "Классический зал Art Deco", R.drawable.cinema_bg_gold),
            new WallpaperOption("projector", "Кинозал и проектор", "Атмосферный зал с лучом проектора", R.drawable.cinema_bg_projector),
            new WallpaperOption("neon", "IMAX Неон", "Тёмный обсидиан с неоновой подсветкой", R.drawable.cinema_bg_neon),
            new WallpaperOption("dolby", "Dolby Atmos", "Приватный тёмный кинозал премиум-класса", R.drawable.cinema_bg_dolby)
        };

        initBuiltinSpecs();
        nightModeOn = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_NIGHT_MODE, false);
        lastRxBytes = readKernelRxBytes();
        lastRxTimeMs = SystemClock.elapsedRealtime();

        buildUi();
        loadCachedWeather();
        applyThemeProfile();
        refreshMainTiles(null);
        startTorrServeSilently();
    }

    private void initBuiltinSpecs() {
        builtinSpecs.put("io.lift.app", new MainAppSpec("LIFT", "io.lift.app", "Кинотеатр LIFT • Долгий ОК — переместить", "LF", 0xFFF43F5E, 0xFF881337, false));
        builtinSpecs.put("ru.twicker.lampa", new MainAppSpec("Lampa", "ru.twicker.lampa", "Фильмы и торренты • Долгий ОК — переместить", "LA", 0xFFF59E0B, 0xFF9A3412, false));
        builtinSpecs.put("ru.kinopoisk.tv", new MainAppSpec("Кинопоиск", "ru.kinopoisk.tv", "Онлайн-кинотеатр • Долгий ОК — переместить", "КП", 0xFFFF6B00, 0xFF18181B, false));
        builtinSpecs.put("ru.more.play", new MainAppSpec("Okko", "ru.more.play", "Кино и спорт • Долгий ОК — переместить", "ok", 0xFF7C3AED, 0xFF312E81, false));
        builtinSpecs.put("com.google.android.youtube.tv", new MainAppSpec("YouTube", "com.google.android.youtube.tv", "YouTube Android TV • Долгий ОК — переместить", "▶", 0xFFEF4444, 0xFF991B1B, false));
        builtinSpecs.put("com.tcl.darkglass.browser", new MainAppSpec("Браузер", "com.tcl.darkglass.browser", "Cinema Browser • Долгий ОК — переместить", "🌐", 0xFF0EA5E9, 0xFF1E3A8A, false));
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeInstance = this;
        isRunning = true;

        if (hasPausedOnce && isAutoCleanEnabled()) {
            long now = System.currentTimeMillis();
            if (now - lastAutoCleanMs > 12000L) {
                lastAutoCleanMs = now;
                cleanRam(true);
            }
        }

        updateClockAndTelemetry();
        if (!volumeReceiverRegistered) {
            IntentFilter vf = new IntentFilter();
            vf.addAction("android.media.VOLUME_CHANGED_ACTION");
            vf.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
            registerReceiver(volumeReceiver, vf);
            volumeReceiverRegistered = true;
        }
        handler.removeCallbacks(telemetryRunnable);
        handler.post(telemetryRunnable);
        handler.removeCallbacks(torrCheckRunnable);
        handler.post(torrCheckRunnable);
        handler.removeCallbacks(weatherAndSpeedRunnable);
        handler.post(weatherAndSpeedRunnable);
    }

    @Override
    protected void onPause() {
        super.onPause();
        isRunning = false;
        if (activeInstance == this) activeInstance = null;
        hasPausedOnce = true;
        movingPkg = null;
        if (volumeReceiverRegistered) {
            try { unregisterReceiver(volumeReceiver); } catch (Exception ignored) {}
            volumeReceiverRegistered = false;
        }
        handler.removeCallbacks(telemetryRunnable);
        handler.removeCallbacks(torrCheckRunnable);
        handler.removeCallbacks(weatherAndSpeedRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isRunning = false;
        handler.removeCallbacksAndMessages(null);
        executor.shutdownNow();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (movingPkg != null) {
            int code = event.getKeyCode();
            // Ignore key-up and key-repeats from the initial long-press that activated Move Mode
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                if (SystemClock.uptimeMillis() - moveModeStartedAtMs < 650L) {
                    return true;
                }
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    String saved = movingPkg;
                    movingPkg = null;
                    Toast.makeText(this, "Порядок иконок сохранён", Toast.LENGTH_SHORT).show();
                    refreshMainTiles(saved);
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    movePkgInOrder(movingPkg, -1);
                    return true;
                } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    movePkgInOrder(movingPkg, 1);
                    return true;
                } else if (code == KeyEvent.KEYCODE_DPAD_DOWN && !DEFAULT_ORDER.contains(movingPkg)) {
                    String removed = movingPkg;
                    movingPkg = null;
                    removePkgFromOrder(removed);
                    Toast.makeText(this, "Приложение убрано с главного экрана", Toast.LENGTH_SHORT).show();
                    refreshMainTiles(null);
                    return true;
                } else if (code == KeyEvent.KEYCODE_BACK) {
                    String kept = movingPkg;
                    movingPkg = null;
                    refreshMainTiles(kept);
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (overlayContainer.getVisibility() == View.VISIBLE) {
                closeOverlay();
                return true;
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private boolean isAutoCleanEnabled() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_AUTO_CLEAN, true);
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable makeGlass(int fillColor, int strokeColor, int radiusDp, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) gd.setStroke(dp(strokeDp), strokeColor);
        return gd;
    }

    // Theme-aware colors for Day Dark Glass vs Full Night Theme
    private int cardBgColor() {
        return nightModeOn ? Color.parseColor("#EB050507") : Color.parseColor("#99101422");
    }

    private int cardBorderColor() {
        return nightModeOn ? Color.parseColor("#33D4A373") : Color.parseColor("#33FFFFFF");
    }

    private int primaryTextColor() {
        return nightModeOn ? Color.parseColor("#C2B5A3") : Color.WHITE;
    }

    private int secondaryTextColor() {
        return nightModeOn ? Color.parseColor("#7D7366") : Color.parseColor("#B8FFFFFF");
    }

    private int focusBgColor() {
        return nightModeOn ? Color.parseColor("#33D4A373") : Color.parseColor("#38FFFFFF");
    }

    private int focusBorderColor() {
        return nightModeOn ? Color.parseColor("#D4A373") : Color.WHITE;
    }

    private ColorMatrixColorFilter createNightIconFilter() {
        // Desaturate and apply warm low-luminance night cinema filter (eliminates harsh white/blue glare)
        ColorMatrix sat = new ColorMatrix();
        sat.setSaturation(0.38f);
        ColorMatrix dim = new ColorMatrix(new float[] {
                0.56f, 0, 0, 0, 0,
                0, 0.50f, 0, 0, 0,
                0, 0, 0.42f, 0, 0,
                0, 0, 0, 1.0f, 0
        });
        sat.postConcat(dim);
        return new ColorMatrixColorFilter(sat);
    }

    private void buildUi() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#040508"));

        bgImage = new ImageView(this);
        bgImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        rootLayout.addView(bgImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View vignette = new View(this);
        GradientDrawable vigGrad = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { Color.parseColor("#88060810"), Color.parseColor("#4D060810"), Color.parseColor("#CC060810") });
        vignette.setBackground(vigGrad);
        rootLayout.addView(vignette, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        mainCol.setPadding(dp(34), dp(24), dp(34), dp(22));
        rootLayout.addView(mainCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // === TOP BAR ===
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.TOP);
        mainCol.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout topLeft = new LinearLayout(this);
        topLeft.setOrientation(LinearLayout.VERTICAL);
        topBar.addView(topLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout clockRow = new LinearLayout(this);
        clockRow.setOrientation(LinearLayout.HORIZONTAL);
        clockRow.setGravity(Gravity.CENTER_VERTICAL);
        topLeft.addView(clockRow);

        clockText = new TextView(this);
        clockText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 35);
        clockText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clockRow.addView(clockText);

        LinearLayout dateCol = new LinearLayout(this);
        dateCol.setOrientation(LinearLayout.VERTICAL);
        dateCol.setPadding(dp(12), 0, 0, 0);
        clockRow.addView(dateCol);

        dateText = new TextView(this);
        dateText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dateCol.addView(dateText);

        brandSubText = new TextView(this);
        brandSubText.setText("TCL Cinema OS v1.5 • Dark Glass");
        brandSubText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        dateCol.addView(brandSubText);

        LinearLayout pillsRow = new LinearLayout(this);
        pillsRow.setOrientation(LinearLayout.HORIZONTAL);
        pillsRow.setPadding(0, dp(8), 0, 0);
        topLeft.addView(pillsRow);

        // TorrServe pill
        torrPill = new LinearLayout(this);
        torrPill.setOrientation(LinearLayout.HORIZONTAL);
        torrPill.setGravity(Gravity.CENTER_VERTICAL);
        torrPill.setPadding(dp(10), dp(4), dp(12), dp(4));
        torrDot = new View(this);
        GradientDrawable dotDrawable = new GradientDrawable();
        dotDrawable.setShape(GradientDrawable.OVAL);
        dotDrawable.setColor(Color.parseColor("#F59E0B"));
        torrDot.setBackground(dotDrawable);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.rightMargin = dp(6);
        torrPill.addView(torrDot, dotLp);

        torrStatusText = new TextView(this);
        torrStatusText.setText("TorrServe...");
        torrStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        torrPill.addView(torrStatusText);
        pillsRow.addView(torrPill);

        // Clickable Wi-Fi + IP + Real Internet Speed pill
        wifiPillBtn = new LinearLayout(this);
        wifiPillBtn.setOrientation(LinearLayout.HORIZONTAL);
        wifiPillBtn.setGravity(Gravity.CENTER_VERTICAL);
        wifiPillBtn.setPadding(dp(10), dp(4), dp(12), dp(4));
        wifiPillBtn.setFocusable(true);
        wifiPillBtn.setFocusableInTouchMode(true);
        wifiPillBtn.setClickable(true);
        LinearLayout.LayoutParams wifiPillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wifiPillLp.leftMargin = dp(8);

        View wifiDot = new View(this);
        GradientDrawable wDot = new GradientDrawable();
        wDot.setShape(GradientDrawable.OVAL);
        wDot.setColor(Color.parseColor("#38BDF8"));
        wifiDot.setBackground(wDot);
        LinearLayout.LayoutParams wDotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        wDotLp.rightMargin = dp(6);
        wifiPillBtn.addView(wifiDot, wDotLp);

        wifiStatusText = new TextView(this);
        wifiStatusText.setText("Wi-Fi");
        wifiStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        wifiPillBtn.addView(wifiStatusText);

        wifiPillBtn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.07f : 1.0f).scaleY(hasFocus ? 1.07f : 1.0f).setDuration(120).start();
                wifiPillBtn.setBackground(makeGlass(
                        hasFocus ? focusBgColor() : cardBgColor(),
                        hasFocus ? focusBorderColor() : cardBorderColor(), 20, hasFocus ? 2 : 1));
                if (hasFocus) {
                    activeDescText.setText("Wi-Fi — Нажмите ОК для настроек сети (показана реальная скорость интернета)");
                }
            }
        });
        wifiPillBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openWifiSettings(); }
        });
        pillsRow.addView(wifiPillBtn, wifiPillLp);

        // Weather Card in Header
        weatherCard = new LinearLayout(this);
        weatherCard.setOrientation(LinearLayout.HORIZONTAL);
        weatherCard.setGravity(Gravity.CENTER_VERTICAL);
        weatherCard.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams weatherLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        weatherLp.rightMargin = dp(12);
        topBar.addView(weatherCard, weatherLp);

        weatherIconText = new TextView(this);
        weatherIconText.setText("☁");
        weatherIconText.setTextColor(Color.parseColor("#D4A373"));
        weatherIconText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        LinearLayout.LayoutParams wiLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wiLp.rightMargin = dp(8);
        weatherCard.addView(weatherIconText, wiLp);

        LinearLayout wTextCol = new LinearLayout(this);
        wTextCol.setOrientation(LinearLayout.VERTICAL);
        weatherCard.addView(wTextCol);

        weatherTempText = new TextView(this);
        weatherTempText.setText("—°C");
        weatherTempText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        weatherTempText.setTypeface(Typeface.DEFAULT_BOLD);
        wTextCol.addView(weatherTempText);

        weatherCityText = new TextView(this);
        weatherCityText.setText("Погода");
        weatherCityText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        wTextCol.addView(weatherCityText);

        // Top-Right Corner: Live RAM & Storage HUD
        hudCard = new LinearLayout(this);
        hudCard.setOrientation(LinearLayout.VERTICAL);
        hudCard.setPadding(dp(14), dp(10), dp(14), dp(10));
        topBar.addView(hudCard, new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout ramHeader = new LinearLayout(this);
        ramHeader.setOrientation(LinearLayout.HORIZONTAL);
        ramLabelText = new TextView(this);
        ramLabelText.setText("ОЗУ");
        ramLabelText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ramLabelText.setTypeface(Typeface.DEFAULT_BOLD);
        ramHeader.addView(ramLabelText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ramValueText = new TextView(this);
        ramValueText.setText("— / — ГБ");
        ramValueText.setTextColor(Color.parseColor("#6EE7B7"));
        ramValueText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ramValueText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        ramHeader.addView(ramValueText);
        hudCard.addView(ramHeader);

        ramBarTrack = new FrameLayout(this);
        ramBarTrack.setBackground(makeGlass(Color.parseColor("#24FFFFFF"), Color.TRANSPARENT, 4, 0));
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        trackLp.topMargin = dp(4);
        trackLp.bottomMargin = dp(8);
        hudCard.addView(ramBarTrack, trackLp);

        ramBarFill = new View(this);
        ramBarFill.setBackground(makeGlass(Color.parseColor("#34D399"), Color.TRANSPARENT, 4, 0));
        ramBarTrack.addView(ramBarFill, new FrameLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout romHeader = new LinearLayout(this);
        romHeader.setOrientation(LinearLayout.HORIZONTAL);
        romLabelText = new TextView(this);
        romLabelText.setText("Память");
        romLabelText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        romLabelText.setTypeface(Typeface.DEFAULT_BOLD);
        romHeader.addView(romLabelText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        romValueText = new TextView(this);
        romValueText.setText("— / — ГБ");
        romValueText.setTextColor(Color.parseColor("#7DD3FC"));
        romValueText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        romValueText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        romHeader.addView(romValueText);
        hudCard.addView(romHeader);

        romBarTrack = new FrameLayout(this);
        romBarTrack.setBackground(makeGlass(Color.parseColor("#24FFFFFF"), Color.TRANSPARENT, 4, 0));
        LinearLayout.LayoutParams romTrackLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        romTrackLp.topMargin = dp(4);
        hudCard.addView(romBarTrack, romTrackLp);

        romBarFill = new View(this);
        romBarFill.setBackground(makeGlass(Color.parseColor("#38BDF8"), Color.TRANSPARENT, 4, 0));
        romBarTrack.addView(romBarFill, new FrameLayout.LayoutParams(dp(80), ViewGroup.LayoutParams.MATCH_PARENT));

        // === CENTER AREA ===
        LinearLayout centerBox = new LinearLayout(this);
        centerBox.setOrientation(LinearLayout.VERTICAL);
        centerBox.setGravity(Gravity.CENTER);
        mainCol.addView(centerBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        sectionTitleText = new TextView(this);
        sectionTitleText.setText("КИНОТЕАТР И ПРИЛОЖЕНИЯ");
        sectionTitleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sectionTitleText.setLetterSpacing(0.18f);
        sectionTitleText.setGravity(Gravity.CENTER);
        sectionTitleText.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        secLp.bottomMargin = dp(16);
        centerBox.addView(sectionTitleText, secLp);

        HorizontalScrollView hScroll = new HorizontalScrollView(this);
        hScroll.setHorizontalScrollBarEnabled(false);
        hScroll.setFillViewport(true);
        hScroll.setClipChildren(false);
        hScroll.setClipToPadding(false);
        centerBox.addView(hScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mainTilesRow = new LinearLayout(this);
        mainTilesRow.setOrientation(LinearLayout.HORIZONTAL);
        mainTilesRow.setGravity(Gravity.CENTER);
        mainTilesRow.setClipChildren(false);
        mainTilesRow.setClipToPadding(false);
        mainTilesRow.setPadding(dp(12), dp(14), dp(12), dp(14));
        hScroll.addView(mainTilesRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // === BOTTOM CENTERED DOCK ===
        dockRow = new LinearLayout(this);
        dockRow.setOrientation(LinearLayout.HORIZONTAL);
        dockRow.setGravity(Gravity.CENTER);
        dockRow.setClipChildren(false);
        dockRow.setClipToPadding(false);
        dockRow.setPadding(0, dp(6), 0, dp(10));
        mainCol.addView(dockRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        rebuildDockButtons();

        activeDescText = new TextView(this);
        activeDescText.setText("TCL Cinema OS — выберите приложение пультом (долгий ОК — переместить)");
        activeDescText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        activeDescText.setGravity(Gravity.CENTER);
        mainCol.addView(activeDescText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        overlayContainer = new FrameLayout(this);
        overlayContainer.setBackgroundColor(Color.parseColor("#E605060A"));
        overlayContainer.setVisibility(View.GONE);
        overlayContainer.setPadding(dp(40), dp(28), dp(40), dp(28));
        rootLayout.addView(overlayContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Custom Volume HUD Pill (bottom-center above dock, themed for Day & Night)
        volumeHudPill = new LinearLayout(this);
        volumeHudPill.setOrientation(LinearLayout.HORIZONTAL);
        volumeHudPill.setGravity(Gravity.CENTER_VERTICAL);
        volumeHudPill.setPadding(dp(18), dp(10), dp(18), dp(10));
        volumeHudPill.setVisibility(View.GONE);
        volumeHudPill.setAlpha(0f);

        volIconText = new TextView(this);
        volIconText.setText("🔊");
        volIconText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        LinearLayout.LayoutParams viLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        viLp.rightMargin = dp(12);
        volumeHudPill.addView(volIconText, viLp);

        volBarTrack = new FrameLayout(this);
        volBarTrack.setBackground(makeGlass(Color.parseColor("#2AFFFFFF"), Color.TRANSPARENT, 5, 0));
        LinearLayout.LayoutParams vtLp = new LinearLayout.LayoutParams(dp(200), dp(8));
        vtLp.rightMargin = dp(12);
        volumeHudPill.addView(volBarTrack, vtLp);

        volBarFill = new View(this);
        volBarFill.setBackground(makeGlass(Color.parseColor("#38BDF8"), Color.TRANSPARENT, 5, 0));
        volBarTrack.addView(volBarFill, new FrameLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.MATCH_PARENT));

        volPctText = new TextView(this);
        volPctText.setText("50%");
        volPctText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        volPctText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        volumeHudPill.addView(volPctText);

        FrameLayout.LayoutParams volHudLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        volHudLp.bottomMargin = dp(78);
        rootLayout.addView(volumeHudPill, volHudLp);

        // Night mode gentle low-luminance veil over bright icons
        nightDimmerOverlay = new View(this);
        nightDimmerOverlay.setBackgroundColor(Color.parseColor("#47030206"));
        nightDimmerOverlay.setClickable(false);
        nightDimmerOverlay.setFocusable(false);
        nightDimmerOverlay.setVisibility(View.GONE);
        rootLayout.addView(nightDimmerOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Branded TCL Cinema OS animated boot splash overlay (shows briefly on cold launcher start)
        final FrameLayout splashOverlay = new FrameLayout(this);
        splashOverlay.setBackgroundColor(Color.BLACK);
        ImageView splashImg = new ImageView(this);
        splashImg.setImageResource(R.drawable.screensaver_tcl_cinema_os);
        splashImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        splashOverlay.addView(splashImg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootLayout.addView(splashOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        handler.postDelayed(new Runnable() {
            @Override public void run() {
                splashOverlay.animate().alpha(0f).setDuration(450).withEndAction(new Runnable() {
                    @Override public void run() {
                        rootLayout.removeView(splashOverlay);
                    }
                }).start();
            }
        }, 1400);

        setContentView(rootLayout);
    }

    private void rebuildDockButtons() {
        dockRow.removeAllViews();
        dockButtons.clear();

        int normalTxt = nightModeOn ? Color.parseColor("#9DA8B8") : Color.WHITE;
        int greenTxt = nightModeOn ? Color.parseColor("#52B788") : Color.parseColor("#6EE7B7");
        int amberTxt = nightModeOn ? Color.parseColor("#C9A25B") : Color.parseColor("#FDE047");
        int redTxt = nightModeOn ? Color.parseColor("#C97A7A") : Color.parseColor("#FCA5A5");

        dockRow.addView(makeDockButton("TorrServe", "Локальный торрент-сервер MatriX", normalTxt, new View.OnClickListener() {
            @Override public void onClick(View v) { openAppOrStore("ru.yourok.torrserve", "TorrServe"); }
        }));
        dockRow.addView(makeDockButton("Входы / HDMI", "Выбор всех входов: HDMI, AV, ТВ, USB", normalTxt, new View.OnClickListener() {
            @Override public void onClick(View v) { showInputsOverlay(); }
        }));
        dockRow.addView(makeDockButton("⚡ Очистить ОЗУ", "Закрыть все свёрнутые фоновые приложения", greenTxt, new View.OnClickListener() {
            @Override public void onClick(View v) { cleanRam(false); }
        }));

        nightModeBtn = makeIconDockButton(R.drawable.ic_moon_btn, null,
                nightModeOn ? "Ночной профиль (ВКЛ)" : "Ночной профиль (ВЫКЛ)",
                "Переключить полноценную тёмную ночную тему и фон", amberTxt, new View.OnClickListener() {
            @Override public void onClick(View v) {
                nightModeOn = !nightModeOn;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_NIGHT_MODE, nightModeOn).apply();
                applyThemeProfile();
                refreshMainTiles(null);
                if (nightModeBtn != null) nightModeBtn.requestFocus();
                Toast.makeText(MainActivity.this,
                        nightModeOn ? "Ночной профиль включён" : "Дневной профиль Dark Glass", Toast.LENGTH_SHORT).show();
            }
        });
        dockRow.addView(nightModeBtn);

        dockRow.addView(makeDockButton("⚙ Настройки", "Фон, автоочистка ОЗУ, тест скорости, заставка и настройки ТВ", normalTxt, new View.OnClickListener() {
            @Override public void onClick(View v) { showSettingsOverlay(); }
        }));
        dockRow.addView(makeDockButton("↻ Перезагрузка", "Открыть системное меню перезагрузки", amberTxt, new View.OnClickListener() {
            @Override public void onClick(View v) {
                CinemaPowerService svc = CinemaPowerService.getInstance();
                if (svc != null) {
                    svc.openPowerDialog();
                } else {
                    Toast.makeText(MainActivity.this,
                            "Служба питания не активна — открываю Настройки ТВ", Toast.LENGTH_SHORT).show();
                    try {
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                    } catch (Exception ignored) {}
                }
            }
        }));
        dockRow.addView(makeIconDockButton(R.drawable.ic_power_btn, "Выключить", "Выключить ТВ",
                "Выключить экран / перевести ТВ в сон", redTxt, new View.OnClickListener() {
            @Override public void onClick(View v) { showPowerConfirm(false); }
        }));
    }

    private void applyThemeProfile() {
        // 1. Background image: Night Mode uses dedicated ultra-dark cinema_bg_night
        if (nightModeOn) {
            bgImage.setImageResource(R.drawable.cinema_bg_night);
        } else {
            applySavedWallpaper();
        }

        // 2. Soft low-luminance veil
        if (nightDimmerOverlay != null) {
            nightDimmerOverlay.setVisibility(nightModeOn ? View.VISIBLE : View.GONE);
        }

        // 3. Header cards & typography
        int bg = cardBgColor();
        int border = cardBorderColor();
        torrPill.setBackground(makeGlass(bg, border, 20, 1));
        if (!wifiPillBtn.hasFocus()) {
            wifiPillBtn.setBackground(makeGlass(bg, border, 20, 1));
        }
        weatherCard.setBackground(makeGlass(bg, border, 14, 1));
        hudCard.setBackground(makeGlass(bg, border, 14, 1));

        clockText.setTextColor(primaryTextColor());
        dateText.setTextColor(secondaryTextColor());
        brandSubText.setText(nightModeOn ? "TCL Cinema OS v1.5 • Ночной профиль" : "TCL Cinema OS v1.5 • Dark Glass");
        brandSubText.setTextColor(nightModeOn ? Color.parseColor("#64748B") : Color.parseColor("#88FFFFFF"));
        torrStatusText.setTextColor(primaryTextColor());
        wifiStatusText.setTextColor(primaryTextColor());
        weatherTempText.setTextColor(primaryTextColor());
        weatherCityText.setTextColor(secondaryTextColor());
        ramLabelText.setTextColor(secondaryTextColor());
        romLabelText.setTextColor(secondaryTextColor());
        romValueText.setTextColor(nightModeOn ? Color.parseColor("#6B9AC4") : Color.parseColor("#7DD3FC"));
        sectionTitleText.setTextColor(secondaryTextColor());
        activeDescText.setTextColor(secondaryTextColor());

        // 4. Rebuild dock buttons in matching Day/Night palette
        rebuildDockButtons();
        if (nightModeBtn != null && !nightModeBtn.hasFocus()) {
            nightModeBtn.setBackground(makeGlass(
                    nightModeOn ? Color.parseColor("#33D4A373") : bg,
                    nightModeOn ? Color.parseColor("#B88B4A") : border, 20, 1));
        }
    }

    // === ORDERED MAIN ROW PERSISTENCE ===
    private List<String> getMainRowOrder() {
        String raw = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_MAIN_ORDER, "");
        List<String> order = new ArrayList<>();
        if (!TextUtils.isEmpty(raw)) {
            for (String p : raw.split(",")) {
                String t = p.trim();
                if (!t.isEmpty() && !order.contains(t)) order.add(t);
            }
        }
        if (order.isEmpty()) {
            order.addAll(DEFAULT_ORDER);
        }
        return order;
    }

    private void saveMainRowOrder(List<String> order) {
        StringBuilder sb = new StringBuilder();
        for (String p : order) {
            if (sb.length() > 0) sb.append(",");
            sb.append(p);
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_MAIN_ORDER, sb.toString()).apply();
    }

    private void movePkgInOrder(String pkg, int delta) {
        List<String> order = getMainRowOrder();
        int idx = order.indexOf(pkg);
        if (idx < 0) return;
        int next = idx + delta;
        if (next < 0 || next >= order.size()) return;
        Collections.swap(order, idx, next);
        saveMainRowOrder(order);
        refreshMainTiles(pkg);
    }

    private void removePkgFromOrder(String pkg) {
        List<String> order = getMainRowOrder();
        order.remove(pkg);
        saveMainRowOrder(order);
    }

    private void togglePinPackage(String pkg, String label) {
        List<String> order = getMainRowOrder();
        if (order.contains(pkg)) {
            if (DEFAULT_ORDER.contains(pkg)) {
                Toast.makeText(this, label + " уже на главном экране (долгий ОК — переместить)", Toast.LENGTH_SHORT).show();
                return;
            }
            order.remove(pkg);
            saveMainRowOrder(order);
            Toast.makeText(this, "Убрано с главного экрана: " + label, Toast.LENGTH_SHORT).show();
        } else {
            order.add(pkg);
            saveMainRowOrder(order);
            Toast.makeText(this, "★ Закреплено на главном экране: " + label, Toast.LENGTH_SHORT).show();
        }
        refreshMainTiles(null);
    }

    private void refreshMainTiles(String focusPkg) {
        mainTilesRow.removeAllViews();
        firstFocusableTile = null;
        View targetFocus = null;

        PackageManager pm = getPackageManager();
        List<String> order = getMainRowOrder();
        List<MainAppSpec> list = new ArrayList<>();

        for (String pkg : order) {
            if (builtinSpecs.containsKey(pkg)) {
                list.add(builtinSpecs.get(pkg));
            } else {
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                    String label = pm.getApplicationLabel(ai).toString();
                    String glyph = label.substring(0, Math.min(2, label.length())).toUpperCase();
                    list.add(new MainAppSpec(label, pkg, "Закреплено • Долгий ОК — переместить / убрать", glyph, 0xFF334155, 0xFF0F172A, false));
                } catch (Exception ignored) {}
            }
        }

        list.add(new MainAppSpec("Все APK", "", "ОК — открыть список • Долгий ОК внутри — закрепить APK", "⊞", 0xFF334155, 0xFF0F172A, true));

        for (MainAppSpec spec : list) {
            View tile = buildSquareAppTile(spec, false);
            mainTilesRow.addView(tile);
            if (firstFocusableTile == null) firstFocusableTile = tile;
            if (focusPkg != null && focusPkg.equals(spec.pkg)) {
                targetFocus = tile;
            }
        }

        if (overlayContainer.getVisibility() != View.VISIBLE) {
            if (targetFocus != null) targetFocus.requestFocus();
            else if (firstFocusableTile != null) firstFocusableTile.requestFocus();
        }
    }

    private View buildSquareAppTile(final MainAppSpec spec, final boolean inDrawer) {
        final boolean isMoving = (!inDrawer && movingPkg != null && movingPkg.equals(spec.pkg));

        final LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.setFocusable(true);
        wrap.setFocusableInTouchMode(true);
        wrap.setClickable(true);
        wrap.setLongClickable(true);
        wrap.setClipChildren(false);
        wrap.setClipToPadding(false);

        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(dp(94), ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.leftMargin = dp(7);
        wrapLp.rightMargin = dp(7);
        wrap.setLayoutParams(wrapLp);

        final FrameLayout square = new FrameLayout(this);
        final int sqSize = dp(82);
        final int cornerRad = dp(18);
        square.setLayoutParams(new LinearLayout.LayoutParams(sqSize, sqSize));
        square.setClipToOutline(true);
        square.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRad);
            }
        });

        Drawable appIcon = (!spec.isAllApps && !TextUtils.isEmpty(spec.pkg)) ? loadAppIcon(spec.pkg) : null;
        if (appIcon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(appIcon);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (nightModeOn) {
                iv.setColorFilter(createNightIconFilter());
            }
            square.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            int c1 = nightModeOn ? Color.parseColor("#17151A") : spec.colorStart;
            int c2 = nightModeOn ? Color.parseColor("#0B0A0D") : spec.colorEnd;
            GradientDrawable bg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[] { c1, c2 });
            square.setBackground(bg);

            TextView glyph = new TextView(this);
            glyph.setText(spec.fallbackGlyph);
            glyph.setTextColor(nightModeOn ? Color.parseColor("#C2A67E") : Color.WHITE);
            glyph.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25);
            glyph.setTypeface(Typeface.DEFAULT_BOLD);
            glyph.setGravity(Gravity.CENTER);
            square.addView(glyph, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        // Badge: either Move arrows when reordering, or Star when pinned in drawer
        if (isMoving) {
            TextView mvBadge = new TextView(this);
            mvBadge.setText("◀ ▶");
            mvBadge.setTextColor(Color.parseColor("#FDE047"));
            mvBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            mvBadge.setTypeface(Typeface.DEFAULT_BOLD);
            mvBadge.setPadding(dp(7), dp(2), dp(7), dp(2));
            mvBadge.setBackground(makeGlass(Color.parseColor("#DD05060A"), Color.parseColor("#FDE047"), 8, 1));
            FrameLayout.LayoutParams mLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            mLp.topMargin = dp(4);
            square.addView(mvBadge, mLp);
        } else if (inDrawer && !TextUtils.isEmpty(spec.pkg) && getMainRowOrder().contains(spec.pkg)) {
            TextView star = new TextView(this);
            star.setText("★");
            star.setTextColor(Color.parseColor("#FDE047"));
            star.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            star.setPadding(dp(5), dp(1), dp(5), dp(1));
            star.setBackground(makeGlass(Color.parseColor("#CC07090F"), Color.parseColor("#66FDE047"), 8, 1));
            FrameLayout.LayoutParams sLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            sLp.setMargins(0, dp(4), dp(4), 0);
            square.addView(star, sLp);
        }

        final View borderOverlay = new View(this);
        int idleBorder = nightModeOn ? Color.parseColor("#24FFFFFF") : Color.parseColor("#40FFFFFF");
        borderOverlay.setBackground(makeGlass(Color.TRANSPARENT,
                isMoving ? Color.parseColor("#FDE047") : idleBorder, 18, isMoving ? 3 : 2));
        square.addView(borderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        wrap.addView(square);

        final TextView title = new TextView(this);
        title.setText(spec.label);
        title.setTextColor(primaryTextColor());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(7);
        wrap.addView(title, titleLp);

        if (isMoving) {
            wrap.setScaleX(1.15f);
            wrap.setScaleY(1.15f);
        }

        wrap.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                boolean mv = (!inDrawer && movingPkg != null && movingPkg.equals(spec.pkg));
                float sc = mv ? 1.15f : (hasFocus ? 1.12f : 1.0f);
                v.animate().scaleX(sc).scaleY(sc).setDuration(140).start();
                if (mv) {
                    borderOverlay.setBackground(makeGlass(Color.parseColor("#22FDE047"), Color.parseColor("#FDE047"), 18, 3));
                    String extra = DEFAULT_ORDER.contains(spec.pkg) ? "" : " • ▼ убрать";
                    activeDescText.setText("Перемещение: " + spec.label + " — стрелки ◀ ▶ двигают иконку • ОК сохранить" + extra);
                } else if (hasFocus) {
                    borderOverlay.setBackground(makeGlass(Color.parseColor("#18FFFFFF"), focusBorderColor(), 18, 3));
                    title.setTextColor(primaryTextColor());
                    if (!inDrawer) activeDescText.setText(spec.label + " — " + spec.desc);
                } else {
                    int bCol = nightModeOn ? Color.parseColor("#24FFFFFF") : Color.parseColor("#40FFFFFF");
                    borderOverlay.setBackground(makeGlass(Color.TRANSPARENT, bCol, 18, 2));
                    title.setTextColor(secondaryTextColor());
                }
            }
        });

        wrap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (spec.isAllApps) {
                    showAllAppsOverlay();
                } else {
                    openAppOrStore(spec.pkg, spec.label);
                }
            }
        });

        wrap.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (spec.isAllApps || TextUtils.isEmpty(spec.pkg)) return false;
                if (inDrawer) {
                    togglePinPackage(spec.pkg, spec.label);
                    showAllAppsOverlay();
                    return true;
                } else {
                    // Enter Move Mode for ANY app on the main row!
                    movingPkg = spec.pkg;
                    moveModeStartedAtMs = SystemClock.uptimeMillis();
                    refreshMainTiles(spec.pkg);
                    return true;
                }
            }
        });

        return wrap;
    }

    private View makeDockButton(final String label, final String desc, final int textColor, View.OnClickListener click) {
        final TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(15), dp(8), dp(15), dp(8));
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(true);
        btn.setClickable(true);
        btn.setBackground(makeGlass(cardBgColor(), cardBorderColor(), 20, 1));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(5);
        lp.rightMargin = dp(5);
        btn.setLayoutParams(lp);

        btn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.08f : 1.0f).scaleY(hasFocus ? 1.08f : 1.0f).setDuration(130).start();
                if (hasFocus) {
                    btn.setBackground(makeGlass(focusBgColor(), focusBorderColor(), 20, 2));
                    activeDescText.setText(label + " — " + desc);
                } else {
                    btn.setBackground(makeGlass(cardBgColor(), cardBorderColor(), 20, 1));
                }
            }
        });
        btn.setOnClickListener(click);
        dockButtons.add(btn);
        return btn;
    }

    private LinearLayout makeIconDockButton(int iconRes, final String visibleText, final String focusName,
                                            final String desc, int textColor, View.OnClickListener click) {
        final LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(visibleText == null ? 12 : 14), dp(8), dp(visibleText == null ? 12 : 15), dp(8));
        pill.setFocusable(true);
        pill.setFocusableInTouchMode(true);
        pill.setClickable(true);
        pill.setBackground(makeGlass(cardBgColor(), cardBorderColor(), 20, 1));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(5);
        lp.rightMargin = dp(5);
        pill.setLayoutParams(lp);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        if (visibleText != null) ivLp.rightMargin = dp(6);
        pill.addView(iv, ivLp);

        if (visibleText != null) {
            TextView tv = new TextView(this);
            tv.setText(visibleText);
            tv.setTextColor(textColor);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            pill.addView(tv);
        }

        pill.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.09f : 1.0f).scaleY(hasFocus ? 1.09f : 1.0f).setDuration(130).start();
                if (hasFocus) {
                    pill.setBackground(makeGlass(focusBgColor(), focusBorderColor(), 20, 2));
                    activeDescText.setText(focusName + " — " + desc);
                } else {
                    if (pill == nightModeBtn && nightModeOn) {
                        pill.setBackground(makeGlass(Color.parseColor("#33D4A373"), Color.parseColor("#B88B4A"), 20, 1));
                    } else {
                        pill.setBackground(makeGlass(cardBgColor(), cardBorderColor(), 20, 1));
                    }
                }
            }
        });
        pill.setOnClickListener(click);
        dockButtons.add(pill);
        return pill;
    }

    private Drawable loadAppIcon(String pkg) {
        try {
            return getPackageManager().getApplicationIcon(pkg);
        } catch (Exception e) {
            return null;
        }
    }

    private void openWifiSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_WIFI_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {}
        }
    }

    private void openAppOrStore(String pkg, String label) {
        try {
            PackageManager pm = getPackageManager();
            Intent launch = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (launch == null) launch = pm.getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
                return;
            }
            Toast.makeText(this, label + " не установлен — открываю Google Play...", Toast.LENGTH_SHORT).show();
            Intent market = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg));
            market.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(market);
        } catch (Exception e) {
            Toast.makeText(this, "Не удалось открыть " + label, Toast.LENGTH_SHORT).show();
        }
    }

    private void openOverlay() {
        overlayContainer.removeAllViews();
        overlayContainer.setVisibility(View.VISIBLE);
        if (mainCol != null) {
            mainCol.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
    }

    private void showInputsOverlay() {
        openOverlay();

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(28), dp(22), dp(28), dp(22));
        panel.setBackground(makeGlass(Color.parseColor("#EB0B0D14"), cardBorderColor(), 20, 1));
        overlayContainer.addView(panel, new FrameLayout.LayoutParams(
                dp(600), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView title = new TextView(this);
        title.setText("ВХОДЫ И ИСТОЧНИКИ ТЕЛЕВИЗОРА");
        title.setTextColor(primaryTextColor());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(14));
        panel.addView(title);

        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        panel.addView(listCol);

        View firstItem = null;

        // 1. Query real hardware TV inputs from TvInputManager (HDMI 1/2/3, AV, TV Tuner)
        try {
            TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            if (tim != null) {
                List<TvInputInfo> hwInputs = new ArrayList<>();
                for (TvInputInfo info : tim.getTvInputList()) {
                    int type = info.getType();
                    boolean isHw = (type == TvInputInfo.TYPE_HDMI
                            || type == TvInputInfo.TYPE_TUNER
                            || type == TvInputInfo.TYPE_COMPOSITE
                            || type == TvInputInfo.TYPE_COMPONENT
                            || type == TvInputInfo.TYPE_VGA
                            || type == TvInputInfo.TYPE_DISPLAY_PORT);
                    if (isHw && info.getId() != null) {
                        hwInputs.add(info);
                    }
                }
                // Sort: connected first, then HDMI -> AV -> TV
                Collections.sort(hwInputs, new Comparator<TvInputInfo>() {
                    @Override public int compare(TvInputInfo a, TvInputInfo b) {
                        int sa = tim.getInputState(a.getId());
                        int sb = tim.getInputState(b.getId());
                        if (sa != sb) return Integer.compare(sa, sb);
                        String la = String.valueOf(a.loadLabel(MainActivity.this));
                        String lb = String.valueOf(b.loadLabel(MainActivity.this));
                        return la.compareToIgnoreCase(lb);
                    }
                });

                for (final TvInputInfo info : hwInputs) {
                    CharSequence rawLabel = info.loadLabel(this);
                    final String label = (rawLabel != null && rawLabel.length() > 0) ? rawLabel.toString() : info.getId();
                    int state = tim.getInputState(info.getId());
                    final boolean isConnected = (state == TvInputManager.INPUT_STATE_CONNECTED);
                    String statusText = isConnected ? "● Активен" : (state == TvInputManager.INPUT_STATE_CONNECTED_STANDBY ? "○ Ожидание" : "○ Свободен");
                    int statusColor = isConnected
                            ? (nightModeOn ? Color.parseColor("#52B788") : Color.parseColor("#34D399"))
                            : secondaryTextColor();

                    String icon = "📺";
                    int type = info.getType();
                    if (type == TvInputInfo.TYPE_HDMI) icon = "🔌";
                    else if (type == TvInputInfo.TYPE_COMPOSITE || type == TvInputInfo.TYPE_COMPONENT) icon = "🎛";
                    else if (type == TvInputInfo.TYPE_TUNER) icon = "📡";

                    View row = makeInputRow(icon + "  " + label, statusText, statusColor, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            closeOverlay();
                            switchToTvInput(info, label);
                        }
                    });
                    listCol.addView(row);
                    if (firstItem == null) firstItem = row;
                }
            }
        } catch (Exception ignored) {}

        // 2. USB / External Storage & Media Center row
        String usbName = detectUsbMountName();
        String usbStatus = usbName != null ? ("● Подключён (" + usbName + ")") : "○ Открыть медиацентр";
        int usbColor = usbName != null
                ? (nightModeOn ? Color.parseColor("#52B788") : Color.parseColor("#34D399"))
                : (nightModeOn ? Color.parseColor("#6B9AC4") : Color.parseColor("#7DD3FC"));
        View usbRow = makeInputRow("💾  USB / Медиаплеер", usbStatus, usbColor, new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeOverlay();
                openUsbMedia();
            }
        });
        listCol.addView(usbRow);
        if (firstItem == null) firstItem = usbRow;

        // Close button
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(10), 0, 0);
        panel.addView(footer);

        footer.addView(makeDockButton("✕ Закрыть", "Вернуться на главный экран",
                nightModeOn ? Color.parseColor("#C97A7A") : Color.parseColor("#FCA5A5"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { closeOverlay(); }
                }));

        if (firstItem != null) firstItem.requestFocus();
    }

    private View makeInputRow(String leftLabel, String rightStatus, int statusColor, View.OnClickListener click) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setPadding(dp(18), dp(12), dp(18), dp(12));
        row.setBackground(makeGlass(cardBgColor(), cardBorderColor(), 12, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);

        TextView lTv = new TextView(this);
        lTv.setText(leftLabel);
        lTv.setTextColor(primaryTextColor());
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        lTv.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(lTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView rTv = new TextView(this);
        rTv.setText(rightStatus);
        rTv.setTextColor(statusColor);
        rTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        rTv.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(rTv);

        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.03f : 1.0f).scaleY(hasFocus ? 1.03f : 1.0f).setDuration(110).start();
                row.setBackground(makeGlass(
                        hasFocus ? focusBgColor() : cardBgColor(),
                        hasFocus ? focusBorderColor() : cardBorderColor(), 12, hasFocus ? 2 : 1));
            }
        });
        row.setOnClickListener(click);
        return row;
    }

    private void switchToTvInput(TvInputInfo info, String label) {
        try {
            Intent intent;
            if (info.isPassthroughInput()) {
                intent = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.getId()));
            } else {
                intent = new Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI);
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            // Fallback to TCL TV app
            openAppOrStore("com.tcl.tv", label);
        }
    }

    private String detectUsbMountName() {
        try {
            File storageDir = new File("/storage");
            File[] children = storageDir.listFiles();
            if (children != null) {
                for (File f : children) {
                    String n = f.getName();
                    if (!n.equals("emulated") && !n.equals("self") && f.isDirectory()) {
                        return n;
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void openUsbMedia() {
        String[] mediaApps = new String[] { "com.tcl.ui_mediaCenter", "com.lonelycatgames.Xplore" };
        for (String pkg : mediaApps) {
            try {
                Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
                if (i == null) i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    return;
                }
            } catch (Exception ignored) {}
        }
        Toast.makeText(this, "Медиаплеер не найден", Toast.LENGTH_SHORT).show();
    }

    private void cleanRam(final boolean silent) {
        final ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        final ActivityManager.MemoryInfo before = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(before);

        PackageManager pm = getPackageManager();
        Set<String> protectedPkgs = new HashSet<>();
        protectedPkgs.add(getPackageName());
        protectedPkgs.add("ru.yourok.torrserve");
        protectedPkgs.add("com.tcl.settings");
        protectedPkgs.add("com.android.tv.settings");
        protectedPkgs.add("com.tcl.tv");
        protectedPkgs.add("com.tcl.tvinput");

        Set<String> targets = new HashSet<>();
        for (ApplicationInfo app : pm.getInstalledApplications(0)) {
            boolean isSystem = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (!isSystem && !protectedPkgs.contains(app.packageName)) targets.add(app.packageName);
        }
        Intent leanbackIntent = new Intent(Intent.ACTION_MAIN);
        leanbackIntent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(leanbackIntent, 0)) {
            String p = ri.activityInfo.packageName;
            if (!protectedPkgs.contains(p)) targets.add(p);
        }
        Intent stdIntent = new Intent(Intent.ACTION_MAIN);
        stdIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(stdIntent, 0)) {
            String p = ri.activityInfo.packageName;
            if (!protectedPkgs.contains(p)) targets.add(p);
        }

        int closedCount = 0;
        for (String pkg : targets) {
            try {
                am.killBackgroundProcesses(pkg);
                closedCount++;
            } catch (Exception ignored) {}
        }

        Runtime.getRuntime().gc();
        final int totalTargeted = closedCount;

        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing() || isDestroyed()) return;
                ActivityManager.MemoryInfo after = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(after);
                long freedMb = Math.max(0, (after.availMem - before.availMem) / (1024 * 1024));
                updateClockAndTelemetry();
                if (!silent) {
                    String msg = freedMb > 0
                            ? ("Закрыто фоновых приложений: " + totalTargeted + " • Освобождено " + freedMb + " МБ ОЗУ")
                            : ("Все свёрнутые приложения (" + totalTargeted + ") выгружены из фона");
                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                }
            }
        }, 500);
    }

    private void showPowerConfirm(final boolean isReboot) {
        openOverlay();

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(30), dp(26), dp(30), dp(26));
        panel.setBackground(makeGlass(Color.parseColor("#EB0B0D14"), cardBorderColor(), 20, 1));
        overlayContainer.addView(panel, new FrameLayout.LayoutParams(
                dp(460), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView title = new TextView(this);
        title.setText(isReboot ? "↻ Перезагрузить телевизор?" : "Выключить телевизор?");
        title.setTextColor(primaryTextColor());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        panel.addView(title);

        TextView sub = new TextView(this);
        sub.setText(isReboot
                ? "Телевизор будет перезагружен сразу после подтверждения"
                : "Телевизор сразу перейдёт в спящий режим");
        sub.setTextColor(secondaryTextColor());
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, dp(20));
        panel.addView(sub);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER);
        panel.addView(btns);

        View confirmBtn = makeDockButton(isReboot ? "↻ Перезагрузить" : "Выключить",
                isReboot ? "Подтвердить перезагрузку" : "Подтвердить выключение",
                isReboot ? Color.parseColor("#FDE047") : Color.parseColor("#FCA5A5"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        closeOverlay();
                        CinemaPowerService svc = CinemaPowerService.getInstance();
                        if (svc != null) {
                            boolean ok = isReboot ? svc.openPowerDialog() : svc.sleepScreen();
                            if (!ok) svc.openPowerDialog();
                        } else {
                            Toast.makeText(MainActivity.this,
                                    "Служба питания не активна — открываю Настройки ТВ", Toast.LENGTH_SHORT).show();
                            try {
                                startActivity(new Intent(Settings.ACTION_SETTINGS));
                            } catch (Exception ignored) {}
                        }
                    }
                });
        btns.addView(confirmBtn);

        View cancelBtn = makeDockButton("Отмена", "Вернуться на главный экран", primaryTextColor(), new View.OnClickListener() {
            @Override public void onClick(View v) { closeOverlay(); }
        });
        btns.addView(cancelBtn);

        confirmBtn.setId(View.generateViewId());
        cancelBtn.setId(View.generateViewId());
        confirmBtn.setNextFocusRightId(cancelBtn.getId());
        confirmBtn.setNextFocusLeftId(confirmBtn.getId());
        cancelBtn.setNextFocusLeftId(confirmBtn.getId());
        cancelBtn.setNextFocusRightId(cancelBtn.getId());
        cancelBtn.requestFocus();
    }

    private void showSettingsOverlay() {
        openOverlay();

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(26), dp(22), dp(26), dp(22));
        panel.setBackground(makeGlass(Color.parseColor("#EB0B0D14"), cardBorderColor(), 20, 1));
        overlayContainer.addView(panel, new FrameLayout.LayoutParams(
                dp(780), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView title = new TextView(this);
        title.setText("НАСТРОЙКИ ОБОЛОЧКИ • ФОН КИНОТЕАТРА И СИСТЕМА");
        title.setTextColor(primaryTextColor());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        panel.addView(title);

        final String currentWp = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_WALLPAPER, "gold");

        LinearLayout wpRow = new LinearLayout(this);
        wpRow.setOrientation(LinearLayout.HORIZONTAL);
        wpRow.setGravity(Gravity.CENTER);
        wpRow.setPadding(0, dp(16), 0, dp(16));
        panel.addView(wpRow);

        View firstWpBtn = null;
        for (final WallpaperOption wp : wallpapers) {
            final LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setClickable(true);
            card.setPadding(dp(6), dp(6), dp(6), dp(8));
            boolean isSelected = wp.id.equals(currentWp);
            card.setBackground(makeGlass(cardBgColor(),
                    isSelected ? Color.parseColor("#38BDF8") : cardBorderColor(), 14, isSelected ? 2 : 1));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(160), ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.leftMargin = dp(6);
            cLp.rightMargin = dp(6);
            card.setLayoutParams(cLp);

            ImageView thumb = new ImageView(this);
            thumb.setImageResource(wp.resId);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setClipToOutline(true);
            thumb.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
                }
            });
            card.addView(thumb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84)));

            TextView name = new TextView(this);
            name.setText(wp.title);
            name.setTextColor(primaryTextColor());
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, dp(6), 0, 0);
            card.addView(name);

            card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean hasFocus) {
                    v.animate().scaleX(hasFocus ? 1.07f : 1.0f).scaleY(hasFocus ? 1.07f : 1.0f).setDuration(120).start();
                    if (hasFocus) {
                        card.setBackground(makeGlass(focusBgColor(), focusBorderColor(), 14, 2));
                        bgImage.setImageResource(wp.resId);
                    } else {
                        String saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_WALLPAPER, "gold");
                        boolean sel = wp.id.equals(saved);
                        card.setBackground(makeGlass(cardBgColor(),
                                sel ? Color.parseColor("#38BDF8") : cardBorderColor(), 14, sel ? 2 : 1));
                    }
                }
            });

            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_WALLPAPER, wp.id).apply();
                    if (!nightModeOn) bgImage.setImageResource(wp.resId);
                    Toast.makeText(MainActivity.this, "Дневной фон сохранён: " + wp.title, Toast.LENGTH_SHORT).show();
                    closeOverlay();
                }
            });

            wpRow.addView(card);
            if (firstWpBtn == null || isSelected) firstWpBtn = card;
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        panel.addView(actions);

        final boolean autoOn = isAutoCleanEnabled();
        actions.addView(makeDockButton(
                autoOn ? "⚡ Авто-ОЗУ: ВКЛ" : "⚡ Авто-ОЗУ: ВЫКЛ",
                "Автоматическая выгрузка фоновых приложений при возврате домой",
                autoOn ? Color.parseColor("#6EE7B7") : Color.parseColor("#94A3B8"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        boolean next = !isAutoCleanEnabled();
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_AUTO_CLEAN, next).apply();
                        Toast.makeText(MainActivity.this, next ? "Автоочистка ОЗУ включена" : "Автоочистка ОЗУ выключена", Toast.LENGTH_SHORT).show();
                        showSettingsOverlay();
                    }
                }));

        actions.addView(makeDockButton("⚡ Тест скорости", "Измерить реальную скорость интернета", Color.parseColor("#7DD3FC"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeOverlay();
                Toast.makeText(MainActivity.this, "Измеряю реальную скорость интернета...", Toast.LENGTH_SHORT).show();
                measureRealInternetSpeedAsync(true);
            }
        }));

        actions.addView(makeDockButton("✨ Заставка", "Запустить заставку TCL Cinema OS", Color.parseColor("#FDE047"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeOverlay();
                try {
                    Intent dream = new Intent(Intent.ACTION_MAIN);
                    dream.setClassName("com.android.systemui", "com.android.systemui.Somnambulator");
                    startActivity(dream);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Заставка активируется при бездействии (5 мин)", Toast.LENGTH_SHORT).show();
                }
            }
        }));

        actions.addView(makeDockButton("⚙ Android TV", "Системные настройки ТВ", primaryTextColor(), new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeOverlay();
                try {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                } catch (Exception ignored) {}
            }
        }));

        actions.addView(makeDockButton("✕ Закрыть", "Вернуться домой", Color.parseColor("#FCA5A5"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                applyThemeProfile();
                closeOverlay();
            }
        }));

        if (firstWpBtn != null) firstWpBtn.requestFocus();
    }

    private void showAllAppsOverlay() {
        openOverlay();

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(24), dp(18), dp(24), dp(18));
        panel.setBackground(makeGlass(Color.parseColor("#EB0A0C12"), cardBorderColor(), 20, 1));
        overlayContainer.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView header = new TextView(this);
        header.setText("ВСЕ ПРИЛОЖЕНИЯ  •  ОК — ОТКРЫТЬ  •  ДОЛГИЙ ОК — ЗАКРЕПИТЬ НА ГЛАВНОЙ");
        header.setTextColor(primaryTextColor());
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setGravity(Gravity.CENTER);
        header.setPadding(0, 0, 0, dp(12));
        panel.addView(header);

        ScrollView scroll = new ScrollView(this);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(7);
        grid.setUseDefaultMargins(true);
        scroll.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));

        PackageManager pm = getPackageManager();
        Set<String> seen = new HashSet<>();
        List<ResolveInfo> apps = new ArrayList<>();

        Intent leanbackIntent = new Intent(Intent.ACTION_MAIN);
        leanbackIntent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(leanbackIntent, 0)) {
            String p = ri.activityInfo.packageName;
            if (!p.equals(getPackageName()) && seen.add(p)) apps.add(ri);
        }
        Intent stdIntent = new Intent(Intent.ACTION_MAIN);
        stdIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(stdIntent, 0)) {
            String p = ri.activityInfo.packageName;
            if (!p.equals(getPackageName()) && seen.add(p)) apps.add(ri);
        }

        Collections.sort(apps, new Comparator<ResolveInfo>() {
            @Override public int compare(ResolveInfo a, ResolveInfo b) {
                return a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString());
            }
        });

        View firstApp = null;
        for (final ResolveInfo ri : apps) {
            final String pkg = ri.activityInfo.packageName;
            final String label = ri.loadLabel(pm).toString();
            String glyph = label.substring(0, Math.min(2, label.length())).toUpperCase();
            MainAppSpec spec = new MainAppSpec(label, pkg, pkg, glyph, 0xFF1E293B, 0xFF0F172A, false);
            View tile = buildSquareAppTile(spec, true);
            grid.addView(tile);
            if (firstApp == null) firstApp = tile;
        }

        if (firstApp != null) firstApp.requestFocus();
    }

    private void closeOverlay() {
        overlayContainer.setVisibility(View.GONE);
        overlayContainer.removeAllViews();
        if (mainCol != null) {
            mainCol.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        if (firstFocusableTile != null) firstFocusableTile.requestFocus();
    }

    private void applySavedWallpaper() {
        String id = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_WALLPAPER, "gold");
        int res = R.drawable.cinema_bg_gold;
        for (WallpaperOption wp : wallpapers) {
            if (wp.id.equals(id)) {
                res = wp.resId;
                break;
            }
        }
        bgImage.setImageResource(res);
    }

    private void updateClockAndTelemetry() {
        Date now = new Date();
        clockText.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
        dateText.setText(new SimpleDateFormat("EEE, d MMM", new Locale("ru")).format(now));

        // RAM
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            double totalGb = mi.totalMem / (1024.0 * 1024.0 * 1024.0);
            double usedGb = (mi.totalMem - mi.availMem) / (1024.0 * 1024.0 * 1024.0);
            int pct = (int) Math.round((usedGb / totalGb) * 100.0);
            pct = Math.max(1, Math.min(100, pct));

            ramValueText.setText(String.format(Locale.US, "%.2f / %.1f ГБ (%d%%)", usedGb, totalGb, pct));
            int barColor;
            if (nightModeOn) {
                barColor = pct < 72 ? Color.parseColor("#4D9E7A")
                        : (pct < 86 ? Color.parseColor("#C2954E") : Color.parseColor("#B85D5D"));
            } else {
                barColor = pct < 72 ? Color.parseColor("#34D399")
                        : (pct < 86 ? Color.parseColor("#FBBF24") : Color.parseColor("#F87171"));
            }
            ramValueText.setTextColor(barColor);
            ramBarFill.setBackground(makeGlass(barColor, Color.TRANSPARENT, 4, 0));

            int trackW = (ramBarTrack != null && ramBarTrack.getWidth() > 0) ? ramBarTrack.getWidth() : dp(192);
            ViewGroup.LayoutParams lp = ramBarFill.getLayoutParams();
            lp.width = Math.max(dp(6), (trackW * pct) / 100);
            ramBarFill.setLayoutParams(lp);
        }

        // Storage (/data)
        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
            long totalB = stat.getTotalBytes();
            long availB = stat.getAvailableBytes();
            long usedB = totalB - availB;
            double totalGb = totalB / (1024.0 * 1024.0 * 1024.0);
            double usedGb = usedB / (1024.0 * 1024.0 * 1024.0);
            int pct = (int) Math.round((usedGb / totalGb) * 100.0);
            pct = Math.max(1, Math.min(100, pct));

            romValueText.setText(String.format(Locale.US, "%.1f / %.1f ГБ", usedGb, totalGb));
            int romColor = nightModeOn ? Color.parseColor("#4B7BA3") : Color.parseColor("#38BDF8");
            romBarFill.setBackground(makeGlass(romColor, Color.TRANSPARENT, 4, 0));
            int trackW = (romBarTrack != null && romBarTrack.getWidth() > 0) ? romBarTrack.getWidth() : dp(192);
            ViewGroup.LayoutParams lp = romBarFill.getLayoutParams();
            lp.width = Math.max(dp(6), (trackW * pct) / 100);
            romBarFill.setLayoutParams(lp);
        } catch (Exception ignored) {}

        updateWifiPillText();
    }

    private void handleCustomVolumeKey(int keyCode) {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0);
        } else if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0);
        } else if (keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
        }
        showCustomVolumeHud(am);
    }

    private void showCustomVolumeHud(AudioManager am) {
        if (volumeHudPill == null) return;
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        boolean muted = (cur == 0) || am.isStreamMute(AudioManager.STREAM_MUSIC);
        int pct = muted ? 0 : (int) Math.round((cur * 100.0) / max);

        volumeHudPill.setBackground(makeGlass(
                nightModeOn ? Color.parseColor("#F0050507") : Color.parseColor("#E6101526"),
                nightModeOn ? Color.parseColor("#55D4A373") : Color.parseColor("#55FFFFFF"), 24, 1));
        volIconText.setText(muted ? "🔇" : (pct < 35 ? "🔉" : "🔊"));
        volPctText.setText(muted ? "0%" : (pct + "%"));
        volPctText.setTextColor(primaryTextColor());

        int fillColor = muted
                ? Color.parseColor("#94A3B8")
                : (nightModeOn ? Color.parseColor("#D4A373") : Color.parseColor("#38BDF8"));
        volBarFill.setBackground(makeGlass(fillColor, Color.TRANSPARENT, 5, 0));

        int trackW = (volBarTrack != null && volBarTrack.getWidth() > 0) ? volBarTrack.getWidth() : dp(200);
        ViewGroup.LayoutParams lp = volBarFill.getLayoutParams();
        lp.width = pct == 0 ? 0 : Math.max(dp(8), (trackW * pct) / 100);
        volBarFill.setLayoutParams(lp);

        handler.removeCallbacks(hideVolumeHudRunnable);
        volumeHudPill.animate().cancel();
        if (volumeHudPill.getVisibility() != View.VISIBLE) {
            volumeHudPill.setVisibility(View.VISIBLE);
            volumeHudPill.setAlpha(0f);
            volumeHudPill.animate().alpha(1f).setDuration(130).start();
        } else {
            volumeHudPill.setAlpha(1f);
        }
        handler.postDelayed(hideVolumeHudRunnable, 2200);
    }

    private long readKernelRxBytes() {
        long sum = 0L;
        try (BufferedReader br = new BufferedReader(new java.io.FileReader("/proc/net/dev"))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("wlan0:") || line.startsWith("eth0:")) {
                    String rest = line.substring(line.indexOf(':') + 1).trim();
                    String[] parts = rest.split("\\s+");
                    if (parts.length > 0) {
                        sum += Long.parseLong(parts[0]);
                    }
                }
            }
        } catch (Exception ignored) {}
        if (sum > 0) return sum;
        return TrafficStats.getTotalRxBytes();
    }

    private void updateWifiPillText() {
        long nowMs = SystemClock.elapsedRealtime();
        long curRx = readKernelRxBytes();
        if (lastRxBytes >= 0 && curRx >= lastRxBytes && nowMs > lastRxTimeMs) {
            double sec = (nowMs - lastRxTimeMs) / 1000.0;
            liveRxMbps = ((curRx - lastRxBytes) * 8.0) / (sec * 1_000_000.0);
        }
        lastRxBytes = curRx;
        lastRxTimeMs = nowMs;

        String ip = getLocalIpAddress();
        StringBuilder sb = new StringBuilder("Wi-Fi");
        if (ip != null) sb.append(" ").append(ip);
        if (liveRxMbps >= 1.0) {
            sb.append(String.format(Locale.US, " • ↓ %.1f Мбит/с", liveRxMbps));
        } else {
            int kbps = (int) Math.round(liveRxMbps * 1000.0);
            sb.append(" • ↓ ").append(kbps).append(" Кбит/с");
        }
        wifiStatusText.setText(sb.toString());
    }

    private void measureRealInternetSpeedAsync(final boolean showToast) {
        if (executor.isShutdown()) return;
        executor.execute(new Runnable() {
            @Override public void run() {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL("https://speed.cloudflare.com/__down?bytes=4000000");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(5000);
                    conn.setReadTimeout(10000);
                    conn.setRequestProperty("User-Agent", "TCLCinemaOS/1.5");
                    if (conn.getResponseCode() == 200) {
                        long t0 = System.nanoTime();
                        long totalBytes = 0;
                        byte[] buf = new byte[32768];
                        try (InputStream is = conn.getInputStream()) {
                            int n;
                            while ((n = is.read(buf)) != -1) {
                                totalBytes += n;
                            }
                        }
                        double sec = (System.nanoTime() - t0) / 1_000_000_000.0;
                        if (totalBytes > 100_000 && sec > 0.05) {
                            final double mbps = (totalBytes * 8.0) / (sec * 1_000_000.0);
                            handler.post(new Runnable() {
                                @Override public void run() {
                                    if (isFinishing() || isDestroyed()) return;
                                    if (showToast) {
                                        Toast.makeText(MainActivity.this,
                                                String.format(Locale.US, "Тест скачивания: %.1f Мбит/с", mbps),
                                                Toast.LENGTH_LONG).show();
                                    }
                                }
                            });
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }

    private String getLocalIpAddress() {
        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            while (en.hasMoreElements()) {
                NetworkInterface intf = en.nextElement();
                Enumeration<InetAddress> addrs = intf.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!addr.isLoopbackAddress() && addr instanceof Inet4Address) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void loadCachedWeather() {
        String cached = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_WEATHER_CACHE, "");
        if (!TextUtils.isEmpty(cached)) {
            String[] parts = cached.split("\\|");
            if (parts.length == 3) {
                weatherIconText.setText(parts[0]);
                weatherTempText.setText(parts[1]);
                weatherCityText.setText(parts[2]);
            }
        }
    }

    private void fetchWeatherAsync() {
        if (executor.isShutdown()) return;
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    String geoJson = httpGet("https://get.geojs.io/v1/ip/geo.json");
                    if (geoJson == null) geoJson = httpGet("https://ipwho.is/");
                    if (geoJson == null) return;

                    JSONObject geo = new JSONObject(geoJson);
                    String city = geo.optString("city", "Погода");
                    double lat = geo.optDouble("latitude", Double.NaN);
                    double lon = geo.optDouble("longitude", Double.NaN);
                    if (Double.isNaN(lat) || Double.isNaN(lon)) return;

                    String wUrl = String.format(Locale.US,
                            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code",
                            lat, lon);
                    String wJson = httpGet(wUrl);
                    if (wJson == null) return;

                    JSONObject cur = new JSONObject(wJson).getJSONObject("current");
                    int temp = (int) Math.round(cur.getDouble("temperature_2m"));
                    int code = cur.getInt("weather_code");
                    final String icon = weatherEmoji(code);
                    final String tempStr = (temp > 0 ? "+" : "") + temp + "°C";
                    final String cityStr = city;

                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString(KEY_WEATHER_CACHE, icon + "|" + tempStr + "|" + cityStr).apply();

                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            weatherIconText.setText(icon);
                            weatherTempText.setText(tempStr);
                            weatherCityText.setText(cityStr);
                        }
                    });
                } catch (Exception ignored) {}
            }
        });
    }

    private String weatherEmoji(int code) {
        if (code == 0) return "☀";
        if (code <= 3) return "⛅";
        if (code <= 48) return "☁";
        if (code <= 67 || (code >= 80 && code <= 82)) return "☂";
        if (code <= 77 || (code >= 85 && code <= 86)) return "❄";
        return "⚡";
    }

    private String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setRequestProperty("User-Agent", "TCLCinemaOS/1.4");
            if (conn.getResponseCode() == 200) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                    String line;
                    while ((line = br.readLine()) != null && sb.length() < 8192) {
                        sb.append(line);
                    }
                }
                return sb.toString();
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private void startTorrServeSilently() {
        try {
            Intent svc = new Intent();
            svc.setComponent(new ComponentName("ru.yourok.torrserve", "ru.yourok.torrserve.server.local.TorrService"));
            startForegroundService(svc);
        } catch (Exception ignored) {}
    }

    private void checkTorrServeAsync() {
        if (executor.isShutdown()) return;
        executor.execute(new Runnable() {
            @Override public void run() {
                String version = null;
                HttpURLConnection conn = null;
                try {
                    URL url = new URL("http://127.0.0.1:8090/echo");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(1500);
                    conn.setReadTimeout(1500);
                    if (conn.getResponseCode() == 200) {
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                            String line = br.readLine();
                            if (line != null && line.length() <= 64) {
                                version = line.trim();
                            }
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (conn != null) conn.disconnect();
                }

                final String res = version;
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        GradientDrawable d = new GradientDrawable();
                        d.setShape(GradientDrawable.OVAL);
                        if (res != null && !res.isEmpty()) {
                            d.setColor(nightModeOn ? Color.parseColor("#4D9E7A") : Color.parseColor("#34D399"));
                            torrStatusText.setText("TorrServe " + res.replace("MatriX.", ""));
                        } else {
                            d.setColor(Color.parseColor("#C2954E"));
                            torrStatusText.setText("TorrServe (выкл)");
                        }
                        torrDot.setBackground(d);
                    }
                });
            }
        });
    }
}
