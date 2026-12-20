package home.quiet.tv;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import home.quiet.tv.domain.BootScheduleState;

/**
 * Coordinates startup app launch on the TV home screen by delegating state transitions
 * to the pure Java {@link BootScheduleState} machine while keeping HomeActivity thin.
 */
final class HomeBootCoordinator {
    interface Host {
        Activity activity();
        boolean canLaunch();
        boolean homeReadyDrawn();
        String tr(String zh, String en);
        void openSavedHdmi();
        void launchStartupApp(String pkg);
        void hideFeedback();
    }

    private final Host host;
    private final Handler main;
    private final BootScheduleState state = new BootScheduleState();
    private final Runnable tick = this::advance;
    private final Runnable readyFallback = () -> launch(true);

    HomeBootCoordinator(Host host, Handler main) {
        this.host = host;
        this.main = main;
    }

    boolean scheduled() {
        return state.isScheduled();
    }

    void check() {
        launch(false);
    }

    private void launch(boolean readyElapsed) {
        Context context = host.activity();
        if (SystemEntryMaintenance.pending() || (SourcePairing.existing() != null && SourcePairing.existing().pending())) {
            return;
        }
        BootAppStore store = new BootAppStore(context);
        if (!store.enabled()) {
            clear(true);
            return;
        }
        long started = SystemClock.uptimeMillis();
        if (!host.canLaunch()) return;
        if (state.hasPendingTarget()) {
            if (state.isTargetMismatch(store.appBoot(), store.target())) {
                clear(true);
            } else {
                onNetworkChanged();
                return;
            }
        }
        BootAppStore.Pending pending = store.peek();
        if (pending.empty()) {
            String pkg = store.consume();
            DiagnosticLog.info("home.autostart.check", "elapsedMs=" + (SystemClock.uptimeMillis() - started) + " consumed=" + !pkg.isEmpty());
            if (pkg.isEmpty()) return;
            if (BootAppStore.HDMI.equals(pkg)) host.openSavedHdmi();
            else host.launchStartupApp(pkg);
            return;
        }
        if (pending.cover || BootAppStore.HDMI.equals(pending.target)) {
            String pkg = store.consume();
            DiagnosticLog.info("home.autostart.check", "elapsedMs=" + (SystemClock.uptimeMillis() - started) + " consumed=" + !pkg.isEmpty() + " cover=" + pending.cover);
            if (pkg.isEmpty()) return;
            if (BootAppStore.HDMI.equals(pkg)) host.openSavedHdmi();
            else host.launchStartupApp(pkg);
            return;
        }
        if (store.launchIntent(pending.target) == null) {
            String pkg = store.consume();
            if (!pkg.isEmpty()) host.launchStartupApp(pkg);
            return;
        }
        if (state.onCheckReady(host.homeReadyDrawn(), readyElapsed) == BootScheduleState.Action.SCHEDULE_READY_FALLBACK) {
            main.removeCallbacks(readyFallback);
            main.postDelayed(readyFallback, 1200);
            return;
        }
        if (!host.homeReadyDrawn() && !readyElapsed) return;
        main.removeCallbacks(readyFallback);
        startSchedule(pending, store.label());
    }

    private void startSchedule(BootAppStore.Pending pending, String label) {
        Activity activity = host.activity();
        boolean networkReady = BootAppStore.networkReady(activity);
        BootScheduleState.Action action = state.startSchedule(pending.target, label, pending.reboot, pending.wakeGeneration, networkReady);
        if (action == BootScheduleState.Action.WAIT_NETWORK) {
            DiagnosticLog.info("home.autostart.wait", "phase=network target=" + pending.target);
            OperationFeedback.get(activity).show(OperationFeedback.Kind.PROGRESS,
                    host.tr("等待网络后打开 " + label + "  按返回取消", "Waiting for network to open " + label + "  Press Back to cancel"));
            main.removeCallbacks(tick);
            main.postDelayed(tick, BootAppStore.NETWORK_WAIT_TIMEOUT_MS);
            return;
        }
        dispatchDeferred(pending.target, pending.reboot, pending.wakeGeneration, "network_ready");
    }

    void onNetworkChanged() {
        if (!host.canLaunch()) return;
        Activity activity = host.activity();
        if (!BootAppStore.networkReady(activity)) return;
        if (state.onNetworkAvailable() != BootScheduleState.Action.START_SETTLE) return;
        main.removeCallbacks(tick);
        DiagnosticLog.info("home.autostart.wait", "phase=network_ready target=" + state.target() + " settleMs=" + BootAppStore.NETWORK_SETTLE_MS);
        OperationFeedback.get(activity).show(OperationFeedback.Kind.PROGRESS,
                host.tr("网络已连接  即将打开 " + state.label() + "  按返回取消", "Network connected  Opening " + state.label() + "  Press Back to cancel"));
        main.postDelayed(tick, BootAppStore.NETWORK_SETTLE_MS);
    }

    private void advance() {
        if (!state.hasPendingTarget()) return;
        boolean canDispatch = host.canLaunch();
        boolean connected = canDispatch && BootAppStore.networkReady(host.activity());
        BootScheduleState.TickResult result = state.onTick(canDispatch);
        cancelTimers();
        if (result.action != BootScheduleState.Action.DISPATCH_NOW) return;
        if ("network_timeout".equals(result.reason)) {
            DiagnosticLog.info("home.autostart.wait", "phase=network_timeout connected=" + connected + " target=" + result.target);
        }
        dispatchDeferred(result.target, result.reboot, result.wakeGeneration, result.reason);
    }

    private void dispatchDeferred(String target, boolean reboot, long wakeGeneration, String reason) {
        host.hideFeedback();
        BootAppStore store = new BootAppStore(host.activity());
        String pkg = store.consumeDeferred(target, reboot, wakeGeneration);
        DiagnosticLog.info("home.autostart.check", "deferred=true reason=" + reason + " consumed=" + !pkg.isEmpty());
        if (!pkg.isEmpty()) host.launchStartupApp(pkg);
    }

    boolean cancelByUser(String reason) {
        if (!scheduled()) return false;
        clear(true);
        Activity activity = host.activity();
        new BootAppStore(activity).cancelPending(reason);
        OperationFeedback.get(activity).show(OperationFeedback.Kind.INFO, host.tr("已取消本次自启", "Startup app cancelled"));
        return true;
    }

    void clear(boolean hideFeedback) {
        boolean hadPending = state.clear();
        cancelTimers();
        if (hideFeedback && hadPending) host.hideFeedback();
    }

    private void cancelTimers() {
        main.removeCallbacks(tick);
        main.removeCallbacks(readyFallback);
    }
}
