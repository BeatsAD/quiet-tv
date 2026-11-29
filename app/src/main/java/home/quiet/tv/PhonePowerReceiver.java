package home.quiet.tv;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;
import java.io.IOException;
import java.util.Calendar;
import java.util.concurrent.*;
import org.json.JSONException;
import org.json.JSONObject;

/** A user-scoped alarm is claimed once before sending a local standby request. */
public final class PhonePowerReceiver extends BroadcastReceiver {
    private static final String FIRE = "home.quiet.tv.SCHEDULED_SLEEP";
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("phone-sleep", 0); }
    private static boolean available() {
        ManagementAdb manager = ManagementAdb.existing();
        return manager != null && !manager.paused() && manager.adb.connected();
    }
    static JSONObject state(Context c) throws JSONException {
        SharedPreferences p = prefs(c);
        return new JSONObject().put("timerAvailable", available()).put("clipboardAvailable", true)
            .put("sleepAt", p.getLong("once", 0)).put("dailySleepMinute", p.getInt("daily", -1))
            .put("lastSleepResult", p.getString("result", ""));
    }
    static JSONObject command(Context c, String field, Object value, PhoneSettingsServer.Active active) throws IOException {
        if (!active.valid()) throw new PhoneSettingsServer.Ended();
        try {
            String message;
            if ("clipboard".equals(field)) {
                if (!(value instanceof String) || ((String)value).isEmpty() || ((String)value).length() > 200) throw new PhoneSettingsServer.BadInput();
                ((ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("QuietTV", (String)value));
                message = "已写入电视剪贴板";
            } else if ("sleepMinutes".equals(field) || "dailySleepMinute".equals(field)) {
                if (!(value instanceof Integer)) throw new PhoneSettingsServer.BadInput();
                int n = (Integer)value;
                if ("sleepMinutes".equals(field) ? n != 0 && n != 15 && n != 30 && n != 60 : n < -1 || n > 1439)
                    throw new PhoneSettingsServer.BadInput();
                boolean cancel = "sleepMinutes".equals(field) ? n == 0 : n == -1;
                if (!cancel && !available()) throw new PhoneSettingsServer.Rejected("请先在电视上连接本机 ADB");
                synchronized (PhonePowerReceiver.class) {
                    SharedPreferences settings = prefs(c);
                    SharedPreferences.Editor edit = settings.edit().putString("result", "")
                        .putLong("revision", settings.getLong("revision", 0) + 1);
                    if ("sleepMinutes".equals(field)) edit.putLong("once", n == 0 ? 0 : System.currentTimeMillis() + n * 60000L);
                    else edit.putInt("daily", n);
                    if (!edit.commit()) throw new IOException("定时未保存");
                    schedule(c);
                }
                message = cancel ? "定时已取消" : "定时已保存到电视";
            } else {
                if (!Boolean.TRUE.equals(value) || !("standby".equals(field) || "restart".equals(field))) throw new PhoneSettingsServer.BadInput();
                if (!available()) throw new PhoneSettingsServer.Rejected("请先在电视上连接本机 ADB");
                ManagementAdb manager = ManagementAdb.existing();
                Future<?> task = manager.worker.submit(() -> {
                    manager.adb.validateUser();
                    if (!active.valid() || manager.paused()) throw new PhoneSettingsServer.Ended();
                    if ("standby".equals(field)) standby(c, manager.adb); else manager.adb.shell("reboot");
                    return null;
                });
                try { task.get(8, TimeUnit.SECONDS); }
                catch (Exception failure) { task.cancel(true); throw new IOException("电源结果待核对，请观察电视"); }
                message = "已发送电源指令";
            }
            return new JSONObject().put("message", message);
        } catch (JSONException error) { throw new IOException(error); }
    }
    private static void standby(Context c, AdbController adb) throws Exception {
        PowerManager pm = (PowerManager)c.getSystemService(Context.POWER_SERVICE);
        boolean on = Build.VERSION.SDK_INT >= 20 ? pm.isInteractive() : pm.isScreenOn();
        if (on) adb.shell(Build.VERSION.SDK_INT >= 20 ? "input keyevent 223" : "input keyevent 26");
    }
    private static PendingIntent alarm(Context c, long at) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        Intent intent = new Intent(c, PhonePowerReceiver.class).setAction(FIRE);
        intent.setData(android.net.Uri.parse("quiettv-sleep://alarm/" + at));
        return PendingIntent.getBroadcast(c, 0, intent, flags);
    }
    static long nextDaily(Calendar now, int minute) {
        Calendar next = (Calendar)now.clone();
        next.set(Calendar.HOUR_OF_DAY, minute / 60);
        next.set(Calendar.MINUTE, minute % 60);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (!next.after(now)) next.add(Calendar.DATE, 1);
        return next.getTimeInMillis();
    }
    private static synchronized void schedule(Context c) {
        SharedPreferences p = prefs(c);
        AlarmManager alarms = (AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        long previous = p.getLong("armed", 0), once = p.getLong("once", 0);
        if (previous > 0) alarms.cancel(alarm(c, previous));
        Calendar now = Calendar.getInstance();
        if (once > 0 && once <= now.getTimeInMillis()) { once = 0; p.edit().remove("once").apply(); }
        long at = once;
        int minute = p.getInt("daily", -1);
        if (minute >= 0) {
            long daily = nextDaily(now, minute);
            at = once == 0 ? daily : Math.min(once, daily);
        }
        p.edit().putLong("armed", at).commit();
        if (at == 0) return;
        PendingIntent alarm = alarm(c, at);
        if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm);
        else if (Build.VERSION.SDK_INT >= 23) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm);
        else if (Build.VERSION.SDK_INT >= 19) alarms.setExact(AlarmManager.RTC_WAKEUP, at, alarm);
        else alarms.set(AlarmManager.RTC_WAKEUP, at, alarm);
    }
    @Override public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        if (!FIRE.equals(intent.getAction())) { schedule(c); return; }
        final long revision;
        synchronized (PhonePowerReceiver.class) {
            long armed = prefs(c).getLong("armed", 0);
            if (armed == 0 || intent.getData() == null || !String.valueOf(armed).equals(intent.getData().getLastPathSegment())) return;
            if (System.currentTimeMillis() < armed) { schedule(c); return; }
            revision = prefs(c).getLong("revision", 0);
            boolean late = System.currentTimeMillis() - armed > TimeUnit.MINUTES.toMillis(15);
            if (!prefs(c).edit().putLong("armed", 0).putString("result", late ? "定时已过期" : "本次定时结果待核对").commit()) return;
            schedule(c);
            if (late) return;
        }
        PendingResult pending = goAsync();
        new Thread(() -> {
            String result = "本机 ADB 不可用，本次定时未完成";
            AdbController adb = new AdbController(c, ignored -> {});
            ScheduledExecutorService deadline = Executors.newSingleThreadScheduledExecutor();
            try {
                deadline.schedule(adb::close, 7, TimeUnit.SECONDS);
                SharedPreferences management = c.getSharedPreferences("adb", 0);
                if (!management.getBoolean("managementPaused", false)) {
                    adb.connect(management.getInt("port", 5555), adb.prepare(), false);
                    adb.validateUser();
                    synchronized (PhonePowerReceiver.class) {
                        if (management.getBoolean("managementPaused", false) || prefs(c).getLong("revision", 0) != revision) return;
                        result = "待机指令结果待核对";
                        standby(c, adb);
                        result = "已执行定时待机";
                    }
                }
            } catch (Exception ignored) { /* Preserve the last confirmed stage. */ }
            finally {
                adb.close();
                deadline.shutdownNow();
                synchronized (PhonePowerReceiver.class) {
                    if (prefs(c).getLong("revision", 0) == revision) prefs(c).edit().putString("result", result).apply();
                }
                pending.finish();
            }
        }, "quiet-scheduled-sleep").start();
    }
}
