package io.dsh.batteryguard;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A deliberately narrow accessibility bridge.
 *
 * Background apps on a stock, non-rooted Android phone are not allowed to power the device off.
 * This service therefore does only two things, and only while BatteryGuardService has explicitly
 * requested a low-battery shutdown:
 *   1. asks Android to open the system power dialog;
 *   2. clicks the system UI's own "Power off" / "关机" control (including a confirmation button).
 *
 * It ignores all accessibility events, never reads text from ordinary apps, and only searches
 * windows owned by SystemUI / the Android framework.
 */
public class PowerAccessibilityService extends AccessibilityService {
    public interface Callback {
        void onAttemptFinished(int clicks);
    }

    private static final String TAG = "BatteryGuardPower";
    private static final long FIRST_SCAN_DELAY_MS = 900;
    private static final long SCAN_INTERVAL_MS = 300;
    private static final long MAX_ATTEMPT_MS = 12_000;
    private static final int MAX_CLICKS = 3;
    private static final int MAX_NODES = 1200;

    private static final Set<String> POWER_OFF_LABELS = new HashSet<>(Arrays.asList(
            "关机", "關機", "关闭电源", "關閉電源", "关闭手机", "關閉手機",
            "关闭设备", "關閉裝置", "电源关闭", "關閉電源供應",
            "poweroff", "poweroffphone", "poweroffdevice", "shutdown", "shutdownphone",
            "turnoff", "turnoffphone", "switchoff", "powerdown"
    ));

    private static final Set<String> CONFIRM_LABELS = new HashSet<>(Arrays.asList(
            "确定", "確定", "确认", "確認", "好", "是的", "关机", "關機",
            "关闭电源", "關閉電源", "ok", "okay", "yes", "poweroff", "shutdown",
            "turnoff", "switchoff"
    ));

    private static volatile PowerAccessibilityService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable scanRunnable = this::scan;
    private boolean pending;
    private int clicks;
    private long startedAt;
    private long lastDumpBucket = -1;
    private Callback callback;

    public static boolean isConnected() {
        return instance != null;
    }

    public static boolean isBusy() {
        PowerAccessibilityService service = instance;
        return service != null && service.pending;
    }

    /**
     * Asks the connected accessibility service to carry out the shutdown UI sequence.
     * Returns false when the service is not connected or an attempt is already running.
     */
    public static boolean requestShutdown(Callback callback) {
        PowerAccessibilityService service = instance;
        if (service == null) {
            return false;
        }
        return service.begin(callback);
    }

    /** Opens the power dialog for a harmless preview; never clicks anything. */
    public static boolean previewPowerDialog() {
        PowerAccessibilityService service = instance;
        if (service == null || service.pending) {
            return false;
        }
        return service.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "Accessibility bridge connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Intentionally empty: the service is driven only by an explicit low-battery decision.
    }

