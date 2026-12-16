package com.tcl.darkglass.launcher;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

public class CinemaPowerService extends AccessibilityService {

    private static final String PREFS = "dark_glass_prefs";
    private static final String KEY_NIGHT_MODE = "night_mode";

    private static volatile CinemaPowerService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private LinearLayout volOverlay;
    private TextView volNumText, volIconText;
    private FrameLayout volTrack;
    private View volFill;
    private boolean overlayAdded = false;
    private boolean receiverRegistered = false;
    private volatile boolean pendingAutoReboot = false;
    private long autoRebootRequestedAt = 0L;

    private final BroadcastReceiver volReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            showOverlayVolume();
        }
    };

    private final Runnable hideOverlayRunnable = new Runnable() {
        @Override public void run() {
            if (volOverlay != null && overlayAdded) {
                volOverlay.animate().alpha(0f).setDuration(200).withEndAction(new Runnable() {
                    @Override public void run() {
                        removeOverlayNow();
                    }
                }).start();
            }
        }
    };

    public static CinemaPowerService getInstance() {
        return instance;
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

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter();
            f.addAction("android.media.VOLUME_CHANGED_ACTION");
            f.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
            registerReceiver(volReceiver, f);
            receiverRegistered = true;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (pendingAutoReboot) {
            if (System.currentTimeMillis() - autoRebootRequestedAt > 4000L) {
                pendingAutoReboot = false;
                return;
            }
            tryClickRebootNode();
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        removeOverlayNow();
        if (receiverRegistered) {
            try { unregisterReceiver(volReceiver); } catch (Exception ignored) {}
            receiverRegistered = false;
        }
        instance = null;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event != null) {
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_VOLUME_UP
                    || code == KeyEvent.KEYCODE_VOLUME_DOWN
                    || code == KeyEvent.KEYCODE_VOLUME_MUTE) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    handler.post(new Runnable() {
                        @Override public void run() { showOverlayVolume(); }
                    });
                }
            }
        }
        return super.onKeyEvent(event);
    }

    private void ensureOverlayView() {
        if (volOverlay != null) return;

        volOverlay = new LinearLayout(this);
        volOverlay.setOrientation(LinearLayout.VERTICAL);
        volOverlay.setGravity(Gravity.CENTER_HORIZONTAL);
        volOverlay.setPadding(dp(10), dp(14), dp(10), dp(14));

        volNumText = new TextView(this);
        volNumText.setText("15");
        volNumText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        volNumText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        volNumText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        numLp.bottomMargin = dp(10);
        volOverlay.addView(volNumText, numLp);

        volTrack = new FrameLayout(this);
        volTrack.setBackground(makeGlass(Color.parseColor("#2EFFFFFF"), Color.TRANSPARENT, 6, 0));
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(dp(10), dp(142));
        trLp.bottomMargin = dp(10);
        volOverlay.addView(volTrack, trLp);

        volFill = new View(this);
        volTrack.addView(volFill, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40), Gravity.BOTTOM));

        volIconText = new TextView(this);
        volIconText.setText("🔊");
        volIconText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        volIconText.setGravity(Gravity.CENTER);
        volOverlay.addView(volIconText);
    }

    private void showOverlayVolume() {
        if (wm == null) return;
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;

        ensureOverlayView();

        boolean nightMode = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_NIGHT_MODE, false);
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        boolean muted = (cur == 0) || am.isStreamMute(AudioManager.STREAM_MUSIC);
        int pct = muted ? 0 : (int) Math.round((cur * 100.0) / max);

        // Opaque dark glass card completely covers the old right-edge TCL volume bar!
        volOverlay.setBackground(makeGlass(
                nightMode ? Color.parseColor("#FA060609") : Color.parseColor("#FA0D1220"),
                nightMode ? Color.parseColor("#66D4A373") : Color.parseColor("#5538BDF8"), 18, 1));
        volNumText.setText(String.valueOf(muted ? 0 : cur));
        volNumText.setTextColor(nightMode ? Color.parseColor("#C2B5A3") : Color.WHITE);
        volIconText.setText(muted ? "🔇" : (pct < 35 ? "🔉" : "🔊"));

        int fillColor = muted
                ? Color.parseColor("#64748B")
                : (nightMode ? Color.parseColor("#D4A373") : Color.parseColor("#38BDF8"));
        volFill.setBackground(makeGlass(fillColor, Color.TRANSPARENT, 6, 0));

        int trackH = dp(142);
        FrameLayout.LayoutParams fLp = (FrameLayout.LayoutParams) volFill.getLayoutParams();
        fLp.height = pct == 0 ? 0 : Math.max(dp(10), (trackH * pct) / 100);
        fLp.gravity = Gravity.BOTTOM;
        volFill.setLayoutParams(fLp);

        if (!overlayAdded) {
            try {
                WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                        dp(64),
                        dp(236),
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                params.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
                params.x = dp(20);
                params.y = 0;
                volOverlay.setAlpha(1f);
                wm.addView(volOverlay, params);
                overlayAdded = true;
            } catch (Exception ignored) {}
        } else {
            volOverlay.animate().cancel();
            volOverlay.setAlpha(1f);
        }

        handler.removeCallbacks(hideOverlayRunnable);
        handler.postDelayed(hideOverlayRunnable, 2600);
    }

    private void removeOverlayNow() {
        if (wm != null && volOverlay != null && overlayAdded) {
            try { wm.removeViewImmediate(volOverlay); } catch (Exception ignored) {}
            overlayAdded = false;
        }
    }

    public boolean sleepScreen() {
        return performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    public boolean openPowerDialog() {
        return performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
    }

    public boolean rebootDirectly() {
        pendingAutoReboot = true;
        autoRebootRequestedAt = System.currentTimeMillis();
        boolean opened = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
        if (opened) {
            // Try accessibility node click across the delayed GlobalActionsDialog appearance window
            long[] nodeDelays = new long[] { 600L, 1200L, 1800L, 2400L };
            for (long d : nodeDelays) {
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (pendingAutoReboot) tryClickRebootNode();
                    }
                }, d);
            }
            // Gesture fallback AFTER the dialog has finished appearing on 2 GB RAM TV (~1.6s and ~2.5s)
            long[] tapDelays = new long[] { 1650L, 2550L };
            for (int i = 0; i < tapDelays.length; i++) {
                final boolean isLast = (i == tapDelays.length - 1);
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (!pendingAutoReboot) return;
                        if (tryClickRebootNode()) return;
                        try {
                            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                            float cx = dm.widthPixels * 0.50f;
                            float cy = dm.heightPixels * 0.63f;
                            Path p = new Path();
                            p.moveTo(cx, cy);
                            GestureDescription.Builder gb = new GestureDescription.Builder();
                            gb.addStroke(new GestureDescription.StrokeDescription(p, 0, 80));
                            dispatchGesture(gb.build(), null, null);
                        } catch (Exception ignored) {}
                        if (isLast) pendingAutoReboot = false;
                    }
                }, tapDelays[i]);
            }
        } else {
            pendingAutoReboot = false;
        }
        return opened;
    }

    private boolean tryClickRebootNode() {
        try {
            // Search ALL interactive windows (system GlobalActions Power Dialog is a separate system window!)
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root == null) continue;
                    AccessibilityNodeInfo target = findRebootNode(root);
                    if (target != null && clickNodeOrParent(target)) {
                        pendingAutoReboot = false;
                        return true;
                    }
                }
            }
            // Fallback: check active window root
            AccessibilityNodeInfo active = getRootInActiveWindow();
            if (active != null) {
                AccessibilityNodeInfo target = findRebootNode(active);
                if (target != null && clickNodeOrParent(target)) {
                    pendingAutoReboot = false;
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private boolean clickNodeOrParent(AccessibilityNodeInfo target) {
        AccessibilityNodeInfo node = target;
        while (node != null) {
            if (node.isClickable()) {
                if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true;
                }
            }
            node = node.getParent();
        }
        if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true;
        }
        // Fallback: dispatch a direct tap gesture at the exact center of the "Перезапуск" button
        try {
            Rect r = new Rect();
            target.getBoundsInScreen(r);
            if (r.width() > 0 && r.height() > 0) {
                Path p = new Path();
                p.moveTo(r.exactCenterX(), r.exactCenterY());
                GestureDescription.Builder gb = new GestureDescription.Builder();
                gb.addStroke(new GestureDescription.StrokeDescription(p, 0, 60));
                return dispatchGesture(gb.build(), null, null);
            }
        } catch (Exception ignored) {}
        return false;
    }

    private AccessibilityNodeInfo findRebootNode(AccessibilityNodeInfo node) {
        if (node == null) return null;
        CharSequence t = node.getText();
        CharSequence d = node.getContentDescription();
        if (matchesRebootText(t) || matchesRebootText(d)) {
            return node;
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo found = findRebootNode(node.getChild(i));
            if (found != null) return found;
        }
        return null;
    }

    private boolean matchesRebootText(CharSequence cs) {
        if (cs == null) return false;
        String s = cs.toString().toLowerCase(java.util.Locale.ROOT).trim();
        return s.contains("перезапуск")
                || s.contains("перезагруз")
                || s.contains("restart")
                || s.contains("reboot");
    }
}
