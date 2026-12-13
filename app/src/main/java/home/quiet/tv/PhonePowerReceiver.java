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

/** One user-scoped alarm shared by the TV and phone timer editors. */
public final class PhonePowerReceiver extends BroadcastReceiver {
    private static final String FIRE = "home.quiet.tv.SCHEDULED_SLEEP";
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("phone-sleep", 0); }
    static boolean available() {
        ManagementAdb manager = ManagementAdb.existing();
        return manager != null && !manager.paused() && manager.adb.connected();
    }
    static boolean guardStandbyAvailable() {
        return HomeGuardService.supportsStandby() && HomeGuardService.connected();
    }
    static String standbyRequirement(boolean zh) {
        if (!HomeGuardService.supportsStandby()) return zh ? "请先在电视上连接本机 ADB" : "Connect local ADB on the TV first";
        return zh ? "请开启桌面守护无障碍服务或连接本机 ADB" : "Enable Home Guard accessibility or connect local ADB";
    }
    static Boolean shutdownAvailable() {
        return available() ? ManagementAdb.existing().shutdownAvailable() : Boolean.FALSE;
    }
    static boolean supportsShutdown(AdbController adb) {
        try {
            return hasShutdownCommand(adb.shell("svc help power 2>&1 || true"));
        } catch (Exception unavailable) { return false; }
    }
    static boolean hasShutdownCommand(String help) {
        for (String line : help.split("\n")) if ("svc power shutdown".equals(line.trim())) return true;
        return false;
    }
    static synchronized PowerTimer read(Context c) { return new PowerTimer(prefs(c)); }

    static boolean exact(Context c) {
        return Build.VERSION.SDK_INT < 31 || ((AlarmManager)c.getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms();
    }
    static JSONObject state(Context c) throws JSONException {
        PowerTimer timer = read(c);
        Boolean shutdown = shutdownAvailable();
        boolean adb = available();
        return new JSONObject().put("adbAvailable", adb).put("timerAvailable", adb || guardStandbyAvailable())
            .put("standbyRequirement", standbyRequirement(true)).put("clipboardAvailable", true)
            .put("shutdownAvailable", Boolean.TRUE.equals(shutdown)).put("checkingShutdown", shutdown == null)
            .put("sleepAt", timer.once).put("dailySleepMinute", timer.daily).put("sleepMinutes", timer.delay)
            .put("onceShutdown", timer.onceShutdown).put("dailyShutdown", timer.dailyShutdown)
            .put("timerRevision", timer.revision).put("timerLabel", timer.summary(true))
            .put("exactTimer", exact(c)).put("nextDaily", timer.isDaily()).put("lastSleepResult", timer.result);
    }

    static boolean timerField(String field) {
        return "timer".equals(field) || "sleepMinutes".equals(field) || "dailySleepMinute".equals(field);
    }
    static synchronized String save(Context c, boolean daily, int minutes, boolean shutdown, long expected) throws IOException {
        if (!PowerTimer.valid(daily, minutes)) throw new PhoneSettingsServer.BadInput();
        PowerTimer current = read(c);
        if (expected >= 0 && current.revision != expected) throw new PhoneSettingsServer.Rejected("定时已变化，请重新打开设置");
        boolean cancel = minutes == (daily ? -1 : 0);
        if (!cancel && !available() && (shutdown || !guardStandbyAvailable()))
            throw new PhoneSettingsServer.Rejected(shutdown ? "关机需连接本机 ADB" : standbyRequirement(true));
        if (!cancel && shutdown && !Boolean.TRUE.equals(shutdownAvailable()))
            throw new PhoneSettingsServer.Rejected("当前电视无法确认支持彻底关机");
        SharedPreferences.Editor edit = prefs(c).edit().putString("result", "").putLong("revision", current.revision + 1);
        if (daily) {
            edit.putInt("daily", minutes).putBoolean("dailyShutdown", !cancel && shutdown).remove("skipDaily");
        } else {
            long now = System.currentTimeMillis();
            // Editing only the action keeps the original deadline. Old phone clients start a new timer.
            long at = expected < 0 ? now + minutes * 60000L : current.deadline(minutes, now);
            if (!cancel && at <= now) throw new PhoneSettingsServer.Rejected("定时已到期，请重新设置");
            edit.putLong("once", cancel ? 0 : at).putInt("delay", minutes).putBoolean("onceShutdown", !cancel && shutdown);
        }
        if (!edit.commit()) throw new IOException("定时未保存");
        schedule(c);
        return cancel ? "定时已取消" : "定时已保存到电视";
    }

    static synchronized boolean skip(Context c, PowerTimer shown) {
        PowerTimer current = read(c);
        if (current.armed == 0 || current.armed != shown.armed || current.revision != shown.revision) return false;
        SharedPreferences.Editor edit = prefs(c).edit().putLong("revision", current.revision + 1).putString("result", "");
        if (!current.isDaily()) edit.remove("once");
        // A one-off timer at the same minute takes precedence over the daily plan.
        edit.putLong("skipDaily", current.armed / 60000L * 60000L);
        if (!edit.commit()) return false;
        schedule(c);
        return true;
    }
    static JSONObject command(Context c, String field, Object value, PhoneSettingsServer.Active active) throws IOException {
        if (!active.valid()) throw new PhoneSettingsServer.Ended();
        try {
            String message;
            if ("clipboard".equals(field)) {
                if (!(value instanceof String) || ((String)value).isEmpty() || ((String)value).length() > 200) throw new PhoneSettingsServer.BadInput();
                ((ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("QuietTV", (String)value));
                message = "已写入电视剪贴板";
            } else if ("timer".equals(field)) {
                if (!(value instanceof JSONObject)) throw new PhoneSettingsServer.BadInput();
                JSONObject plan = (JSONObject)value;
                if (!(plan.opt("daily") instanceof Boolean) || !(plan.opt("shutdown") instanceof Boolean)
                        || !(plan.opt("minutes") instanceof Integer) || !(plan.opt("revision") instanceof Integer)
                        || plan.getInt("revision") < 0) throw new PhoneSettingsServer.BadInput();
                message = save(c, plan.getBoolean("daily"), plan.getInt("minutes"), plan.getBoolean("shutdown"), plan.getInt("revision"));
            } else if (timerField(field)) {
                if (!(value instanceof Integer)) throw new PhoneSettingsServer.BadInput();
                message = save(c, "dailySleepMinute".equals(field), (Integer)value, false, -1);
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
    private static boolean interactive(Context c) {
        PowerManager pm = (PowerManager)c.getSystemService(Context.POWER_SERVICE);
        return Build.VERSION.SDK_INT >= 20 ? pm.isInteractive() : pm.isScreenOn();
    }
    private static boolean standbyWithGuard(Context c) throws InterruptedException {
        if (!interactive(c)) return true;
        if (!HomeGuardService.requestStandby()) return false;
        // Some TVs acknowledge a lock request but stay awake. Allow the transition before trying ADB.
        if (interactive(c)) Thread.sleep(800);
        return !interactive(c);
    }
    private static void standby(Context c, AdbController adb) throws Exception {
        if (interactive(c)) adb.shell(Build.VERSION.SDK_INT >= 20 ? "input keyevent 223" : "input keyevent 26");
    }
    private static PendingIntent alarm(Context c, long at) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        Intent intent = new Intent(c, PhonePowerReceiver.class).setAction(FIRE);
        intent.setData(android.net.Uri.parse("quiettv-sleep://alarm/" + at));
        return PendingIntent.getBroadcast(c, 0, intent, flags);
    }
    // Foreground delivery avoids inexact idle alarm delays. Both paths claim the same timestamp once.
    static void deliver(Context c, long at) {
        try { alarm(c, at).send(); } catch (PendingIntent.CanceledException ignored) { /* The system alarm remains. */ }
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
        long at = PowerTimer.next(now, once, p.getInt("daily", -1), p.getLong("skipDaily", 0));
        if (at != previous) p.edit().putLong("armed", at).apply();
        if (at == 0) return;
        PendingIntent alarm = alarm(c, at);
        if (Build.VERSION.SDK_INT >= 31 && !exact(c)) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm);
        else if (Build.VERSION.SDK_INT >= 23) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm);
        else if (Build.VERSION.SDK_INT >= 19) alarms.setExact(AlarmManager.RTC_WAKEUP, at, alarm);
        else alarms.set(AlarmManager.RTC_WAKEUP, at, alarm);
    }
    @Override public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        if (!FIRE.equals(intent.getAction())) { schedule(c); return; }
        final long revision;
        final boolean shutdown;
        synchronized (PhonePowerReceiver.class) {
            long armed = prefs(c).getLong("armed", 0);
            if (armed == 0 || intent.getData() == null || !String.valueOf(armed).equals(intent.getData().getLastPathSegment())) return;
            if (System.currentTimeMillis() < armed) { schedule(c); return; }
            PowerTimer timer = read(c);
            shutdown = timer.shutdown();
            revision = timer.revision + 1;
            boolean late = System.currentTimeMillis() - armed > TimeUnit.MINUTES.toMillis(15);
            if (!prefs(c).edit().putLong("armed", 0).putLong("revision", revision).putString("result", late ? "定时已过期" : "本次定时结果待核对").commit()) return;
            schedule(c);
            if (late) return;
        }
        PendingResult pending = goAsync();
        new Thread(() -> {
            String result = !shutdown && HomeGuardService.supportsStandby()
                    ? "待机未完成，请检查无障碍服务或本机 ADB" : "本机 ADB 不可用，本次定时未完成";
            AdbController adb = null;
            ScheduledExecutorService deadline = null;
            try {
                if (prefs(c).getLong("revision", 0) != revision) return;
                if (!shutdown && standbyWithGuard(c)) {
                    result = "电视已息屏";
                    return;
                }
                adb = new AdbController(c, ignored -> {});
                deadline = Executors.newSingleThreadScheduledExecutor();
                deadline.schedule(adb::close, 7, TimeUnit.SECONDS);
                SharedPreferences management = c.getSharedPreferences("adb", 0);
                if (!management.getBoolean("managementPaused", false)) {
                    adb.connect(management.getInt("port", 5555), adb.prepare(), false);
                    if (shutdown && !supportsShutdown(adb)) {
                        result = "无法确认支持彻底关机，本次未执行";
                        return;
                    }
                    adb.validateUser();
                    if (management.getBoolean("managementPaused", false) || prefs(c).getLong("revision", 0) != revision) return;
                    if (shutdown) {
                        result = "关机指令结果待核对";
                        String output = adb.shell("svc power shutdown");
                        result = output.trim().isEmpty() ? "已发送关机指令" : "关机未完成，请检查系统权限";
                    } else {
                        result = "待机指令结果待核对";
                        standby(c, adb);
                        result = "已执行定时待机";
                    }
                }
            } catch (Exception ignored) { /* Preserve the last confirmed stage. */ }
            finally {
                if (adb != null) adb.close();
                if (deadline != null) deadline.shutdownNow();
                synchronized (PhonePowerReceiver.class) {
                    if (prefs(c).getLong("revision", 0) == revision) prefs(c).edit().putString("result", result).apply();
                }
                pending.finish();
            }
        }, "quiet-scheduled-sleep").start();
    }
}
