package home.quiet.tv;

import android.graphics.Rect;
import android.os.Handler;
import android.view.View;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;

/**
 * Coordinates guarded legacy custom-icon trial rendering and rollback on older Android TVs.
 * Keeps trial state transitions isolated from {@link HomeActivity}.
 */
final class HomeLegacyArtworkCoordinator {
    interface Host {
        boolean isDestroyed();
        boolean isReady();
        boolean isResumed();
        boolean hasWindowFocus();
        boolean isMoving();
        void loadApps(String reason);
    }

    private final Host host;
    private final Handler main;
    private final ExecutorService loader;
    private final HashSet<String> deferredTrials = new HashSet<>();
    private LegacyIconRecovery policy;
    private boolean artworkStarted;
    private boolean retiring;
    private boolean drawingSnapshot;
    private boolean destroyed;
    private Runnable pendingResult;
    private int trialGeneration;
    private String trialPackage = "";
    private String trialKey = "";

    HomeLegacyArtworkCoordinator(Host host, Handler main, ExecutorService loader) {
        this.host = host;
        this.main = main;
        this.loader = loader;
    }

    LegacyIconRecovery policy() { return policy; }
    boolean allowLegacyArtwork() { return artworkStarted; }
    boolean drawingSnapshot() { return drawingSnapshot; }
    void setDrawingSnapshot(boolean drawing) { drawingSnapshot = drawing; }

    String signatureSuffix() {
        return policy == null ? "" : ":legacy-art:" + (artworkStarted ? policy.signature() : "stock_start");
    }

    void prepare(LegacyIconRecovery recovery) {
        if (recovery.prepared()) {
            policy = recovery;
            host.loadApps("create");
            return;
        }
        loader.execute(() -> {
            recovery.prepare();
            main.post(() -> {
                if (!destroyed && !host.isDestroyed()) {
                    policy = recovery;
                    host.loadApps("create");
                }
            });
        });
    }

    boolean retiring() { return retiring; }

    void onResume() {
        deferredTrials.clear();
    }

    void onPause() {
        cancelUnshown();
    }

    void onDestroy() {
        destroyed = true;
        if (pendingResult != null) {
            main.removeCallbacks(pendingResult);
            pendingResult.run();
        }
        cancelUnshown();
    }

    boolean confirmed(String pkg, String coverKey) {
        return policy != null && policy.confirmed(pkg, coverKey);
    }

    boolean trial(String pkg, String coverKey) {
        return policy != null && policy.trial(pkg, coverKey);
    }

    void offer(View tile, Rect visibleBounds, HomeActivity.App app, java.util.function.Supplier<HomeActivity.App> tileApp) {
        if (policy == null || drawingSnapshot || !host.isReady() || !host.isResumed()
                || !host.hasWindowFocus() || !tile.isShown() || tile.getWidth() == 0 || host.isMoving()) {
            return;
        }
        if (!artworkStarted) {
            artworkStarted = true;
            main.post(() -> host.loadApps("legacy_stock_drawn"));
            return;
        }
        if (!trialPackage.isEmpty() || app.coverKey == null
                || !policy.eligible(app.pkg, app.coverKey) || deferredTrials.contains(app.coverKey)) {
            return;
        }
        if (!tile.getGlobalVisibleRect(visibleBounds) || visibleBounds.isEmpty()) return;
        trialPackage = app.pkg;
        trialKey = app.coverKey;
        int request = ++trialGeneration;
        LegacyIconRecovery recovery = policy;
        loader.execute(() -> {
            boolean offered = recovery.offer(app.pkg, app.coverKey);
            main.post(() -> {
                if (destroyed || host.isDestroyed() || request != trialGeneration) return;
                if (!offered) {
                    clear();
                    return;
                }
                if (!host.isResumed() || !host.hasWindowFocus() || tileApp.get() != app || !tile.isShown()) {
                    deferredTrials.add(app.coverKey);
                    cancelUnshown();
                    return;
                }
                host.loadApps("legacy_icon_trial");
                main.postDelayed(() -> {
                    if (!destroyed && !host.isDestroyed() && request == trialGeneration && !retiring) {
                        deferredTrials.add(app.coverKey);
                        cancelUnshown();
                    }
                }, 1800);
            });
        });
    }

    void finish(HomeActivity.App app, boolean success) {
        if (app.trialReported || !app.trialArtwork || retiring) return;
        app.trialReported = true;
        retiring = true;
        LegacyIconRecovery recovery = policy;
        pendingResult = () -> {
            pendingResult = null;
            loader.execute(() -> {
                boolean changed = recovery.completed(app.pkg, app.coverKey, success);
                main.post(() -> {
                    if (!destroyed && !host.isDestroyed()) {
                        clear();
                        if (changed && host.isResumed()) host.loadApps("legacy_icon_result");
                    }
                });
            });
        };
        // Preserve the pending marker through the return from this drawing turn.
        if (success) main.postDelayed(pendingResult, 16);
        else pendingResult.run();
    }

    void cancelUnshown() {
        if (trialPackage.isEmpty() || retiring) return;
        retiring = true;
        LegacyIconRecovery recovery = policy;
        String pkg = trialPackage;
        String key = trialKey;
        loader.execute(() -> {
            boolean changed = recovery.cancelUnshown(pkg, key);
            main.post(() -> {
                if (!destroyed && !host.isDestroyed()) {
                    clear();
                    if (changed && host.isResumed()) host.loadApps("legacy_icon_unshown");
                }
            });
        });
    }

    void clear() {
        ++trialGeneration;
        trialPackage = "";
        trialKey = "";
        retiring = false;
    }
}