    @Override
    public void onInterrupt() {
        // Nothing to interrupt; an in-flight attempt has its own timeout.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        Log.i(TAG, "Accessibility bridge unbound");
        cancelPending();
        if (instance == this) {
            instance = null;
        }
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cancelPending();
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    private boolean begin(Callback newCallback) {
        if (pending) {
            return false;
        }
        pending = true;
        clicks = 0;
        callback = newCallback;
        startedAt = SystemClock.uptimeMillis();
        lastDumpBucket = -1;
        boolean opened = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
        Log.i(TAG, "Requesting system power dialog: opened=" + opened);
        if (!opened) {
            finish(0);
            return false;
        }
        handler.postDelayed(scanRunnable, FIRST_SCAN_DELAY_MS);
        return true;
    }

    private void cancelPending() {
        pending = false;
        callback = null;
        handler.removeCallbacks(scanRunnable);
    }

    private void finish(int clickCount) {
        if (!pending) {
            return;
        }
        pending = false;
        handler.removeCallbacks(scanRunnable);
        Callback finishedCallback = callback;
        callback = null;
        Log.i(TAG, "Shutdown UI attempt finished: clicks=" + clickCount);
        if (finishedCallback != null) {
            finishedCallback.onAttemptFinished(clickCount);
        }
    }

    private void scan() {
        if (!pending) {
            return;
        }
        long elapsed = SystemClock.uptimeMillis() - startedAt;
        if (clicks >= MAX_CLICKS || elapsed >= MAX_ATTEMPT_MS) {
            Log.w(TAG, "Shutdown UI attempt ended without power-off: clicks=" + clicks + " elapsed=" + elapsed);
            finish(clicks);
            return;
        }

        AccessibilityNodeInfo target = findPowerOffNode(clicks > 0, elapsed);
        if (target != null) {
            CharSequence label = describe(target);
            AccessibilityNodeInfo clickable = findClickable(target);
            boolean acted = clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            if (acted) {
                clicks++;
                Log.i(TAG, "Clicked system power control: label=" + label + " click=" + clicks);
                // A first click can either power off directly or open another confirmation dialog.
                handler.postDelayed(scanRunnable, clicks == 1 ? 1000 : 700);
            } else {
                Log.w(TAG, "Found power control but ACTION_CLICK failed: label=" + label);
                handler.postDelayed(scanRunnable, SCAN_INTERVAL_MS);
            }
            return;
        }
        handler.postDelayed(scanRunnable, SCAN_INTERVAL_MS);
    }

    private AccessibilityNodeInfo findPowerOffNode(boolean confirmationAllowed, long elapsed) {
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo window : windows) {
                    if (window == null) {
                        continue;
                    }
                    AccessibilityNodeInfo root = window.getRoot();
                    if (isTrustedWindow(root)) {
                        AccessibilityNodeInfo found = searchTree(root, confirmationAllowed, elapsed);
                        if (found != null) {
                            return found;
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to enumerate accessibility windows", e);
        }
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (isTrustedWindow(active)) {
            return searchTree(active, confirmationAllowed, elapsed);
        }
        return null;
    }

    private static boolean isTrustedWindow(AccessibilityNodeInfo root) {
        if (root == null) {
            return false;
        }
        CharSequence pkg = root.getPackageName();
        if (pkg == null) {
            return false;
        }
        String name = pkg.toString();
        return "android".equals(name) || name.contains("systemui");
    }

    private AccessibilityNodeInfo searchTree(AccessibilityNodeInfo root, boolean confirmationAllowed, long elapsed) {
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        while (!queue.isEmpty() && visited < MAX_NODES) {
            AccessibilityNodeInfo node = queue.removeFirst();
            visited++;
            String normalized = normalize(labelOf(node));
            boolean dumpThisScan = BuildConfig.DEBUG && !normalized.isEmpty()
                    && (elapsed / 1200 != lastDumpBucket);
            if (normalized.length() > 0) {
                if (POWER_OFF_LABELS.contains(normalized)
                        || (confirmationAllowed && CONFIRM_LABELS.contains(normalized))) {
                    Log.d(TAG, "Matched system control: " + normalized + " viewId=" + node.getViewIdResourceName());
                    return node;
                }
                if (dumpThisScan) {
                    Log.d(TAG, "SystemUI node: text=" + printable(node.getText())
                            + " desc=" + printable(node.getContentDescription())
                            + " id=" + node.getViewIdResourceName()
                            + " clickable=" + node.isClickable());
                }
            }
            int count = node.getChildCount();
            for (int i = 0; i < count; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    queue.addLast(child);
                }
            }
            if (dumpThisScan) {
                lastDumpBucket = elapsed / 1200;
            }
        }
        return null;
    }

    private static String labelOf(AccessibilityNodeInfo node) {
        CharSequence text = node.getText();
        if (text != null && text.length() > 0) {
            return text.toString();
        }
        CharSequence desc = node.getContentDescription();
        return desc == null ? "" : desc.toString();
    }

    private static CharSequence describe(AccessibilityNodeInfo node) {
        String label = labelOf(node);
        return label.isEmpty() ? "(unnamed control)" : label;
    }

    private static String printable(CharSequence value) {
        if (value == null) {
            return "";
        }
        return value.toString().replace('\n', ' ');
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT)
                .replace("\u00A0", "")
                .replace("\u200B", "")
                .replaceAll("\\s+", "")
                .trim();
    }

    /** The visible label is often a non-clickable TextView inside a clickable button container. */
    private static AccessibilityNodeInfo findClickable(AccessibilityNodeInfo target) {
        AccessibilityNodeInfo node = target;
        for (int depth = 0; depth < 8 && node != null; depth++) {
            if (node.isClickable() && node.isEnabled()) {
                Rect bounds = new Rect();
                node.getBoundsInScreen(bounds);
                if (!bounds.isEmpty()) {
                    return node;
                }
            }
            AccessibilityNodeInfo parent = node.getParent();
            if (parent == null) {
                break;
            }
            node = parent;
        }
        return null;
    }
}
