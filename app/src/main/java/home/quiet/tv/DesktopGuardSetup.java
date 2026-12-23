package home.quiet.tv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Use the current stock HOME or an explicitly recorded target, with a live accessibility binding. */
final class DesktopGuardSetup {
    private static final long SETTINGS_AVAILABILITY_TTL_MS = 15_000L;
    private static final Map<String, CachedAvailability> AVAILABILITY_CACHE = new HashMap<>();

    private static final class CachedAvailability {
        final boolean available;
        final long expiresAtElapsedMs;

        CachedAvailability(boolean available, long expiresAtElapsedMs) {
            this.available = available;
            this.expiresAtElapsedMs = expiresAtElapsedMs;
        }
    }

    private final Context context;

    DesktopGuardSetup(Context context) {
        this.context = context;
    }

    static boolean canSelect(boolean supported, boolean unlocked, boolean ownUsable,
                             boolean helperActive, boolean configured, boolean proxyPausePending,
                             boolean homeKnownOrChooser) {
        return supported && unlocked && ownUsable && !helperActive && !configured
                && !proxyPausePending && homeKnownOrChooser;
    }

    List<HomeGuardState.Candidate> selectableCandidates(HomeGuardState guard, HomeController.State home) {
        boolean configured = guard.preferences.getBoolean("configured", false)
                || LegacyWindowHomeGuard.configured(context)
                || LegacyAdbHomeGuard.configured(context)
                || new DesktopRoutes(context, false).proxySelected();
        if (!canSelect(guard.supported(), HomeGuardState.unlocked(context), home.ownUsable,
                guard.helperActive(), configured, guard.preferences.getBoolean("proxyPausePending", false),
                home.known || DesktopFirstSetup.chooser(home))) return Collections.emptyList();
        return DesktopFirstSetup.candidates(context, guard, home);
    }

    private HomeGuardState.Candidate findCandidate(List<HomeGuardState.Candidate> candidates, String component) {
        if (component == null || component.isEmpty()) return null;
        for (HomeGuardState.Candidate candidate : candidates) {
            if (candidate.component.flattenToString().equals(component)) return candidate;
        }
        return null;
    }

    private HomeGuardState.Candidate resolveTarget(HomeGuardState guard, HomeController.State home,
                                                   List<HomeGuardState.Candidate> candidates, String recorded) {
        if (candidates.isEmpty()) return null;
        String preferred = guard.preferredPrivateHome();
        HomeGuardState.Candidate match = findCandidate(candidates, preferred);
        if (match != null) return match;
        match = findCandidate(candidates, recorded);
        if (match != null) return match;
        if (!home.isOwn(context) && !DesktopFirstSetup.chooser(home)) {
            match = findCandidate(candidates, home.actual);
            if (match != null) return match;
        }
        return candidates.size() == 1 ? candidates.get(0) : null;
    }

    private String labelFor(List<HomeGuardState.Candidate> candidates, String component) {
        HomeGuardState.Candidate match = findCandidate(candidates, component);
        if (match != null) return match.label;
        ComponentName name = ComponentName.unflattenFromString(component);
        if (name != null) {
            try {
                ActivityInfo info = context.getPackageManager().getActivityInfo(name, 0);
                CharSequence label = info.loadLabel(context.getPackageManager());
                if (label != null && label.length() > 0) return label.toString();
            } catch (Exception ignored) {}
        }
        return component;
    }

    JSONObject status(HomeGuardState guard, HomeController.State home) throws Exception {
        return status(guard, home, false);
    }

