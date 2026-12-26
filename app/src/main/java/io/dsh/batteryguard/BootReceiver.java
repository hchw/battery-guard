package io.dsh.batteryguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Restores the foreground guard after a reboot or an app update, if the user left it enabled. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!GuardPrefs.isEnabled(context)) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            try {
                context.startForegroundService(new Intent(context, BatteryGuardService.class));
                Log.i(BatteryGuardService.TAG, "Guard restarted after " + action);
            } catch (Exception e) {
                Log.e(BatteryGuardService.TAG, "Could not restore guard after " + action, e);
            }
        }
    }
}
