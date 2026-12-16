package com.tcl.darkglass.launcher;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class CinemaDreamService extends DreamService {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ImageView artView;
    private LinearLayout clockBox;
    private TextView clockTv, dateTv;
    private boolean zoomedIn = false;
    private int cornerIdx = 0;

    private final Runnable clockTicker = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 15000);
        }
    };

    private final Runnable motionTicker = new Runnable() {
        @Override
        public void run() {
            if (artView != null) {
                zoomedIn = !zoomedIn;
                float scale = zoomedIn ? 1.07f : 1.0f;
                float tx = zoomedIn ? dp(14) : -dp(14);
                artView.animate()
                        .scaleX(scale)
                        .scaleY(scale)
                        .translationX(tx)
                        .setDuration(14000)
                        .start();
            }
            // Gently shift clock corner every 14s to prevent panel burn-in
            if (clockBox != null) {
                cornerIdx = (cornerIdx + 1) % 2;
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) clockBox.getLayoutParams();
                lp.gravity = (cornerIdx == 0) ? (Gravity.BOTTOM | Gravity.END) : (Gravity.BOTTOM | Gravity.START);
                clockBox.setLayoutParams(lp);
            }
            handler.postDelayed(this, 14500);
        }
    };

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        artView = new ImageView(this);
        artView.setImageResource(R.drawable.screensaver_tcl_cinema_os);
        artView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(artView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Floating Dark Glass clock pill
        clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockBox.setGravity(Gravity.CENTER_HORIZONTAL);
        clockBox.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.parseColor("#99080B14"));
        pillBg.setCornerRadius(dp(16));
        pillBg.setStroke(dp(1), Color.parseColor("#44FFFFFF"));
        clockBox.setBackground(pillBg);

        clockTv = new TextView(this);
        clockTv.setTextColor(Color.WHITE);
        clockTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        clockTv.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clockBox.addView(clockTv);

        dateTv = new TextView(this);
        dateTv.setTextColor(Color.parseColor("#CCFFFFFF"));
        dateTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        clockBox.addView(dateTv);

        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        cLp.setMargins(dp(36), dp(28), dp(36), dp(28));
        root.addView(clockBox, cLp);

        setContentView(root);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        updateClock();
        handler.post(clockTicker);
        handler.postDelayed(motionTicker, 800);
    }

    @Override
    public void onDreamingStopped() {
        super.onDreamingStopped();
        handler.removeCallbacks(clockTicker);
        handler.removeCallbacks(motionTicker);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            finish();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void updateClock() {
        Date now = new Date();
        if (clockTv != null) {
            clockTv.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
        }
        if (dateTv != null) {
            dateTv.setText(new SimpleDateFormat("EEE, d MMM", new Locale("ru")).format(now));
        }
    }
}
