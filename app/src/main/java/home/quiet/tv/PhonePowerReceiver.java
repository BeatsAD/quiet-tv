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

/** User-scoped sleep and wake alarms shared by the TV and phone editors. */
public final class PhonePowerReceiver extends BroadcastReceiver {
    private static final String FIRE = "home.quiet.tv.SCHEDULED_SLEEP";
    private static final String WAKE = "home.quiet.tv.SCHEDULED_WAKE";
    private static final String SHUTDOWN_CONFIRMED = "系统已开始定时关机";
    private static final String SHUTDOWN_REQUESTED = "已请求定时关机";
    private static final String SHUTDOWN_REJECTED = "关机未完成，请检查系统权限";
    private static long shutdownRevision = -1, shutdownDeadline;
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
    static String wakeProblem(boolean zh) {
        if (Build.VERSION.SDK_INT < 20) return zh ? "此系统不支持独立唤醒键" : "This Android version lacks a wake-only key.";
        if (!available()) return zh ? "待机唤醒需连接本机 ADB" : "Wake requires local ADB.";
        return "";
    }
    static String shutdownProblem(boolean zh) {
        if (!available()) return zh ? "关机需连接本机 ADB" : "Shutdown requires local ADB.";
        Boolean supported = shutdownAvailable();
        if (supported == null) return zh ? "正在检查关机支持情况" : "Checking shutdown support";
        if (!supported) return zh ? "当前电视无法确认支持彻底关机" : "Shutdown support could not be verified.";
        return "";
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

    // The OS can kill the launcher before the local shell returns. Persist the request
    // first, and confirm it only if Android starts shutdown during this dispatch.
    static synchronized boolean beginShutdown(Context c, long revision) {
        SharedPreferences p = prefs(c);
        if (p.getLong("revision", 0) != revision ||
                !p.edit().putString("result", SHUTDOWN_REQUESTED).commit()) return false;
        shutdownRevision = revision;
        shutdownDeadline = android.os.SystemClock.elapsedRealtime() + 15000;
        return true;
    }
    static synchronized void systemShuttingDown(Context c) {
        if (shutdownRevision < 0 || android.os.SystemClock.elapsedRealtime() > shutdownDeadline) return;
        SharedPreferences p = prefs(c);
        if (p.getLong("revision", 0) == shutdownRevision)
            p.edit().putString("result", SHUTDOWN_CONFIRMED).commit();
        shutdownRevision = -1;
    }
    static synchronized void finishTimer(Context c, long revision, String result) {
        SharedPreferences p = prefs(c);
        if (p.getLong("revision", 0) != revision || SHUTDOWN_CONFIRMED.equals(p.getString("result", ""))) return;
        if (revision == shutdownRevision && SHUTDOWN_REJECTED.equals(result)) shutdownRevision = -1;
        p.edit().putString("result", result).apply();
    }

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
            .put("shutdownProblem", shutdownProblem(true)).put("wakeProblem", wakeProblem(true))
            .put("dailyWakeMinute", timer.wake).put("nextWake", timer.wakeFirst())
            .put("sleepAt", timer.once).put("dailySleepMinute", timer.daily).put("sleepMinutes", timer.delay)
            .put("onceShutdown", timer.onceShutdown).put("dailyShutdown", timer.dailyShutdown)
            .put("timerRevision", timer.revision).put("timerLabel", timer.summary(true))
            .put("exactTimer", exact(c)).put("nextDaily", timer.isDaily()).put("lastSleepResult", timer.result);
    }

