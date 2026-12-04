package home.quiet.tv;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** The current attempts to open the TV's own settings or network settings, scoped to one UI or phone session. */
final class SystemSettingsTrial {
    static final class Candidate {
        final String id, label, title, appName, component;
        final SystemSettingsRouter.Page page;
        final boolean preferred;
        Candidate(String id, String title, String appName, String component, SystemSettingsRouter.Page page, boolean preferred) {
            this.id = id;
            this.label = appName + "  " + title;
            this.title = title;
            this.appName = appName;
            this.component = component;
            this.page = page;
            this.preferred = preferred;
        }
    }

    private final Context context;
    private final String action;
    private final HashSet<String> tried = new HashSet<>();
    private SettingsRouteMemory.Attempt attempt;

    SystemSettingsTrial(Context context) { this(context, Settings.ACTION_SETTINGS); }
    SystemSettingsTrial(Context context, String action) {
        this.context = context;
        this.action = action;
    }

    String action() { return action; }

    @SuppressWarnings("deprecation")
    private boolean ethernet() {
        if (!Settings.ACTION_WIFI_SETTINGS.equals(action)) return false;
        ConnectivityManager manager = (ConnectivityManager) context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo active = manager == null ? null : manager.getActiveNetworkInfo();
        return active != null && active.isConnected() && active.getType() == ConnectivityManager.TYPE_ETHERNET;
    }

    List<Candidate> candidates(boolean chinese) {
        SystemSettingsRouter router = new SystemSettingsRouter(context);
        SettingsRouteMemory memory = new SettingsRouteMemory(context);
        boolean eth = ethernet();
        String slot = action + "|" + eth;
        String altSlot = Settings.ACTION_WIFI_SETTINGS.equals(action) ? action + "|" + (!eth) : "";
        List<SystemSettingsRouter.Route> routes = router.routes(action, eth);
        ArrayList<Candidate> result = new ArrayList<>(routes.size());
        int preferredIndex = -1;
        for (int i = 0; i < routes.size(); i++) {
            SystemSettingsRouter.Route route = routes.get(i);
            boolean preferred = memory.preferred(slot, route) || (!altSlot.isEmpty() && memory.preferred(altSlot, route));
            if (preferred && preferredIndex < 0) preferredIndex = i;
            result.add(new Candidate(
                route.identity,
                route.page.label(chinese),
                router.routeAppName(route, chinese),
                route.launch.getComponent().flattenToShortString(),
                route.page,
                preferred
            ));
        }
        if (preferredIndex > 0) result.add(0, result.remove(preferredIndex));
        return result;
    }

    boolean open(boolean next) {
        if (next && attempt != null) new SettingsRouteMemory(context).confirm(attempt, false);
        if (!next) tried.clear();
        attempt = new SystemSettingsRouter(context).open(action, true, tried);
        if (attempt == null) return false;
        tried.add(attempt.identity);
        return true;
    }

    boolean openCandidate(String identity) {
        if (identity == null || identity.isEmpty()) return false;
        attempt = new SystemSettingsRouter(context).openCandidate(action, identity);
        if (attempt == null) return false;
        tried.add(attempt.identity);
        return true;
    }

    boolean hasTried() { return !tried.isEmpty(); }
    boolean hasSaved() { return new SettingsRouteMemory(context).hasPreferred(action); }

    void reset() {
        tried.clear();
        attempt = null;
        new SettingsRouteMemory(context).reset(action);
    }

    String confirmation() {
        if (attempt == null) return "";
        SettingsRouteMemory.Result result = attempt.result();
        return result == SettingsRouteMemory.Result.DISPATCHED_UNVERIFIED
            || result == SettingsRouteMemory.Result.WINDOW_OBSERVED ? attempt.diagnosticId : "";
    }

    boolean remember(String confirmation) {
        if (attempt == null || confirmation.isEmpty() || !confirmation.equals(attempt.diagnosticId)) return false;
        boolean saved = new SettingsRouteMemory(context).confirm(attempt, true);
        attempt = null;
        return saved;
    }
}
