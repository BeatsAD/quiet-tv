package home.quiet.tv;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import androidx.annotation.RequiresApi;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Detects OEM force-stop that kills the guard process and revokes accessibility. */
final class HomeGuardForceStopDetector {
    static final int REASON_USER_REQUESTED = 10;
    static final String KEY_CONNECTED_PID = "guardConnectedPid";
    static final String KEY_CONNECTED_AT = "guardConnectedAt";
    static final String KEY_FORCE_STOPPED_AT = "guardForceStoppedAt";
    static final String MESSAGE = "系统在切换应用后强行停止了 Quiet TV 并关闭了无障碍，请先在电视管家加入清理白名单，或改用默认桌面方案。";

    static final class ExitRecord {
        final int pid;
        final String processName;
        final int reason;
        final long timestampMs;

        ExitRecord(int pid, String processName, int reason, long timestampMs) {
            this.pid = pid;
            this.processName = processName;
            this.reason = reason;
            this.timestampMs = timestampMs;
        }
    }

    static long matchedForceStopTimestamp(int currentPid, String packageName, int connectedPid, long connectedAt,
                                            boolean serviceEnabled, boolean serviceConnected, List<ExitRecord> exits) {
        if (serviceEnabled || serviceConnected) return 0L;
        if (packageName == null || packageName.isEmpty() || connectedPid <= 0 || connectedAt <= 0L || connectedPid == currentPid) {
            return 0L;
        }
        long latest = 0L;
        if (exits == null) return 0L;
        for (ExitRecord exit : exits) {
            if (exit == null) continue;
            if (exit.pid == connectedPid
                    && packageName.equals(exit.processName)
                    && exit.reason == REASON_USER_REQUESTED
                    && exit.timestampMs >= connectedAt
                    && exit.timestampMs > latest) {
                latest = exit.timestampMs;
            }
        }
        return latest;
    }

    static void recordConnected(HomeGuardState state) {
        if (state == null) return;
        state.preferences.edit()
                .putInt(KEY_CONNECTED_PID, Process.myPid())
                .putLong(KEY_CONNECTED_AT, System.currentTimeMillis())
                .remove(KEY_FORCE_STOPPED_AT)
                .apply();
    }

    static void clear(HomeGuardState state) {
        if (state == null) return;
        state.preferences.edit()
                .remove(KEY_CONNECTED_PID)
                .remove(KEY_CONNECTED_AT)
                .remove(KEY_FORCE_STOPPED_AT)
                .apply();
    }

    static boolean detect(Context context, HomeGuardState state) {
        if (context == null || state == null || !state.enabled()) return false;
        if (state.serviceEnabled() || HomeGuardService.connected()) return false;
        if (state.preferences.getLong(KEY_FORCE_STOPPED_AT, 0L) > 0L) return true;
        if (Build.VERSION.SDK_INT < 30) return false;
        int connectedPid = state.preferences.getInt(KEY_CONNECTED_PID, 0);
        long connectedAt = state.preferences.getLong(KEY_CONNECTED_AT, 0L);
        String packageName = context.getPackageName();
        long exitAt = matchedForceStopTimestamp(
                Process.myPid(), packageName, connectedPid, connectedAt,
                false, false, Api30.exits(context, packageName, connectedPid));
        if (exitAt <= 0L) return false;
        state.preferences.edit().putLong(KEY_FORCE_STOPPED_AT, exitAt).apply();
        DiagnosticLog.info("home_guard.force_stop_detected",
                "pid=" + connectedPid + " connectedAt=" + connectedAt + " exitAt=" + exitAt);
        return true;
    }

    @RequiresApi(30)
    private static final class Api30 {
        static List<ExitRecord> exits(Context context, String packageName, int pid) {
            if (pid <= 0) return Collections.emptyList();
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) return Collections.emptyList();
            List<ApplicationExitInfo> infos;
            try {
                infos = manager.getHistoricalProcessExitReasons(packageName, pid, 5);
            } catch (RuntimeException unavailable) {
                return Collections.emptyList();
            }
            if (infos == null || infos.isEmpty()) return Collections.emptyList();
            List<ExitRecord> records = new ArrayList<>(infos.size());
            for (ApplicationExitInfo info : infos) {
                if (info == null) continue;
                records.add(new ExitRecord(info.getPid(), info.getProcessName(), info.getReason(), info.getTimestamp()));
            }
            return records;
        }
    }

    private HomeGuardForceStopDetector() {}
}
