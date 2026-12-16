package com.tcl.darkglass.installer;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public class InstallerActivity extends Activity {

    private static final String PKG_LAUNCHER = "com.tcl.darkglass.launcher";
    private static final String PKG_BROWSER = "com.tcl.darkglass.browser";

    private TextView stLauncher, stBrowser;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatuses();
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
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#07090F"));

        ImageView bg = new ImageView(this);
        bg.setImageResource(R.drawable.cinema_bg_gold);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(bg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View veil = new View(this);
        veil.setBackgroundColor(Color.parseColor("#B8060810"));
        root.addView(veil, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(34), dp(26), dp(34), dp(26));
        panel.setBackground(makeGlass(Color.parseColor("#E60D111E"), Color.parseColor("#44D4A373"), 22, 1));
        root.addView(panel, new FrameLayout.LayoutParams(
                dp(680), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView title = new TextView(this);
        title.setText("УСТАНОВЩИК TCL CINEMA OS v1.5");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        panel.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Универсальная установка оболочки Dark Glass + Cinema Browser на любой Android TV");
        sub.setTextColor(Color.parseColor("#B8FFFFFF"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(6), 0, dp(20));
        panel.addView(sub);

        stLauncher = new TextView(this);
        View step1 = makeStepRow("1. Установить оболочку TCL Cinema OS v1.5", stLauncher, new View.OnClickListener() {
            @Override public void onClick(View v) { extractAndInstall(R.raw.launcher_pkg, "launcher.apk"); }
        });
        panel.addView(step1);

        stBrowser = new TextView(this);
        panel.addView(makeStepRow("2. Установить браузер Cinema Browser v1.0", stBrowser, new View.OnClickListener() {
            @Override public void onClick(View v) { extractAndInstall(R.raw.browser_pkg, "browser.apk"); }
        }));

        TextView stAcc = new TextView(this);
        stAcc.setText("Открыть →");
        stAcc.setTextColor(Color.parseColor("#7DD3FC"));
        panel.addView(makeStepRow("3. Включить службу «TCL Cinema OS Питание» (громкость и перезагрузка)", stAcc, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
                }
            }
        }));

        TextView stLaunch = new TextView(this);
        stLaunch.setText("Запустить ▶");
        stLaunch.setTextColor(Color.parseColor("#6EE7B7"));
        panel.addView(makeStepRow("4. Запустить TCL Cinema OS (и выбрать главным лаунчером)", stLaunch, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = getPackageManager().getLaunchIntentForPackage(PKG_LAUNCHER);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } else {
                    Toast.makeText(InstallerActivity.this, "Сначала выполните Шаг 1", Toast.LENGTH_SHORT).show();
                }
            }
        }));

        setContentView(root);
        step1.requestFocus();
    }

    private View makeStepRow(String label, TextView statusView, View.OnClickListener click) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setPadding(dp(18), dp(14), dp(18), dp(14));
        row.setBackground(makeGlass(Color.parseColor("#99141A2C"), Color.parseColor("#30FFFFFF"), 14, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        row.setLayoutParams(lp);

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(Color.WHITE);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        lTv.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(lTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(statusView);

        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.03f : 1.0f).scaleY(hasFocus ? 1.03f : 1.0f).setDuration(120).start();
                row.setBackground(makeGlass(
                        hasFocus ? Color.parseColor("#38FFFFFF") : Color.parseColor("#99141A2C"),
                        hasFocus ? Color.WHITE : Color.parseColor("#30FFFFFF"), 14, hasFocus ? 2 : 1));
            }
        });
        row.setOnClickListener(click);
        return row;
    }

    private boolean isInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void refreshStatuses() {
        boolean hasL = isInstalled(PKG_LAUNCHER);
        stLauncher.setText(hasL ? "✓ Установлено" : "Установить");
        stLauncher.setTextColor(hasL ? Color.parseColor("#34D399") : Color.parseColor("#FDE047"));

        boolean hasB = isInstalled(PKG_BROWSER);
        stBrowser.setText(hasB ? "✓ Установлено" : "Установить");
        stBrowser.setTextColor(hasB ? Color.parseColor("#34D399") : Color.parseColor("#FDE047"));
    }

    private void extractAndInstall(int rawResId, String fileName) {
        try {
            if (!getPackageManager().canRequestPackageInstalls()) {
                Toast.makeText(this, "Разрешите установку из неизвестных источников для Установщика", Toast.LENGTH_LONG).show();
                Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
                startActivity(perm);
                return;
            }

            File outFile = new File(getCacheDir(), fileName);
            try (InputStream is = getResources().openRawResource(rawResId);
                 FileOutputStream fos = new FileOutputStream(outFile)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = is.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                }
            }

            Uri apkUri = Uri.parse("content://" + ApkContentProvider.AUTHORITY + "/" + fileName);
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(apkUri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(install);
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка запуска установки: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
