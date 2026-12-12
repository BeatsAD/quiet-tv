package home.quiet.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Handler;

/** A warning inside Quiet TV only. Other apps keep their own window and focus. */
final class PowerTimerNotice implements SharedPreferences.OnSharedPreferenceChangeListener {
    private final Handler main;
    private Activity host;
    private AlertDialog dialog;
    private PowerTimer timer;

    PowerTimerNotice(Handler main) { this.main = main; }

    void resume(Activity activity) {
        if (host != null) pause(host);
        if (!HomeGuardState.unlocked(activity)) return;
        host = activity;
        PhonePowerReceiver.prefs(host).registerOnSharedPreferenceChangeListener(this);
        refresh();
    }
    void pause(Activity activity) {
        if (host != activity) return;
        PhonePowerReceiver.prefs(host).unregisterOnSharedPreferenceChangeListener(this);
        main.removeCallbacks(refresh);
        clear();
        host = null;
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if ("armed".equals(key) || "revision".equals(key)) {
            main.removeCallbacks(refresh);
            main.post(refresh);
        }
    }
    private final Runnable refresh = this::refresh;
    private final Runnable tick = this::tick;
    private void clear() {
        main.removeCallbacks(tick);
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }
    private void refresh() {
        clear();
        if (host == null) return;
        timer = PhonePowerReceiver.read(host);
        if (timer.armed > 0) tick();
    }
    private void tick() {
        if (host == null || host.isFinishing()) return;
        long left = timer.armed - System.currentTimeMillis();
        if (left <= 0) {
            clear();
            PhonePowerReceiver.deliver(host, timer.armed);
            return;
        }
        if (left > 30000) {
            main.postDelayed(tick, left - 30000);
            return;
        }
        String message = "电视将在 " + ((left + 999) / 1000) + " 秒后" + PowerTimer.label(timer.shutdown(), true);
        if (dialog == null) {
            PowerTimer shown = timer;
            dialog = new KeyFeedback.Alert(host);
            dialog.setMessage(message);
            dialog.setButton(AlertDialog.BUTTON_POSITIVE, "取消本次定时", (d, which) -> {
                if (host != null && PhonePowerReceiver.skip(host, shown)) PhoneSettingsSession.get(host).configurationChanged();
            });
            dialog.show();
            ControlStyle.dialog(dialog, host.getResources().getDisplayMetrics().widthPixels / 960f, null, null);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocusFromTouch();
        } else dialog.setMessage(message);
        main.postDelayed(tick, Math.min(left, 1000));
    }
}