    JSONObject status(HomeGuardState guard, HomeController.State home, boolean managementConnected) throws Exception {
        List<HomeGuardState.Candidate> candidates = selectableCandidates(guard, home);
        String recorded = new SetupStore(context).originalHome();
        HomeGuardState.Candidate original = resolveTarget(guard, home, candidates, recorded);
        if (original == null) return null;
        String selected = original.component.flattenToString();
        String preferred = guard.preferredPrivateHome();
        boolean replacesRecorded = !recorded.isEmpty() && !selected.equals(recorded);
        JSONArray candidateList = new JSONArray();
        for (HomeGuardState.Candidate candidate : candidates) {
            String component = candidate.component.flattenToString();
            candidateList.put(new JSONObject().put("component", component)
                    .put("label", candidate.label)
                    .put("recommended", !preferred.isEmpty() && preferred.equals(component)));
        }
        boolean notification = HomeGuardRecovery.notificationSupported(context);
        boolean privateHome = !preferred.isEmpty();
        boolean preferGuard = (HomeGuardPolicy.xiaomi(Build.MANUFACTURER, Build.BRAND)
                && "com.mitv.tvhome".equals(original.component.getPackageName())) || privateHome;
        return accessibility(guard).put("original", selected).put("label", original.label)
                .put("replacesRecorded", replacesRecorded)
                .put("recordedLabel", replacesRecorded ? labelFor(candidates, recorded) : "")
                .put("candidates", candidateList)
                .put("accessibilityPrompt", permissionPrompt(context, "accessibility"))
                .put("preferGuard", preferGuard)
                .put("canAutoAuthorize", HomeGuardRecovery.writeAllowed(context) || managementConnected)
                .put("startupHint", managementConnected && TclStartup.vendor(Build.BRAND, Build.MANUFACTURER)
                        ? "同时放行本机支持的自启动和关联启动权限。" : "")
                .put("usageRequired", HomeGuardService.usageRequired(context))
                .put("usageAllowed", HomeGuardService.usageAllowed(context))
                .put("notificationSupported", notification)
                .put("notificationAllowed", notification && HomeGuardRecovery.notificationAllowed(context))
                .put("notificationSettings", notification && settingsAvailable("notification"));
    }

    private JSONObject accessibility(HomeGuardState guard) throws Exception {
        return new JSONObject().put("accessibilityAllowed", guard.serviceEnabled())
                .put("accessibilityBound", HomeGuardService.connected())
                .put("accessibilitySettings", settingsAvailable("accessibility"));
    }

    JSONObject repairStatus(HomeGuardState guard) throws Exception {
        JSONObject status = accessibility(guard);
        boolean retry = status.optBoolean("accessibilityAllowed")
                && (status.optBoolean("accessibilityBound") || HomeGuardRecovery.writeAllowed(context)
                    || HomeGuardUsageService.eligible(context));
        return retry || status.optBoolean("accessibilitySettings") ? status.put("canRetry", retry) : null;
    }

