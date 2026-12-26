package io.dsh.batteryguard;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * A single, native settings-style screen for the low-battery automatic shutdown feature.
 * No AndroidX, no network permission, no telemetry.
 */
public class MainActivity extends Activity {
    private static final String TAG = BatteryGuardService.TAG;
    private static final int REQUEST_NOTIFICATIONS = 4201;

    private static final int COLOR_INK = 0xFF15251F;
    private static final int COLOR_MUTED = 0xFF65786F;
    private static final int COLOR_ACCENT = 0xFF176B50;
    private static final int COLOR_ACCENT_SOFT = 0xFFE0F1E7;
    private static final int COLOR_WARN = 0xFF9A5B00;
    private static final int COLOR_WARN_SOFT = 0xFFFFEED4;
    private static final int COLOR_DONE_BG = 0xFFEDF3EF;
    private static final int COLOR_WHITE = 0xFFFFFFFF;
    private static final int COLOR_DIVIDER = 0xFFE9EFEA;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private boolean updatingUi;
    private boolean batteryDialogShown;
    private boolean receiverRegistered;

    private BatteryRingView batteryRing;
    private Switch guardSwitch;
    private SeekBar thresholdSeek;
    private TextView tvBatteryStatus;
    private TextView tvPlan;
    private TextView tvGuardState;
    private TextView tvThresholdValue;
    private TextView tvThresholdDescription;
    private TextView tvPermissionSummary;
    private TextView tvAccessibilityState;
    private TextView tvOptimizationState;
    private TextView tvNotificationState;
    private TextView btnAccessibility;
    private TextView btnOptimization;
    private TextView btnNotification;

    private int batteryPercent = -1;
    private boolean batteryCharging;
    private int batteryPlugged;
    private boolean batteryReceiverHasData;

