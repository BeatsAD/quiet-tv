package home.quiet.tv.core;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide memory pressure dispatcher decoupled from Android framework classes
 * so cache eviction thresholds and listener isolation can be verified in JVM tests.
 */
public final class QuietMemory {
    /** Matches {@code ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW}. */
    public static final int TRIM_RUNNING_LOW = 10;
    /** Matches {@code ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN}. */
    public static final int TRIM_UI_HIDDEN = 20;
    /** Matches {@code ComponentCallbacks2.TRIM_MEMORY_COMPLETE}. */
    public static final int TRIM_COMPLETE = 80;
    /** Sentinel forwarded by {@link #dispatchLowMemory()}. */
    public static final int LOW_MEMORY = -1;

    public interface Trimmable {
        void onTrimMemory(int level);
    }

    private static final CopyOnWriteArrayList<Trimmable> LISTENERS = new CopyOnWriteArrayList<>();

    private QuietMemory() {}

    /** Returns {@code true} when caches should be evicted for the supplied trim level. */
    public static boolean shouldEvictCaches(int level) {
        return level < 0 || level >= TRIM_RUNNING_LOW;
    }

    public static void register(Trimmable listener) {
        if (listener == null) return;
        LISTENERS.addIfAbsent(listener);
    }

    public static void unregister(Trimmable listener) {
        if (listener == null) return;
        LISTENERS.remove(listener);
    }

    public static void dispatchLowMemory() {
        dispatchTrim(LOW_MEMORY);
    }

    public static void dispatchTrim(int level) {
        for (Trimmable listener : LISTENERS) {
            try {
                listener.onTrimMemory(level);
            } catch (RuntimeException ignored) {
                // Isolate failing listeners so remaining caches can still reclaim memory.
            }
        }
    }

    /** Clears all registered listeners. Intended for unit tests. */
    public static void resetForTest() {
        LISTENERS.clear();
    }
}