    static boolean timerField(String field) {
        return "timer".equals(field) || "wakeTimer".equals(field) || "sleepMinutes".equals(field) || "dailySleepMinute".equals(field);
    }
    static synchronized String saveWake(Context c, int minutes, long expected) throws IOException {
        if (!PowerTimer.valid(true, minutes) || expected < 0) throw new PhoneSettingsServer.BadInput();
        PowerTimer current = read(c);
        if (current.revision != expected) throw new PhoneSettingsServer.Rejected("定时已变化，请重新打开设置");
        if (minutes >= 0) {
            String problem = wakeProblem(true);
            if (!problem.isEmpty()) throw new PhoneSettingsServer.Rejected(problem);
            requireDifferentTimes(minutes, current.daily, current.once);
        }
        if (!prefs(c).edit().putInt("wake", minutes).putString("result", "")
                .putLong("revision", current.revision + 1).commit()) throw new IOException("定时未保存");
        schedule(c);
        return minutes < 0 ? "已取消每日唤醒" : "每日唤醒已保存到电视";
    }
    static void requireDifferentTimes(int wake, int daily, long once) throws IOException {
        if (wake < 0) return;
        Calendar at = Calendar.getInstance();
        at.setTimeInMillis(once);
        if (wake == daily || once > 0 && wake == at.get(Calendar.HOUR_OF_DAY) * 60 + at.get(Calendar.MINUTE))
            throw new PhoneSettingsServer.Rejected("唤醒时间不能与待机或关机时间相同");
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
            if (!cancel) requireDifferentTimes(current.wake, minutes, 0);
            edit.putInt("daily", minutes).putBoolean("dailyShutdown", !cancel && shutdown).remove("skipDaily");
        } else {
            long now = System.currentTimeMillis();
            // Editing only the action keeps the original deadline. Old phone clients start a new timer.
            long at = expected < 0 ? now + minutes * 60000L : current.deadline(minutes, now);
            if (!cancel && at <= now) throw new PhoneSettingsServer.Rejected("定时已到期，请重新设置");
            if (!cancel) requireDifferentTimes(current.wake, -1, at);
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
            } else if ("wakeTimer".equals(field)) {
                if (!(value instanceof JSONObject)) throw new PhoneSettingsServer.BadInput();
                JSONObject plan = (JSONObject)value;
                if (!(plan.opt("minutes") instanceof Integer) || !(plan.opt("revision") instanceof Integer))
                    throw new PhoneSettingsServer.BadInput();
                message = saveWake(c, plan.getInt("minutes"), plan.getInt("revision"));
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
                boolean shutdown = "shutdown".equals(field);
                if (!Boolean.TRUE.equals(value) || !("standby".equals(field) || "restart".equals(field) || shutdown)) throw new PhoneSettingsServer.BadInput();
                if (!available()) throw new PhoneSettingsServer.Rejected("请先在电视上连接本机 ADB");
                ManagementAdb manager = ManagementAdb.existing();
                if (shutdown && !Boolean.TRUE.equals(shutdownAvailable())) throw new PhoneSettingsServer.Rejected("当前电视无法确认支持彻底关机");
                Future<?> task = manager.worker.submit(() -> {
                    manager.adb.validateUser();
                    if (!active.valid() || manager.paused() || Thread.currentThread().isInterrupted())
                        throw new PhoneSettingsServer.Ended();
                    if (shutdown) {
                        if (!Boolean.TRUE.equals(manager.shutdownAvailable())) throw new PhoneSettingsServer.Rejected("当前电视无法确认支持彻底关机");
                        if (!manager.adb.shell("svc power shutdown").trim().isEmpty()) throw new PhoneSettingsServer.Rejected("关机未完成，请检查系统权限");
                    } else if ("standby".equals(field)) standby(c, manager.adb);
                    else {
                        checkRestart(c, manager.adb);
                        manager.adb.validateUser();
                        if (!active.valid() || manager.paused() || Thread.currentThread().isInterrupted())
                            throw new PhoneSettingsServer.Ended();
                        manager.adb.shell("reboot");
                    }
                    return null;
                });
                try { task.get(8, TimeUnit.SECONDS); }
                catch (ExecutionException failure) {
                    if (failure.getCause() instanceof PhoneSettingsServer.Rejected) throw (PhoneSettingsServer.Rejected)failure.getCause();
                    throw new IOException("电源结果待核对，请观察电视");
                }
                catch (Exception failure) { task.cancel(true); throw new IOException("电源结果待核对，请观察电视"); }
                message = shutdown ? "已发送关机指令" : "已发送电源指令";
            }
            return new JSONObject().put("message", message);
        } catch (JSONException error) { throw new IOException(error); }
    }
    private static void checkRestart(Context c, AdbController adb) throws Exception {
        try {
            c.getPackageManager().getApplicationInfo(HomeTakeoverPlan.SETUP, HomeController.METADATA);
        } catch (android.content.pm.PackageManager.NameNotFoundException absent) {
            return;
        }
        if (HomeController.googleRecovery(new HomeController(c).inspect().resolved)
                || HomeController.googleRecovery(AdbHomeGuardPolicy.focused(adb.shell(DesktopLock.FOCUS), adb.user)))
            throw new PhoneSettingsServer.Rejected(HomeController.RECOVERY_WARNING);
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
    private static PendingIntent alarm(Context c, long at, boolean wake) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        Intent intent = new Intent(c, PhonePowerReceiver.class).setAction(wake ? WAKE : FIRE);
        intent.setData(android.net.Uri.parse("quiettv-sleep://alarm/" + at));
        return PendingIntent.getBroadcast(c, 0, intent, flags);
    }
    // Foreground delivery avoids inexact idle alarm delays. Both paths claim the same timestamp once.
    static void deliver(Context c, long at) {
        try { alarm(c, at, false).send(); } catch (PendingIntent.CanceledException ignored) { /* The system alarm remains. */ }
    }
    static long nextDaily(Calendar now, int minute) {
        Calendar next = (Calendar)now.clone();
        next.set(Calendar.HOUR_OF_DAY, minute / 60);
        next.set(Calendar.MINUTE, minute % 60);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (!next.after(now)) {
            next.add(Calendar.DATE, 1);
            // A missing hour today must not shift tomorrow's local alarm.
            if (next.get(Calendar.HOUR_OF_DAY) * 60 + next.get(Calendar.MINUTE) != minute) {
                next.set(Calendar.HOUR_OF_DAY, minute / 60);
                next.set(Calendar.MINUTE, minute % 60);
            }
        }
        return next.getTimeInMillis();
    }
    private static synchronized void schedule(Context c) {
        schedule(c, Calendar.getInstance(), null);
    }
    private static boolean schedule(Context c, Calendar now, SharedPreferences.Editor claim) {
        SharedPreferences p = prefs(c);
        AlarmManager alarms = (AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        SharedPreferences.Editor edit = claim == null ? p.edit() : claim;
        long once = p.getLong("once", 0);
        if (once > 0 && once <= now.getTimeInMillis()) { once = 0; edit.remove("once"); }
        long at = PowerTimer.next(now, once, p.getInt("daily", -1), p.getLong("skipDaily", 0));
        int wake = p.getInt("wake", -1);
        long wakeAt = wake < 0 ? 0 : nextDaily(now, wake);
        long previous = p.getLong("armed", 0), previousWake = p.getLong("wakeAt", 0);
        if (previous != at) edit.putLong("armed", at);
        if (previousWake != wakeAt) edit.putLong("wakeAt", wakeAt);
        if (claim == null) edit.apply();
        else if (!edit.commit()) return false;
        scheduleAlarm(c, alarms, previous, false, at);
        scheduleAlarm(c, alarms, previousWake, true, wakeAt);
        return true;
    }
    private static void scheduleAlarm(Context c, AlarmManager alarms, long previous, boolean wake, long at) {
        if (previous > 0) alarms.cancel(alarm(c, previous, wake));
        if (at == 0) return;
        PendingIntent alarm = alarm(c, at, wake);
        if (Build.VERSION.SDK_INT >= 31 && !exact(c)) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm);
        else if (Build.VERSION.SDK_INT >= 23) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm);
        else if (Build.VERSION.SDK_INT >= 19) alarms.setExact(AlarmManager.RTC_WAKEUP, at, alarm);
        else alarms.set(AlarmManager.RTC_WAKEUP, at, alarm);
    }
    static synchronized PowerTimer claim(Context c, boolean wakeAlarm, String stamp, Calendar now) {
        PowerTimer timer = read(c);
        long expected = wakeAlarm ? timer.wakeAt : timer.armed;
        if (expected == 0 || !String.valueOf(expected).equals(stamp)) return null;
        long time = now.getTimeInMillis();
        if (time < expected) { schedule(c, now, null); return null; }
        // Android may batch delayed alarms in either order. Apply only the latest due action,
        // advancing both timestamps together so the other broadcast cannot undo it.
        long due = timer.wakeDueLast(time) ? timer.wakeAt : timer.armed;
        boolean late = time - due > TimeUnit.MINUTES.toMillis(15);
        SharedPreferences.Editor edit = prefs(c).edit().putLong("revision", timer.revision + 1)
                .putString("result", late ? "定时已过期" : "本次定时结果待核对");
        return schedule(c, now, edit) && !late ? timer : null;
    }
    @Override public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        boolean wakeAlarm = WAKE.equals(intent.getAction());
        if (!wakeAlarm && !FIRE.equals(intent.getAction())) { schedule(c); return; }
        if (intent.getData() == null) return;
        Calendar now = Calendar.getInstance();
        PowerTimer timer = claim(c, wakeAlarm, intent.getData().getLastPathSegment(), now);
        if (timer == null) return;
        final boolean wake = timer.wakeDueLast(now.getTimeInMillis());
        final boolean shutdown = !wake && timer.shutdown();
        final long revision = timer.revision + 1;
        // RTC_WAKEUP keeps the CPU awake only during onReceive. Bound the local connection attempt.
        PowerManager.WakeLock cpu = wake ? ((PowerManager)c.getSystemService(Context.POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "QuietTV:scheduled-wake") : null;
        if (cpu != null) { cpu.setReferenceCounted(false); cpu.acquire(9000); }
        PendingResult pending = goAsync();
        new Thread(() -> {
            String result = !wake && !shutdown && HomeGuardService.supportsStandby()
                    ? "待机未完成，请检查无障碍服务或本机 ADB" : "本机 ADB 不可用，本次定时未完成";
            AdbController adb = null;
            ScheduledExecutorService deadline = null;
            try {
                if (prefs(c).getLong("revision", 0) != revision) return;
                if (wake && interactive(c)) { result = "电视已处于唤醒状态"; return; }
                if (!wake && !shutdown && standbyWithGuard(c)) {
                    result = "电视已息屏";
                    return;
                }
                adb = new AdbController(c, ignored -> {});
                deadline = home.quiet.tv.core.QuietExecutors.scheduled("quiet-phone-power-receiver-sched");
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
                    if (wake) {
                        if (Build.VERSION.SDK_INT < 20) { result = "此系统不支持独立唤醒键"; return; }
                        result = "唤醒指令结果待核对";
                        if (!interactive(c)) adb.shell("input keyevent 224");
                        result = interactive(c) ? "电视已唤醒" : "未确认唤醒，请检查电视是否支持待机唤醒";
                    } else if (shutdown) {
                        result = "定时已变化或保存失败，未执行关机";
                        if (!beginShutdown(c, revision)) return;
                        result = SHUTDOWN_REQUESTED;
                        String output = adb.shell("svc power shutdown");
                        result = output.trim().isEmpty() ? "已发送关机指令" : SHUTDOWN_REJECTED;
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
                if (cpu != null && cpu.isHeld()) cpu.release();
                finishTimer(c, revision, result);
                pending.finish();
            }
        }, "quiet-scheduled-sleep").start();
    }
}