    private final BroadcastReceiver uiBatteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                return;
            }
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
            batteryPercent = BatteryRules.percent(level, scale);
            batteryCharging = BatteryRules.isCharging(plugged, status);
            batteryPlugged = plugged;
            batteryReceiverHasData = true;
            updateBatteryUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureWindow();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(getColor(R.color.page_bg));
        scroll.setClipToPadding(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), dp(24));
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        buildHeader(content);
        buildHeroCard(content);
        buildGuardSwitchCard(content);
        buildThresholdCard(content);
        buildPermissionsCard(content);
        buildHowItWorksCard(content);

        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top;
                int bottom;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets bars = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    top = bars.top;
                    bottom = bars.bottom;
                } else {
                    top = insets.getSystemWindowInsetTop();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(0, top, 0, bottom);
                return insets;
            }
        });

        setContentView(scroll);
        scroll.requestApplyInsets();
        refreshUi();
    }

    @SuppressWarnings("deprecation")
    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        }
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    // ---------------------------------------------------------------------------------------------
    // Layout
    // ---------------------------------------------------------------------------------------------

    private void buildHeader(LinearLayout content) {
        TextView eyebrow = makeText("电池保护", 12.5f, COLOR_ACCENT, Typeface.BOLD);
        eyebrow.setLetterSpacing(0.14f);
        content.addView(eyebrow);

        TextView title = makeText("低电量自动关机", 30f, COLOR_INK, Typeface.BOLD);
        LinearLayout.LayoutParams titleParams = wrapParams();
        titleParams.topMargin = dp(6);
        content.addView(title, titleParams);

        TextView subtitle = makeText("给手机设一条电量底线：降到设定值就自动关机，减少深度放电。", 14.5f, COLOR_MUTED, Typeface.NORMAL);
        subtitle.setLineSpacing(dp(3), 1.08f);
        LinearLayout.LayoutParams subtitleParams = matchParams();
        subtitleParams.topMargin = dp(8);
        content.addView(subtitle, subtitleParams);
    }

    private void buildHeroCard(LinearLayout content) {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(dp(22), dp(20), dp(22), dp(22));
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF092F28, 0xFF125B49});
        background.setCornerRadius(dp(28));
        hero.setBackground(background);
        hero.setElevation(dp(3));
        LinearLayout.LayoutParams heroParams = matchParams();
        heroParams.topMargin = dp(22);
        content.addView(hero, heroParams);

        batteryRing = new BatteryRingView(this);
        hero.addView(batteryRing, new LinearLayout.LayoutParams(dp(204), dp(204)));

        tvBatteryStatus = makeText("正在读取电池状态…", 14f, 0xFFD8F1E4, Typeface.NORMAL);
        tvBatteryStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = wrapParams();
        statusParams.topMargin = dp(4);
        hero.addView(tvBatteryStatus, statusParams);

        tvPlan = makeText("", 13f, 0xFFE9FFF2, Typeface.BOLD);
        tvPlan.setGravity(Gravity.CENTER);
        tvPlan.setPadding(dp(16), dp(8), dp(16), dp(8));
        tvPlan.setBackground(rounded(0x26FFFFFF, 100));
        LinearLayout.LayoutParams planParams = wrapParams();
        planParams.topMargin = dp(14);
        hero.addView(tvPlan, planParams);
    }

    private void buildGuardSwitchCard(LinearLayout content) {
        LinearLayout card = newCard();
        LinearLayout.LayoutParams cardParams = matchParams();
        cardParams.topMargin = dp(16);
        content.addView(card, cardParams);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout textColumn = new LinearLayout(this);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText("自动关机", 18f, COLOR_INK, Typeface.BOLD);
        textColumn.addView(title);
        tvGuardState = makeText("未开启", 13.5f, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams stateParams = wrapParams();
        stateParams.topMargin = dp(4);
        textColumn.addView(tvGuardState, stateParams);
        row.addView(textColumn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        guardSwitch = new Switch(this);
        guardSwitch.setShowText(false);
        guardSwitch.setContentDescription("自动关机总开关");
        row.addView(guardSwitch, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        card.addView(row);

        guardSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingUi) {
                return;
            }
            onGuardSwitchChanged(isChecked);
        });
    }

    private void buildThresholdCard(LinearLayout content) {
        LinearLayout card = newCard();
        LinearLayout.LayoutParams cardParams = matchParams();
        cardParams.topMargin = dp(12);
        content.addView(card, cardParams);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = makeText("关机电量阈值", 17f, COLOR_INK, Typeface.BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        tvThresholdValue = makeText("5%", 27f, COLOR_ACCENT, Typeface.BOLD);
        titleRow.addView(tvThresholdValue);
        card.addView(titleRow);

        thresholdSeek = new SeekBar(this);
        thresholdSeek.setMax(GuardPrefs.MAX_THRESHOLD - GuardPrefs.MIN_THRESHOLD);
        thresholdSeek.setProgress(GuardPrefs.DEFAULT_THRESHOLD - GuardPrefs.MIN_THRESHOLD);
        thresholdSeek.setProgressTintList(ColorStateList.valueOf(COLOR_ACCENT));
        thresholdSeek.setThumbTintList(ColorStateList.valueOf(COLOR_ACCENT));
        thresholdSeek.setProgressBackgroundTintList(ColorStateList.valueOf(0xFFD7E3DB));
        thresholdSeek.setContentDescription("关机电量阈值");
        LinearLayout.LayoutParams seekParams = matchParams();
        seekParams.topMargin = dp(8);
        card.addView(thresholdSeek, seekParams);

        LinearLayout rangeRow = new LinearLayout(this);
        rangeRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView rangeMin = makeText("1%", 12f, COLOR_MUTED, Typeface.NORMAL);
        TextView rangeHint = makeText("默认 5% · 建议不超过 10%", 12f, COLOR_MUTED, Typeface.NORMAL);
        rangeHint.setGravity(Gravity.CENTER);
        TextView rangeMax = makeText("20%", 12f, COLOR_MUTED, Typeface.NORMAL);
        rangeRow.addView(rangeMin);
        rangeRow.addView(rangeHint, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        rangeRow.addView(rangeMax);
        card.addView(rangeRow);

        tvThresholdDescription = makeText("", 13.5f, COLOR_MUTED, Typeface.NORMAL);
        tvThresholdDescription.setLineSpacing(dp(2), 1.06f);
        LinearLayout.LayoutParams descParams = matchParams();
        descParams.topMargin = dp(8);
        card.addView(tvThresholdDescription, descParams);

        thresholdSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                int threshold = GuardPrefs.MIN_THRESHOLD + progress;
                GuardPrefs.setThreshold(MainActivity.this, threshold);
                updateThresholdUi(threshold);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void buildPermissionsCard(LinearLayout content) {
        LinearLayout card = newCard();
        LinearLayout.LayoutParams cardParams = matchParams();
        cardParams.topMargin = dp(12);
        content.addView(card, cardParams);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = makeText("运行权限", 17f, COLOR_INK, Typeface.BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        tvPermissionSummary = makeText("检查中…", 12f, COLOR_MUTED, Typeface.BOLD);
        tvPermissionSummary.setPadding(dp(11), dp(5), dp(11), dp(5));
        titleRow.addView(tvPermissionSummary);
        card.addView(titleRow);

        TextView subtitle = makeText("以下三项就绪后，功能才能在锁屏和低电量时可靠执行。", 13.5f, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams subParams = matchParams();
        subParams.topMargin = dp(6);
        card.addView(subtitle, subParams);

        addDivider(card, 16);
        TextView[] accessRow = addPermissionRow(card, "无障碍服务",
                "用于调出系统电源菜单并点击“关机”，只在触发时工作。");
        tvAccessibilityState = accessRow[0];
        btnAccessibility = accessRow[1];
        addDivider(card, 0);
        TextView[] optimizationRow = addPermissionRow(card, "后台电池优化",
                "设为不受限制，避免系统在接近关机电量时暂停后台守护。");
        tvOptimizationState = optimizationRow[0];
        btnOptimization = optimizationRow[1];
        addDivider(card, 0);
        TextView[] notificationRow = addPermissionRow(card, "常驻通知",
                "显示后台守护状态，并在权限异常时及时提醒。");
        tvNotificationState = notificationRow[0];
        btnNotification = notificationRow[1];

        btnAccessibility.setOnClickListener(v -> openAccessibilitySettings());
        btnOptimization.setOnClickListener(v -> requestIgnoreBatteryOptimization());
        btnNotification.setOnClickListener(v -> requestNotificationPermission());
    }

    private void addDivider(LinearLayout parent, int topMarginDp) {
        View divider = new View(this);
        divider.setBackgroundColor(COLOR_DIVIDER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.9f)));
        params.topMargin = dp(topMarginDp);
        parent.addView(divider, params);
    }

    /** Returns [descriptionView, actionPill]. */
    private TextView[] addPermissionRow(LinearLayout parent, String title, String description) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(13), 0, dp(13));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = makeText(title, 15f, COLOR_INK, Typeface.BOLD);
        column.addView(titleView);
        TextView descView = makeText(description, 13f, COLOR_MUTED, Typeface.NORMAL);
        descView.setLineSpacing(dp(2), 1.04f);
        LinearLayout.LayoutParams descParams = matchParams();
        descParams.topMargin = dp(3);
        column.addView(descView, descParams);

        row.addView(column, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView pill = makePill("检查中");
        LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pillParams.leftMargin = dp(12);
        row.addView(pill, pillParams);
        parent.addView(row);
        return new TextView[]{descView, pill};
    }

    private void buildHowItWorksCard(LinearLayout content) {
        LinearLayout card = newCard();
        card.setBackground(rounded(0xFFE7F2EB, 22));
        card.setElevation(0);
        LinearLayout.LayoutParams cardParams = matchParams();
        cardParams.topMargin = dp(12);
        content.addView(card, cardParams);

        TextView title = makeText("工作方式", 14.5f, 0xFF174B3B, Typeface.BOLD);
        card.addView(title);
        TextView body = makeText(
                "开启后，应用会在通知栏显示运行状态。当电量降到设定阈值且未充电时，会唤醒屏幕、调出系统电源菜单并自动点击“关机”。插上电源时不会触发；关机后如需开机，请按手机电源键。",
                13f, 0xFF36594B, Typeface.NORMAL);
        body.setLineSpacing(dp(3), 1.04f);
        LinearLayout.LayoutParams bodyParams = matchParams();
        bodyParams.topMargin = dp(8);
        card.addView(body, bodyParams);

        TextView preview = makePill("预览系统关机菜单（不会关机）");
        preview.setPadding(dp(16), dp(10), dp(16), dp(10));
        preview.setBackground(rounded(0xFFD6EDE0, 100));
        preview.setOnClickListener(v -> previewPowerMenu());
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        previewParams.topMargin = dp(14);
        previewParams.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(preview, previewParams);

        TextView footer = makeText("无需 Root · 设置仅保存在本机 · 无网络权限", 12f, COLOR_MUTED, Typeface.NORMAL);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams footerParams = matchParams();
        footerParams.topMargin = dp(16);
        content.addView(footer, footerParams);
    }

    // ---------------------------------------------------------------------------------------------
    // State / UI updates
    // ---------------------------------------------------------------------------------------------

    private void refreshUi() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        boolean enabled = GuardPrefs.isEnabled(this);
        updatingUi = true;
        guardSwitch.setChecked(enabled);
        updatingUi = false;

        int threshold = GuardPrefs.getThreshold(this);
        thresholdSeek.setProgress(threshold - GuardPrefs.MIN_THRESHOLD);
        updateThresholdUi(threshold);

        boolean serviceRunning = BatteryGuardService.isRunning();
        if (!enabled) {
            tvGuardState.setText("未开启");
            tvGuardState.setTextColor(COLOR_MUTED);
        } else if (serviceRunning) {
            tvGuardState.setText("已开启 · 后台守护运行中");
            tvGuardState.setTextColor(COLOR_ACCENT);
        } else {
            tvGuardState.setText("已开启 · 正在启动后台守护…");
            tvGuardState.setTextColor(COLOR_WARN);
        }
        updatePermissionUi();
        updateBatteryUi();
    }

    private void updateThresholdUi(int threshold) {
        tvThresholdValue.setText(threshold + "%");
        tvThresholdDescription.setText("未充电时，电量降到 " + threshold
                + "% 或以下会自动关机。调高会更早触发，建议保留默认的 5%。");
        batteryRing.setThreshold(threshold);
        updateBatteryUi();
    }

    private void updateBatteryUi() {
        boolean enabled = GuardPrefs.isEnabled(this);
        int threshold = GuardPrefs.getThreshold(this);
        batteryRing.setBatteryState(batteryPercent, batteryCharging);

        if (!batteryReceiverHasData || batteryPercent < 0) {
            tvBatteryStatus.setText("正在读取电池状态…");
        } else if (batteryCharging) {
            tvBatteryStatus.setText("正在充电（" + plugLabel() + "）· 暂不触发自动关机");
        } else if (batteryPercent <= threshold) {
            tvBatteryStatus.setText("正在使用电池 · 已达到设定阈值");
        } else {
            tvBatteryStatus.setText("正在使用电池 · 距离阈值还有 " + (batteryPercent - threshold) + "%");
        }

        String plan;
        if (!enabled) {
            plan = "自动关机已关闭";
        } else if (batteryPercent < 0) {
            plan = "已开启 · 正在读取电量";
        } else if (batteryCharging) {
            plan = "充电中 · 电量 ≤ " + threshold + "% 时暂不触发";
        } else if (batteryPercent <= threshold) {
            plan = BatteryGuardService.isRunning()
                    ? "电量已达阈值 · 正在执行自动关机"
                    : "电量已达阈值 · 后台守护尚未就绪";
        } else {
            plan = "将在电量 ≤ " + threshold + "% 时自动关机";
        }
        tvPlan.setText(plan);
    }

    private void updatePermissionUi() {
        boolean accessEnabled = isAccessibilityServiceEnabled();
        boolean accessConnected = PowerAccessibilityService.isConnected();
        boolean ignoringOptimization = isIgnoringBatteryOptimizations();
        boolean notificationsOk = hasNotificationPermission();
        int pending = 0;

        if (accessEnabled && accessConnected) {
            tvAccessibilityState.setText("已开启并已连接，可以自动点击系统关机。");
            tvAccessibilityState.setTextColor(COLOR_MUTED);
            stylePill(btnAccessibility, "已就绪", COLOR_MUTED, COLOR_DONE_BG, false);
        } else if (accessEnabled) {
            tvAccessibilityState.setText("已开启，正在等待系统连接服务…");
            tvAccessibilityState.setTextColor(COLOR_WARN);
            stylePill(btnAccessibility, "管理", COLOR_ACCENT, COLOR_ACCENT_SOFT, true);
            pending++;
        } else {
            tvAccessibilityState.setText("尚未开启 — 这是自动关机必需的能力。");
            tvAccessibilityState.setTextColor(COLOR_WARN);
            stylePill(btnAccessibility, "去开启", COLOR_WHITE, COLOR_ACCENT, true);
            pending++;
        }

        if (ignoringOptimization) {
            tvOptimizationState.setText("已设为不受限制，可以在后台持续守护。");
            tvOptimizationState.setTextColor(COLOR_MUTED);
            stylePill(btnOptimization, "已就绪", COLOR_MUTED, COLOR_DONE_BG, false);
        } else {
            tvOptimizationState.setText("仍受电池优化管理，低电量时可能被延迟或暂停。");
            tvOptimizationState.setTextColor(COLOR_WARN);
            stylePill(btnOptimization, "去设置", COLOR_WHITE, COLOR_ACCENT, true);
            pending++;
        }

        if (notificationsOk) {
            tvNotificationState.setText("已授权，可在通知栏查看后台守护状态。");
            tvNotificationState.setTextColor(COLOR_MUTED);
            stylePill(btnNotification, "已就绪", COLOR_MUTED, COLOR_DONE_BG, false);
        } else {
            tvNotificationState.setText("未授权，后台状态和异常提醒将无法显示。");
            tvNotificationState.setTextColor(COLOR_WARN);
            stylePill(btnNotification, "去授权", COLOR_WHITE, COLOR_ACCENT, true);
            pending++;
        }

        if (pending == 0) {
            tvPermissionSummary.setText("全部就绪");
            tvPermissionSummary.setTextColor(COLOR_ACCENT);
            tvPermissionSummary.setBackground(rounded(COLOR_ACCENT_SOFT, 100));
        } else {
            tvPermissionSummary.setText("还需 " + pending + " 项");
            tvPermissionSummary.setTextColor(COLOR_WARN);
            tvPermissionSummary.setBackground(rounded(COLOR_WARN_SOFT, 100));
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Actions
    // ---------------------------------------------------------------------------------------------

    private void onGuardSwitchChanged(boolean enabled) {
        if (enabled) {
            GuardPrefs.setEnabled(this, true);
            if (!hasNotificationPermission()) {
                requestNotificationPermission();
            }
            startGuardService();
            refreshUi();
            if (!isAccessibilityServiceEnabled()) {
                showAccessibilityGuidance();
            } else {
                maybePromptBatteryOptimization();
            }
        } else {
            GuardPrefs.setEnabled(this, false);
            stopService(new Intent(this, BatteryGuardService.class));
            refreshUi();
        }
    }

    private void startGuardService() {
        try {
            startForegroundService(new Intent(this, BatteryGuardService.class));
            uiHandler.postDelayed(this::refreshUi, 250);
        } catch (RuntimeException e) {
            Log.e(TAG, "Unable to start guard service", e);
            GuardPrefs.setEnabled(this, false);
            Toast.makeText(this, "无法启动后台守护，请重试。", Toast.LENGTH_LONG).show();
        }
    }

    private void showAccessibilityGuidance() {
        new AlertDialog.Builder(this)
                .setTitle("还差一步：开启无障碍服务")
                .setMessage("普通应用没有直接关机的系统权限。开启“低电量自动关机”的无障碍服务后，达到阈值时它只会做两件事：调出系统电源菜单、点击其中的“关机”。\n\n它不会读取或上传你在其他应用里的内容。")
                .setPositiveButton("去开启", (dialog, which) -> openAccessibilitySettings())
                .setNegativeButton("稍后", null)
                .show();
    }

    private void maybePromptBatteryOptimization() {
        if (batteryDialogShown || !GuardPrefs.isEnabled(this)) {
            return;
        }
        if (isIgnoringBatteryOptimizations() || !isAccessibilityServiceEnabled()) {
            return;
        }
        batteryDialogShown = true;
        new AlertDialog.Builder(this)
                .setTitle("让后台守护保持运行")
                .setMessage("请允许“低电量自动关机”不受电池优化限制，避免系统在电量接近阈值时暂停监测。")
                .setPositiveButton("允许", (dialog, which) -> requestIgnoreBatteryOptimization())
                .setNegativeButton("稍后", null)
                .show();
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (RuntimeException e) {
            Toast.makeText(this, "请到系统设置 → 无障碍 中开启本服务。", Toast.LENGTH_LONG).show();
        }
    }

    private void requestIgnoreBatteryOptimization() {
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (RuntimeException ignored) {
                Toast.makeText(this, "请到系统设置 → 电池 → 电池优化 中将本应用设为不受限制。", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        } else {
            refreshUi();
        }
    }

    private void previewPowerMenu() {
        if (!PowerAccessibilityService.isConnected()) {
            Toast.makeText(this, "请先开启无障碍服务，再预览关机菜单。", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean opened = PowerAccessibilityService.previewPowerDialog();
        Toast.makeText(this, opened ? "这是系统电源菜单，不会自动关机。按返回键关闭。"
                : "暂时无法打开电源菜单，请稍后重试。", Toast.LENGTH_LONG).show();
    }

    private boolean isAccessibilityServiceEnabled() {
        try {
            AccessibilityManager manager = (AccessibilityManager) getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (manager != null) {
                List<AccessibilityServiceInfo> services =
                        manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                if (services != null) {
                    for (AccessibilityServiceInfo info : services) {
                        ResolveInfo resolveInfo = info.getResolveInfo();
                        if (resolveInfo != null && resolveInfo.serviceInfo != null
                                && getPackageName().equals(resolveInfo.serviceInfo.packageName)
                                && PowerAccessibilityService.class.getName().equals(resolveInfo.serviceInfo.name)) {
                            return true;
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not query AccessibilityManager", e);
        }

        // Fallback for the brief window before AccessibilityManager refreshes its cache.
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled != null) {
            ComponentName expected = new ComponentName(this, PowerAccessibilityService.class);
            for (String part : enabled.split(":")) {
                ComponentName component = ComponentName.unflattenFromString(part);
                if (expected.equals(component)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isIgnoringBatteryOptimizations() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true;
        }
        return checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private String plugLabel() {
        switch (batteryPlugged) {
            case BatteryManager.BATTERY_PLUGGED_AC:
                return "电源适配器";
            case BatteryManager.BATTERY_PLUGGED_USB:
                return "USB";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS:
                return "无线充电";
            default:
                return "已连接电源";
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Activity lifecycle / permission result
    // ---------------------------------------------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        if (!receiverRegistered) {
            registerReceiver(uiBatteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            receiverRegistered = true;
        }
        refreshUi();
        // Accessibility may take a moment to bind after the user returns from system settings.
        uiHandler.postDelayed(this::refreshUi, 700);
        uiHandler.postDelayed(this::maybePromptBatteryOptimization, 900);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (receiverRegistered) {
            try {
                unregisterReceiver(uiBatteryReceiver);
            } catch (IllegalArgumentException ignored) {
                // Already unregistered.
            }
            receiverRegistered = false;
        }
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            refreshUi();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && !hasNotificationPermission()
                    && GuardPrefs.isEnabled(this)
                    && !shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)) {
                try {
                    Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                    startActivity(intent);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Could not open notification settings", e);
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // View helpers
    // ---------------------------------------------------------------------------------------------

    private LinearLayout newCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(19), dp(20), dp(19));
        card.setBackground(rounded(COLOR_WHITE, 24));
        card.setElevation(dp(1));
        return card;
    }

    private TextView makeText(String value, float sizeSp, int color, int style) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        if (style == Typeface.BOLD) {
            view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        } else {
            view.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        }
        return view;
    }

    private TextView makePill(String text) {
        TextView pill = new TextView(this);
        pill.setText(text);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setGravity(Gravity.CENTER);
        pill.setIncludeFontPadding(false);
        pill.setPadding(dp(13), dp(8), dp(13), dp(8));
        pill.setMinWidth(dp(68));
        pill.setClickable(true);
        pill.setFocusable(true);
        return pill;
    }

    private void stylePill(TextView pill, String text, int textColor, int backgroundColor, boolean enabled) {
        pill.setText(text);
        pill.setTextColor(textColor);
        pill.setBackground(rounded(backgroundColor, 100));
        pill.setEnabled(enabled);
        pill.setClickable(enabled);
        pill.setFocusable(enabled);
        pill.setAlpha(enabled ? 1f : 0.92f);
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private LinearLayout.LayoutParams matchParams() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams wrapParams() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
