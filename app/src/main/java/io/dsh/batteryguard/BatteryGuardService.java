package io.dsh.batteryguard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

/**
 * Foreground guard that watches the sticky battery broadcast and asks the accessibility bridge to
 * use the system power menu when the configured low-battery threshold is reached while unplugged.
 */
public class BatteryGuardService extends Service {
    public static final String TAG = "BatteryGuard";
    private static final String CHANNEL_STATUS = "guard_status";
    private static final String CHANNEL_ALERT = "guard_alerts";
    private static final int NOTIFICATION_ID = 4101;
    private static final int ALERT_ID = 4102;
    private static final long RETRY_DELAY_MS = 15_000L;

    private static volatile boolean running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private PowerManager.WakeLock wakeLock;
    private boolean receiverRegistered;
    private boolean handled;
    private boolean problemNotified;
    private long lastAttemptElapsed = -RETRY_DELAY_MS * 10;
    private int lastLevel = -1;
    private int lastScale = 100;
    private int lastPlugged = 0;
    private int lastStatus = BatteryManager.BATTERY_STATUS_UNKNOWN;
    private int lastPercent = -1;
    private boolean lastCharging;
    private String lastOngoingText = "";

    private final Runnable retryRunnable = new Runnable() {
        @Override
        public void run() {
            if (GuardPrefs.isEnabled(BatteryGuardService.this) && lastLevel >= 0 && !handled) {
                evaluate(lastLevel, lastScale, lastPlugged, lastStatus);
            }
        }
    };

