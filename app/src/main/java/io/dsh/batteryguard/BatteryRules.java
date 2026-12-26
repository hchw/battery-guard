package io.dsh.batteryguard;

/**
 * Pure decision logic. Kept free of Android framework calls so it can be covered by JVM unit tests.
 */
public final class BatteryRules {
    // Values mirrored from android.os.BatteryManager for testability.
    public static final int STATUS_CHARGING = 2;
    public static final int STATUS_FULL = 5;

    private BatteryRules() {
    }

    /** Returns the integer percentage, or -1 when the sticky broadcast is incomplete. */
    public static int percent(int level, int scale) {
        if (scale <= 0 || level < 0) {
            return -1;
        }
        return (int) Math.floor((level * 100.0) / scale);
    }

    public static boolean isCharging(int plugged, int status) {
        return plugged != 0 || status == STATUS_CHARGING || status == STATUS_FULL;
    }

    public static boolean shouldTrigger(int level, int scale, int threshold, int plugged, int status) {
        int percent = percent(level, scale);
        return percent >= 0 && percent <= threshold && !isCharging(plugged, status);
    }
}
