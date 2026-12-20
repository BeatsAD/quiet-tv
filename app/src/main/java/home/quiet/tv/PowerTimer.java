package home.quiet.tv;

import android.content.SharedPreferences;
import java.util.Calendar;
import java.util.Locale;

/** Wake is independent from the countdown and daily sleep plans. */
final class PowerTimer {
    final long once, armed, wakeAt, revision;
    final int delay, daily, wake;
    final boolean onceShutdown, dailyShutdown;
    final String result;

    PowerTimer(SharedPreferences p) {
        once = p.getLong("once", 0);
        armed = p.getLong("armed", 0);
        wakeAt = p.getLong("wakeAt", 0);
        wake = p.getInt("wake", -1);
        revision = p.getLong("revision", 0);
        long remaining = once - System.currentTimeMillis();
        delay = once == 0 ? 30 : p.getInt("delay", remaining > 1800000 ? 60 : remaining > 900000 ? 30 : 15);
        daily = p.getInt("daily", -1);
        onceShutdown = once > 0 && p.getBoolean("onceShutdown", false);
        dailyShutdown = daily >= 0 && p.getBoolean("dailyShutdown", false);
        result = p.getString("result", "");
    }

    boolean isDaily() { return armed != 0 && armed != once; }
    boolean wakeFirst() { return wakeAt > 0 && (armed == 0 || wakeAt < armed); }
    boolean wakeDueLast(long now) { return wakeAt > 0 && wakeAt <= now && (armed > now || wakeAt >= armed); }
    int wakeMinutes() { return wake < 0 ? 7 * 60 : wake; }
    boolean shutdown() { return isDaily() ? dailyShutdown : onceShutdown; }
    boolean enabled(boolean repeating) { return repeating ? daily >= 0 : once > 0; }
    int minutes(boolean repeating) { return repeating ? (daily < 0 ? 23 * 60 : daily) : delay; }
    boolean action(boolean repeating) { return repeating ? dailyShutdown : onceShutdown; }
    long deadline(int minutes, long now) {
        return once > 0 && minutes == delay ? once : now + minutes * 60000L;
    }

    static boolean valid(boolean repeating, int minutes) {
        // Cancellation is encoded as -1 for daily plans and 0 for countdowns.
        return minutes >= (repeating ? -1 : 0) && minutes < 24 * 60;
    }

    static String clock(int minutes) {
        return String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60);
    }
    static String when(long at, boolean zh) {
        Calendar time = Calendar.getInstance(), today = Calendar.getInstance();
        time.setTimeInMillis(at);
        int hour = time.get(Calendar.HOUR_OF_DAY);
        String day = today.get(Calendar.YEAR) != time.get(Calendar.YEAR) ||
                today.get(Calendar.DAY_OF_YEAR) != time.get(Calendar.DAY_OF_YEAR)
                ? (zh ? "明天" : "Tomorrow") : (zh ? (hour >= 18 ? "今晚" : "今天") : "Today");
        return day + " " + clock(hour * 60 + time.get(Calendar.MINUTE));
    }
    static String label(boolean shutdown, boolean zh) {
        return shutdown ? (zh ? "关机" : "Shut down") : (zh ? "待机" : "Standby");
    }
    String summary(boolean zh) {
        if (wakeFirst()) return when(wakeAt, zh) + (zh ? "  唤醒" : "  Wake");
        if (armed == 0) return zh ? "未开启" : "Off";
        return when(armed, zh) + "  " + label(shutdown(), zh);
    }

    static long next(Calendar now, long once, int daily, long skipped) {
        if (once <= now.getTimeInMillis()) once = 0;
        if (daily < 0) return once;
        long next = PhonePowerReceiver.nextDaily(now, daily);
        if (next == skipped) {
            Calendar after = (Calendar)now.clone();
            after.setTimeInMillis(next);
            next = PhonePowerReceiver.nextDaily(after, daily);
        }
        if (once / 60000L == next / 60000L) return once;
        return once == 0 ? next : Math.min(once, next);
    }
}