    Intent settings(String permission) {
        if ("accessibility".equals(permission)) {
            Intent direct = available(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            if (direct != null) return direct;
            for (Intent fallback : new SystemSettingsRouter(context).candidates(Settings.ACTION_SETTINGS)) {
                if (SystemSettingsRouter.launchType(fallback) != SystemSettingsRouter.LaunchType.ACTIVITY) continue;
                Intent resolved = available(fallback);
                if (resolved != null) return resolved;
            }
            return null;
        }
        if (!"notification".equals(permission)) return null;
        if (Build.VERSION.SDK_INT >= 30) {
            Intent detail = available(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            new ComponentName(context, HomeGuardRevivalListener.class).flattenToString()));
            if (detail != null) return detail;
        }
        return available(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
    }

    static String permissionPrompt(Context context, String permission) {
        int label = "accessibility".equals(permission) ? R.string.home_guard_name : R.string.home_guard_revival_name;
        return "请在电视系统设置中开启「" + context.getString(label) + "」。";
    }

    private boolean settingsAvailable(String permission) {
        long now = SystemClock.elapsedRealtime();
        synchronized (AVAILABILITY_CACHE) {
            CachedAvailability cached = AVAILABILITY_CACHE.get(permission);
            if (cached != null && now < cached.expiresAtElapsedMs) return cached.available;
        }
        boolean available = settings(permission) != null;
        synchronized (AVAILABILITY_CACHE) {
            AVAILABILITY_CACHE.put(permission, new CachedAvailability(available, SystemClock.elapsedRealtime() + SETTINGS_AVAILABILITY_TTL_MS));
        }
        return available;
    }

    private Intent available(Intent intent) {
        PackageManager pm = context.getPackageManager();
        ResolveInfo resolved = pm.resolveActivity(intent, 0);
        if (resolved == null || resolved.activityInfo == null) return null;
        ComponentName component = new ComponentName(resolved.activityInfo.packageName, resolved.activityInfo.name);
        return TvInputController.canOpen(context, component) ? intent : null;
    }

    private static String quote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static String runSettings(AdbController adb, String subcommand) throws Exception {
        String scoped = "settings --user " + adb.user + " " + subcommand;
        try {
            return adb.shell(scoped);
        } catch (AdbController.CommandFailure failure) {
            if (Build.VERSION.SDK_INT <= 23 && adb.user == 0) return adb.shell("settings " + subcommand);
            throw failure;
        }
    }

    String authorizePermissions(AdbController adb) throws Exception {
        HomeGuardState guard = new HomeGuardState(context);
        if (!HomeGuardState.unlocked(context) || !guard.supported())
            throw new IOException("当前状态不支持配置守护权限。");
        if (adb != null && adb.connected()) {
            adb.validateUser();
            String pkg = context.getPackageName();
            if (!HomeGuardRecovery.writeAllowed(context)) {
                String pmHelp = ShellCapabilities.permissionHelp("pm", adb::shell);
                String userOpt = ShellCapabilities.userOption(pmHelp, "grant", Build.VERSION.SDK_INT, adb.user);
                adb.shell("pm grant" + userOpt + " " + pkg + " android.permission.WRITE_SECURE_SETTINGS");
            }
            boolean needUsage = HomeGuardService.usageRequired(context) && !HomeGuardService.usageAllowed(context);
            boolean needOverlay = Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context);
            if (needUsage || needOverlay) {
                String appopsHelp = ShellCapabilities.permissionHelp("appops", adb::shell);
                String userOpt = ShellCapabilities.userOption(appopsHelp, "set", Build.VERSION.SDK_INT, adb.user);
                if (needUsage) adb.shell("appops set" + userOpt + " " + pkg + " GET_USAGE_STATS allow");
                if (needOverlay) adb.shell("appops set" + userOpt + " " + pkg + " SYSTEM_ALERT_WINDOW allow");
            }
            TclStartup.configure(context, adb, new SetupStore(context), false);
        }
        if (HomeGuardRecovery.writeAllowed(context)) {
            HomeGuardRecovery.enableAccessibilityWithWrite(context);
        } else if (adb != null && adb.connected()) {
            String current = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (current == null || current.trim().isEmpty() || "null".equals(current.trim())) {
                String shellCurrent = runSettings(adb, "get secure enabled_accessibility_services").trim();
                current = "null".equals(shellCurrent) ? "" : shellCurrent;
            }
            String desired = HomeGuardPolicy.services(current, HomeGuardRecovery.guard(context), true);
            runSettings(adb, "put secure enabled_accessibility_services " + quote(desired));
            runSettings(adb, "put secure accessibility_enabled 1");
        } else {
            throw new IOException("需要写安全设置权限或已连接的本机 ADB 才能自动授权。");
        }
        for (int i = 0; i < 10 && !HomeGuardService.connected(); i++) {
            SystemClock.sleep(150);
        }
        String message = HomeGuardService.connected()
                ? "无障碍已连接，请继续点击「启用桌面守护」。"
                : "无障碍已配置，等待系统连接。";
        String startup = guard.preferences.getString("tclPolicyStatus", "");
        return startup.isEmpty() ? message : message + "  TCL 启动权限" + startup + "。";
    }

    void enable(String expected) throws Exception {
        HomeGuardState guard = new HomeGuardState(context);
        HomeController.State home = new HomeController(context).inspect();
        List<HomeGuardState.Candidate> candidates = selectableCandidates(guard, home);
        if (findCandidate(candidates, expected) == null)
            throw new IOException("桌面状态已变化，请重新核对原桌面。");
        if (!guard.serviceEnabled() || !HomeGuardService.connected())
            throw new IOException("请先在电视开启无障碍并确认桌面守护已连接。");

        SetupStore store = new SetupStore(context);
        String recorded = store.originalHome();
        if (recorded.isEmpty()) store.baseline(home.resolved, expected);
        else if (!recorded.equals(expected)) store.updateOriginalHome(home.resolved, expected);
        DesktopLock lock = new DesktopLock(context);
        if (lock.enabled() && !expected.equals(lock.stock())) lock.enable(expected);
        guard.select(ComponentName.unflattenFromString(expected));
        if (!expected.equals(guard.selected())) throw new IOException("原桌面记录未保存。");
        String problem;
        if (home.isOwn(context)) {
            new DesktopRoutes(context).nativeObserver();
            problem = guard.enableProblem();
        } else problem = guard.enable();
        if (!problem.isEmpty()) throw new IOException(problem);
        if (!guard.enabled()) throw new IOException("守护设置未保存，请重新核对。");
        if (HomeGuardRecovery.knownPrivateHome()) {
            try { new DesktopRoutes(context).configureAvailableVendor(); }
            catch (RuntimeException ignored) {}
        }
    }
}
