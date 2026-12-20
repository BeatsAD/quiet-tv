package home.quiet.tv;

import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.Locale;

/** Edits a draft. Only the footer actions change the alarm. */
final class PowerTimerSheet {
    private final ManagementUi ui;
    private final ManagementUi.Sheet sheet;
    private final boolean zh;
    private final Button close, single, repeat, wakeTab, standby, off, cancel, apply;
    private final LinearLayout action;
    private final TvTimeStepper time;
    private final TextView timeLabel;
    private final TextView status, hint, precision, summary, result;
    private PowerTimer saved;
    private boolean daily, shutdown, wake;

    static ManagementUi.Sheet confirmShutdown(ManagementUi ui, Runnable dismissed) {
        ManagementUi.Sheet prompt = ui.new Sheet(ui.tr("关闭电视？", "Shut down the TV?"));
        prompt.confirmationLayout(prompt.dialog::dismiss);
        TextView status = ui.label("", 13);
        status.setTextColor(UiPalette.SECONDARY);
        status.setPadding(0, ui.px(12), 0, ui.px(12));
        prompt.body.addView(status);
        Button cancel = prompt.action(ui.tr("取消", "Cancel"), prompt.dialog::dismiss);
        Button confirm = prompt.action(ui.tr("关机", "Shut down"), () -> {});
        java.util.concurrent.atomic.AtomicBoolean active = new java.util.concurrent.atomic.AtomicBoolean(true);
        ManagementAdb.Listener changed = () -> {
            String problem = PhonePowerReceiver.shutdownProblem(ui.chinese());
            confirm.setEnabled(problem.isEmpty());
            status.setText(problem.isEmpty() ? ui.tr("彻底关机后无法定时唤醒，需要手动开机。",
                    "Scheduled wake will not work after shutdown. Turn the TV back on manually.") : problem);
        };
        ManagementAdb adb = ManagementAdb.get(ui);
        confirm.setOnClickListener(v -> {
            adb.removeListener(changed);
            confirm.setEnabled(false);
            status.setText(ui.tr("正在发送关机指令", "Sending shutdown request"));
            ui.saveSetting(() -> PhonePowerReceiver.command(ui, "shutdown", true, active::get), failure -> {
                if (!active.get()) return;
                status.setText(failure.isEmpty() ? ui.tr("已发送关机指令", "Shutdown requested") : failure);
                cancel.setText(ui.tr("关闭", "Close"));
                cancel.requestFocusFromTouch();
            });
        });
        prompt.dialog.setOnDismissListener(d -> {
            active.set(false);
            adb.removeListener(changed);
            dismissed.run();
        });
        adb.addListener(changed);
        changed.changed();
        prompt.show(cancel);
        return prompt;
    }

