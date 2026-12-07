package app.space;

import android.os.SystemClock;

/** Privacy Mode unlock window: 5 minutes after a correct PIN, kept in memory only. */
final class Gate {
    private static final long WINDOW = 5 * 60 * 1000L;
    private static long until;

    private Gate() {}

    static void unlock() { until = SystemClock.elapsedRealtime() + WINDOW; }
    static boolean isUnlocked() { return SystemClock.elapsedRealtime() < until; }
}
