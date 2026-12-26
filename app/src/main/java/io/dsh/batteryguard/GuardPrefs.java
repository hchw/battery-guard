package io.dsh.batteryguard;

import android.content.Context;
import android.content.SharedPreferences;

/** Small, dependency-free persistence layer for the user-visible settings. */
public final class GuardPrefs {
    public static final int DEFAULT_THRESHOLD = 5;
    public static final int MIN_THRESHOLD = 1;
    public static final int MAX_THRESHOLD = 20;

    private static final String FILE_NAME = "battery_guard";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_THRESHOLD = "threshold";

    private GuardPrefs() {
    }

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public static int getThreshold(Context context) {
        return clampThreshold(prefs(context).getInt(KEY_THRESHOLD, DEFAULT_THRESHOLD));
    }

    public static void setThreshold(Context context, int threshold) {
        prefs(context).edit().putInt(KEY_THRESHOLD, clampThreshold(threshold)).apply();
    }

    public static int clampThreshold(int value) {
        return Math.max(MIN_THRESHOLD, Math.min(MAX_THRESHOLD, value));
    }
}
