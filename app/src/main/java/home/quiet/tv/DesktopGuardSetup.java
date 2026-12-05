package home.quiet.tv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import java.io.IOException;
import org.json.JSONObject;

/** Use the current stock HOME or an explicitly recorded target, with a live accessibility binding. */
final class DesktopGuardSetup {
    private final Context context;

    DesktopGuardSetup(Context context) {
        this.context = context;
    }

    private HomeGuardState.Candidate candidate(HomeGuardState guard, HomeController.State home) throws Exception {
        if (!guard.supported() || !HomeGuardState.unlocked(context)
                || !home.ownUsable || guard.helperActive() || guard.preferences.getBoolean("configured", false)
                || "OFF".equals(guard.preferences.getString("mode", "AUTO"))
                || guard.preferences.getBoolean("proxyPausePending", false)) return null;
        String target = home.actual;
        if (DesktopFirstSetup.chooser(home) || home.isOwn(context)) target = new SetupStore(context).originalHome();
        else if (!home.known) return null;
        for (HomeGuardState.Candidate candidate : guard.candidates()) {
            if (candidate.component.flattenToString().equals(target)) return candidate;
        }
        return null;
    }

    JSONObject status(HomeGuardState guard, HomeController.State home) throws Exception {
        HomeGuardState.Candidate original = candidate(guard, home);
        if (original == null) return null;
        String recorded = new SetupStore(context).originalHome();
        if (!recorded.isEmpty() && !original.component.equals(ComponentName.unflattenFromString(recorded))) return null;
        boolean notification = HomeGuardRecovery.notificationSupported(context);
        return accessibility(guard).put("original", original.component.flattenToString()).put("label", original.label)
                .put("accessibilityPrompt",permissionPrompt(context,"accessibility"))
                .put("preferGuard", HomeGuardPolicy.xiaomi(Build.MANUFACTURER, Build.BRAND)
                        && "com.mitv.tvhome".equals(original.component.getPackageName()))
                .put("notificationSupported", notification)
                .put("notificationAllowed", notification && HomeGuardRecovery.notificationAllowed(context))
                .put("notificationSettings", notification && settings("notification") != null);
    }

    private JSONObject accessibility(HomeGuardState guard) throws Exception {
        return new JSONObject().put("accessibilityAllowed", guard.serviceEnabled())
                .put("accessibilityBound", HomeGuardService.connected())
                .put("accessibilitySettings", settings("accessibility") != null);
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

    private Intent available(Intent intent) {
        ComponentName component = intent.resolveActivity(context.getPackageManager());
        return component != null && TvInputController.canOpen(context, component) ? intent : null;
    }

    void enable(String expected) throws Exception {
        HomeGuardState guard = new HomeGuardState(context);
        HomeController.State home = new HomeController(context).inspect();
        JSONObject current = status(guard, home);
        if (current == null || !expected.equals(current.optString("original")))
            throw new IOException("桌面状态已变化，请重新核对原桌面。");
        if (!current.getBoolean("accessibilityAllowed") || !current.getBoolean("accessibilityBound"))
            throw new IOException("请先在电视开启无障碍并确认桌面守护已连接。");

        new SetupStore(context).baseline(home.resolved, expected);
        guard.select(ComponentName.unflattenFromString(expected));
        if (!expected.equals(guard.selected())) throw new IOException("原桌面记录未保存。");
        String problem;
        if (home.isOwn(context)) {
            new DesktopRoutes(context).nativeObserver();
            problem = guard.enableProblem();
        } else problem = guard.enable();
        if (!problem.isEmpty()) throw new IOException(problem);
        if (!guard.enabled()) throw new IOException("守护设置未保存，请重新核对。");
    }
}
