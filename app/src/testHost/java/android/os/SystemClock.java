package android.os;

public final class SystemClock {
    private static long now = 1000L;
    public static long uptimeMillis() { return now; }
    public static void advance(long millis) { now += millis; }
}