    private final PowerAccessibilityService.Callback shutdownCallback = new PowerAccessibilityService.Callback() {
        @Override
        public void onAttemptFinished(int clicks) {
            Log.i(TAG, "Shutdown UI callback: clicks=" + clicks);
            if (clicks > 0) {
                // The power control was activated. If the phone is still alive, respect a possible
                // manual cancel and wait for charging / a higher level / a fresh enable to re-arm.
                handled = true;
                problemNotified = false;
                dismissAlert();
                handler.removeCallbacks(retryRunnable);
                updateOngoingNotification();
            } else if (GuardPrefs.isEnabled(BatteryGuardService.this)) {
                Log.w(TAG, "Shutdown UI could not be completed; will retry");
                updateOngoingNotification();
                scheduleRetry(RETRY_DELAY_MS);
            }
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                return;
            }
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
            evaluate(level, scale, plugged, status);
        }
    };

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                    if (!GuardPrefs.isEnabled(BatteryGuardService.this)) {
                        stopSelf();
                        return;
                    }
                    if (GuardPrefs.KEY_THRESHOLD.equals(key)) {
                        // A new threshold is a fresh intent to arm the feature.
                        handled = false;
                        problemNotified = false;
                        lastAttemptElapsed = -RETRY_DELAY_MS * 10;
                        handler.removeCallbacks(retryRunnable);
                        dismissAlert();
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (lastLevel >= 0) {
                                    evaluate(lastLevel, lastScale, lastPlugged, lastStatus);
                                } else {
                                    updateOngoingNotification();
                                }
                            }
                        });
                    }
                }
            };

    public static boolean isRunning() {
        return running;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = GuardPrefs.prefs(this);
        createNotificationChannels();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                            | PowerManager.ACQUIRE_CAUSES_WAKEUP
                            | PowerManager.ON_AFTER_RELEASE,
                    "BatteryGuard:shutdownWake");
            wakeLock.setReferenceCounted(false);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Must enter the foreground promptly whenever startForegroundService() was used.
        startForeground(NOTIFICATION_ID, buildOngoingNotification(buildOngoingText()));
        running = true;
        if (!GuardPrefs.isEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        ensureRegistered();
        return START_STICKY;
    }

    private void ensureRegistered() {
        if (receiverRegistered) {
            return;
        }
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        receiverRegistered = true;
    }

    private void evaluate(int level, int scale, int plugged, int status) {
        lastLevel = level;
        lastScale = scale;
        lastPlugged = plugged;
        lastStatus = status;
        if (!GuardPrefs.isEnabled(this)) {
            updateOngoingNotification();
            return;
        }

        lastPercent = BatteryRules.percent(level, scale);
        lastCharging = BatteryRules.isCharging(plugged, status);
        int threshold = GuardPrefs.getThreshold(this);
        boolean shouldTrigger = BatteryRules.shouldTrigger(level, scale, threshold, plugged, status);

        if (!shouldTrigger) {
            // Charging or a higher battery level re-arms the feature for the next low-battery event.
            if (handled || problemNotified) {
                handled = false;
                problemNotified = false;
                dismissAlert();
                handler.removeCallbacks(retryRunnable);
            }
        } else if (!handled) {
            long now = SystemClock.elapsedRealtime();
            if (PowerAccessibilityService.isBusy()) {
                Log.d(TAG, "Shutdown UI attempt already in progress");
            } else if (now - lastAttemptElapsed >= RETRY_DELAY_MS) {
                lastAttemptElapsed = now;
                if (!PowerAccessibilityService.isConnected()) {
                    Log.w(TAG, "Threshold reached but accessibility service is not connected");
                    if (!problemNotified) {
                        problemNotified = true;
                        showProblemAlert("电量已降到 " + lastPercent + "%，但“低电量自动关机”的无障碍服务未开启或未连接，暂时无法自动关机。请打开应用检查权限。");
                    }
                    scheduleRetry(RETRY_DELAY_MS);
                } else {
                    if (wakeLock != null) {
                        // Wake the display so the system power dialog can be shown and operated.
                        wakeLock.acquire(20_000L);
                    }
                    Log.i(TAG, "Threshold reached: " + lastPercent + "% <= " + threshold
                            + "%, unplugged. Requesting shutdown UI.");
                    boolean started = PowerAccessibilityService.requestShutdown(shutdownCallback);
                    if (!started) {
                        Log.w(TAG, "Accessibility service did not start the shutdown sequence");
                        scheduleRetry(RETRY_DELAY_MS);
                    }
                }
            } else {
                scheduleRetry(RETRY_DELAY_MS - (now - lastAttemptElapsed));
            }
        }
        updateOngoingNotification();
    }

    private void scheduleRetry(long delayMs) {
        handler.removeCallbacks(retryRunnable);
        handler.postDelayed(retryRunnable, Math.max(250L, delayMs));
    }

    private String buildOngoingText() {
        int threshold = GuardPrefs.getThreshold(this);
        if (lastPercent < 0) {
            return "已开启 · 正在读取电量，降至 " + threshold + "% 时自动关机";
        }
        if (lastCharging) {
            return "已开启 · 正在充电，暂不触发（当前 " + lastPercent + "%）";
        }
        if (lastPercent <= threshold) {
            return handled ? "已触发系统关机流程 · 当前 " + lastPercent + "%"
                    : "电量 " + lastPercent + "% 已达到阈值，准备自动关机";
        }
        return "已开启 · 电量 ≤ " + threshold + "% 时自动关机（当前 " + lastPercent + "%）";
    }

    private void updateOngoingNotification() {
        String text = buildOngoingText();
        if (text.equals(lastOngoingText) && running) {
            return;
        }
        lastOngoingText = text;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildOngoingNotification(text));
        }
    }

    private Notification buildOngoingNotification(String text) {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_STATUS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    private void showProblemAlert(String message) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this, 1, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification alert = new Notification.Builder(this, CHANNEL_ALERT)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("低电量自动关机未能执行")
                .setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ERROR)
                .build();
        nm.notify(ALERT_ID, alert);
    }

    private void dismissAlert() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(ALERT_ID);
        }
    }

    private void createNotificationChannels() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        NotificationChannel status = new NotificationChannel(
                CHANNEL_STATUS,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW);
        status.setDescription(getString(R.string.notification_channel_desc));
        status.setShowBadge(false);
        status.setSound(null, null);
        status.enableVibration(false);
        nm.createNotificationChannel(status);

        NotificationChannel alert = new NotificationChannel(
                CHANNEL_ALERT,
                getString(R.string.alert_channel_name),
                NotificationManager.IMPORTANCE_HIGH);
        alert.setDescription(getString(R.string.alert_channel_desc));
        nm.createNotificationChannel(alert);
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (receiverRegistered) {
            try {
                unregisterReceiver(batteryReceiver);
            } catch (IllegalArgumentException ignored) {
                // Already unregistered.
            }
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
            receiverRegistered = false;
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }
}