    PowerTimerSheet(ManagementUi ui, View origin, Runnable dismissed) {
        this.ui = ui;
        zh = ui.chinese();
        sheet = ui.new Sheet(ui.tr("定时开关机", "Power timer"));
        close = sheet.settingsLayout(ui.tr("关闭", "Close"), this::dismiss);
        sheet.contentSize(zh ? 476 : 506, 420);
        LinearLayout header = line(40);
        header.setPadding(0, 0, ui.px(4), 0);
        SettingsTabBar tabs = ui.settingsTabs();
        header.addView(tabs, -2, -1);
        single = tab(tabs, ui.tr("单次定时", "Once"), false, false);
        repeat = tab(tabs, ui.tr("每日定时", "Daily"), true, false);
        wakeTab = tab(tabs, ui.tr("每日唤醒", "Daily wake"), true, true);
        status = note("");
        status.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        header.addView(status, new LinearLayout.LayoutParams(0, -1, 1));
        divider();
        ui.gap(sheet.body, 12);

        LinearLayout clock = line(50);
        timeLabel = ui.label("", 14);
        clock.addView(timeLabel, new LinearLayout.LayoutParams(0, -1, 1));
        time = new TvTimeStepper(ui, clock, this::render);
        time.navigate(() -> move(time.hour, -1), () -> move(time.minute, 1));
        action = line(54);
        action.addView(ui.label(ui.tr("到时执行", "Action"), 14), new LinearLayout.LayoutParams(0, -1, 1));
        standby = choice(action, false);
        off = choice(action, true);
        hint = note("");
        sheet.body.addView(hint);
        precision = note(ui.tr("未开启精确定时，后台执行可能延迟", "Background timers may be delayed without exact alarm access."));
        sheet.body.addView(precision);
        result = note("");
        sheet.body.addView(result);
        ui.gap(sheet.body, 16);
        divider();
        summary = ui.label("", 13);
        sheet.actions.addView(summary, new LinearLayout.LayoutParams(0, -1, 1));
        cancel = sheet.action("", () -> save(true));
        apply = sheet.action("", () -> save(false));
        sheet.actions.getLayoutParams().height = ui.px(40);
        apply.setPadding(ui.px(18), 0, ui.px(18), 0);
        apply.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(14));
        for (View v : new View[]{close, single, repeat, wakeTab, standby, off, cancel, apply})
            v.setOnKeyListener(this::key);
        sheet.dialog.setOnDismissListener(dialog -> {
            summary.removeCallbacks(tick);
            if (origin.isShown()) origin.requestFocusFromTouch();
            dismissed.run();
        });
        saved = PhonePowerReceiver.read(ui);
        select(saved.isDaily() || saved.wakeFirst(), saved.wakeFirst());
        sheet.show(time.hour);
    }

    private LinearLayout line(int height) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ui.px(10), 0, ui.px(6), 0);
        sheet.body.addView(row, -1, ui.px(height));
        return row;
    }
    private TextView note(String text) {
        TextView label = ui.label(text, 12);
        label.setTextColor(UiPalette.SECONDARY);
        label.setPadding(ui.px(10), ui.px(3), 0, ui.px(3));
        return label;
    }
    private void divider() {
        View line = new View(ui);
        line.setBackgroundColor(UiPalette.EDGE);
        sheet.body.addView(line, -1, Math.max(1, ui.px(1)));
    }
    private Button tab(SettingsTabBar row, String name, boolean repeating, boolean waking) {
        SettingsTabBar.Tab b = ui.settingsTab(row, name, () -> {
            if (daily != repeating || wake != waking) select(repeating, waking);
            time.hour.requestFocusFromTouch();
        });
        b.underlineSelection();
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(14));
        b.setPadding(ui.px(10), 0, ui.px(10), ui.px(3));
        row.addView(b, -2, ui.px(36));
        return b;
    }
    private Button choice(LinearLayout row, boolean powerOff) {
        Button b = ui.button("", () -> {
            shutdown = powerOff;
            render();
            move(selectedAction(), 1);
        });
        b.setPadding(ui.px(7), 0, ui.px(7), 0);
        b.setBackgroundDrawable(ui.settingsControl(8, 0, 0, false));
        ui.marginAdd(row, b, zh ? 62 : 104, 33, 5);
        return b;
    }
    private void select(boolean repeating, boolean waking) {
        daily = repeating;
        wake = waking;
        time.set(wake ? saved.wakeMinutes() : saved.minutes(daily), daily);
        shutdown = !wake && saved.action(daily);
        render();
    }
    private Button selectedTab() { return wake ? wakeTab : daily ? repeat : single; }
    private View selectedAction() { return shutdown && off.isEnabled() ? off : standby; }
    private void move(View from, int delta) {
        View[] path = wake ? new View[]{close, wakeTab, time.hour, time.minute, apply}
                : new View[]{close, selectedTab(), time.hour, time.minute, selectedAction(), apply};
        if (from == cancel) from = apply;
        if (from == standby || from == off) from = selectedAction();
        for (int i = 0; i < path.length; i++) if (path[i] == from) {
            int next = i + delta;
            if (next >= 0 && next < path.length) {
                View target = path[next];
                if (target == apply && !apply.isEnabled() && cancel.isShown()) target = cancel;
                target.requestFocusFromTouch();
            }
            break;
        }
    }
    private boolean key(View from, int code, KeyEvent e) {
        if (!KeyFeedback.direction(code)) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        int delta = code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) move(from, delta);
        else if (from == single || from == repeat || from == wakeTab) {
            int current = wake ? 2 : daily ? 1 : 0;
            int next = current + delta;
            if (next >= 0 && next <= 2) select(next != 0, next == 2);
            selectedTab().requestFocus();
        } else if (from == standby || from == off) {
            if (delta < 0 || off.isEnabled()) {
                shutdown = delta > 0;
                render();
                selectedAction().requestFocus();
            }
        } else if ((from == apply || from == cancel) && cancel.isShown()) (delta < 0 ? cancel : apply).requestFocus();
        return true;
    }
    private boolean enabled() { return wake ? saved.wake >= 0 : saved.enabled(daily); }
    private boolean changed() { return wake ? time.value() != saved.wakeMinutes() : time.value() != saved.minutes(daily) || shutdown != saved.action(daily); }
    void refresh() {
        PowerTimer current = PhonePowerReceiver.read(ui);
        boolean reset = current.revision != saved.revision || current.once != saved.once;
        saved = current;
        if (reset) select(daily, wake);
        else render();
    }
    private final Runnable tick = this::refresh;
    private void render() {
        boolean enabled = enabled();
        boolean adb = PhonePowerReceiver.available();
        String wakeProblem = PhonePowerReceiver.wakeProblem(zh);
        boolean available = wake ? wakeProblem.isEmpty() : adb || PhonePowerReceiver.guardStandbyAvailable();
        Boolean support = PhonePowerReceiver.shutdownAvailable();
        boolean supported = Boolean.TRUE.equals(support);
        single.setSelected(!daily);
        repeat.setSelected(daily && !wake);
        wakeTab.setSelected(wake);
        action.setVisibility(wake ? View.GONE : View.VISIBLE);
        status.setText(!enabled ? ui.tr("未开启", "Off") : changed() ? ui.tr("修改中", "Editing") : ui.tr("已开启", "On"));
        timeLabel.setText(daily ? ui.tr("执行时间", "Time") : ui.tr("倒计时", "Countdown"));
        standby.setSelected(!shutdown);
        off.setSelected(shutdown);
        off.setEnabled(supported);
        standby.setText(SettingsSelectionMark.label(PowerTimer.label(false, zh), !shutdown, ui.unit));
        off.setText(SettingsSelectionMark.label(PowerTimer.label(true, zh), shutdown, ui.unit));
        hint.setText(wake ? (available ? ui.tr("仅可从待机唤醒。彻底关机或断电后无法自动开机。", "Wake works from standby only. It cannot start a powered-off TV.") : wakeProblem)
                : !available ? PhonePowerReceiver.standbyRequirement(zh)
                : !adb ? ui.tr("待机可用，关机需连接本机 ADB", "Standby available. Shutdown requires local ADB.")
                : support == null ? ui.tr("正在检查关机支持情况", "Checking shutdown support")
                : !supported ? ui.tr("无法确认支持彻底关机，仅可设置待机", "Shutdown unavailable. Only standby can be scheduled.")
                : shutdown ? ui.tr("彻底关机后，下次使用需重新开机", "After shutdown, power on the TV to use it again.")
                : ui.tr("按遥控器电源键可唤醒电视", "Press the power button to wake the TV."));
        precision.setVisibility(available && !PhonePowerReceiver.exact(ui) ? View.VISIBLE : View.GONE);
        result.setText(saved.result);
        result.setVisibility(saved.result.isEmpty() ? View.GONE : View.VISIBLE);
        long now = System.currentTimeMillis();
        int minutes = time.value();
        String when = daily ? ui.tr("每天 ", "Daily ") + PowerTimer.clock(minutes) : PowerTimer.when(saved.deadline(minutes, now), zh);
        String format = enabled && !changed() ? "%s  %s" : ui.tr("预计%s  %s", "%s  %s");
        boolean valid = daily || minutes > 0;
        summary.setText(valid ? String.format(Locale.US, format, when, wake ? ui.tr("唤醒", "Wake") : PowerTimer.label(shutdown, zh))
                : ui.tr("倒计时至少为 1 分钟", "Set at least 1 minute"));
        cancel.setVisibility(enabled ? View.VISIBLE : View.GONE);
        cancel.setText(wake ? ui.tr("关闭每日唤醒", "Turn off") : daily ? ui.tr("关闭每日定时", "Turn off") : ui.tr("取消本次定时", "Cancel timer"));
        apply.setText(!enabled ? ui.tr("开启定时", "Start timer") : changed() ? ui.tr("保存修改", "Save") : ui.tr("完成", "Done"));
        apply.setEnabled(valid && (enabled && !changed() || available && (!shutdown || supported)));
        summary.removeCallbacks(tick);
        summary.postDelayed(tick, 60000 - now % 60000);
    }
    private void save(boolean clear) {
        if (!clear && enabled() && !changed()) { dismiss(); return; }
        try {
            int minutes = time.value();
            if (wake) PhonePowerReceiver.saveWake(ui, clear ? -1 : minutes, saved.revision);
            else PhonePowerReceiver.save(ui, daily, clear ? (daily ? -1 : 0) : minutes, shutdown, saved.revision);
            dismiss();
            PhoneSettingsSession.get(ui).configurationChanged();
        } catch (IOException error) {
            refresh();
            ui.message(error.getMessage());
        }
    }
    void dismiss() { sheet.dialog.dismiss(); }
}
