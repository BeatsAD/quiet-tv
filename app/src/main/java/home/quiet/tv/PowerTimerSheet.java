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
    private final Button close, single, repeat, standby, off, cancel, apply;
    private final LinearLayout countdown, clock, hour, minute;
    private final TextView status, hint, precision, summary, result;
    private PowerTimer saved;
    private boolean daily, shutdown;
    private int minutes;

    PowerTimerSheet(ManagementUi ui, View origin, Runnable dismissed) {
        this.ui = ui;
        zh = ui.chinese();
        sheet = ui.new Sheet(ui.tr("定时关机与待机", "Shutdown and standby timer"));
        close = sheet.settingsLayout(ui.tr("关闭", "Close"), this::dismiss);
        sheet.contentSize(zh ? 476 : 506, 420);
        LinearLayout header = line(40);
        header.setPadding(0, 0, ui.px(4), 0);
        SettingsTabBar tabs = ui.settingsTabs();
        header.addView(tabs, -2, -1);
        single = tab(tabs, false);
        repeat = tab(tabs, true);
        status = note("");
        status.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        header.addView(status, new LinearLayout.LayoutParams(0, -1, 1));
        divider();
        ui.gap(sheet.body, 12);

        countdown = stepper(sheet.body, ui.tr("倒计时", "Countdown"), 0);
        clock = line(50);
        clock.addView(ui.label(ui.tr("执行时间", "Time"), 14), new LinearLayout.LayoutParams(0, -1, 1));
        hour = stepper(clock, null, 1);
        clock.addView(ui.label(" : ", 15));
        minute = stepper(clock, null, 2);
        LinearLayout action = line(54);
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
        for (View v : new View[]{close, single, repeat, countdown, hour, minute, standby, off, cancel, apply})
            v.setOnKeyListener(this::key);
        sheet.dialog.setOnDismissListener(dialog -> {
            summary.removeCallbacks(tick);
            if (origin.isShown()) origin.requestFocusFromTouch();
            dismissed.run();
        });
        saved = PhonePowerReceiver.read(ui);
        select(saved.isDaily());
        sheet.show(first());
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
    private Button tab(SettingsTabBar row, boolean repeating) {
        String name = repeating ? ui.tr("每日定时", "Daily") : ui.tr("单次定时", "Once");
        SettingsTabBar.Tab b = ui.settingsTab(row, name, () -> {
            if (daily != repeating) select(repeating);
            first().requestFocusFromTouch();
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
    // Each field is one D-pad stop. The chevrons also accept direct taps.
    private LinearLayout stepper(LinearLayout parent, String title, int part) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ui.px(title == null ? 1 : 10), 0, ui.px(3), 0);
        ui.focusable(row, 9);
        row.setFocusableInTouchMode(true);
        row.setOnClickListener(v -> move(v, 1));
        SettingsTouchClick.attach(row);
        parent.addView(row, title == null ? -2 : -1, ui.px(title == null ? 44 : 50));
        if (title != null) {
            TextView name = ui.label(title, 14);
            name.setDuplicateParentStateEnabled(true);
            name.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));
            row.addView(name, new LinearLayout.LayoutParams(0, -1, 1));
        }
        for (int d = -1; d <= 1; d++) {
            final int direction = d;
            TextView text = ui.label(d == 0 ? "" : d < 0 ? "‹" : "›", d == 0 ? 15 : 21);
            text.setGravity(Gravity.CENTER);
            text.setDuplicateParentStateEnabled(true);
            text.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));
            if (direction != 0) {
                text.setOnClickListener(v -> { row.requestFocusFromTouch(); adjust(part, direction); });
                text.setFocusable(false);
                text.setContentDescription(direction < 0 ? ui.tr("减少", "Decrease") : ui.tr("增加", "Increase"));
            }
            row.addView(text, ui.px(d == 0 ? (part == 0 ? 87 : 30) : 27), -1);
        }
        return row;
    }
    private void adjust(int part, int delta) {
        if (part == 0) {
            int[] choices = {15, 30, 60};
            int index = minutes == 15 ? 0 : minutes == 30 ? 1 : 2;
            minutes = choices[(index + delta + 3) % 3];
        } else if (part == 1) minutes = (minutes / 60 + delta + 24) % 24 * 60 + minutes % 60;
        else minutes = minutes / 60 * 60 + (minutes % 60 + delta + 60) % 60;
        render();
    }

    private void select(boolean repeating) {
        daily = repeating;
        minutes = saved.minutes(daily);
        shutdown = saved.action(daily);
        render();
    }
    private View first() { return daily ? hour : countdown; }
    private View selectedAction() { return shutdown && off.isEnabled() ? off : standby; }
    private void move(View from, int delta) {
        View[] path = daily ? new View[]{close, repeat, hour, minute, selectedAction(), apply}
                : new View[]{close, single, countdown, selectedAction(), apply};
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
        else if (from == single || from == repeat) {
            if (daily != (delta > 0)) select(delta > 0);
            (daily ? repeat : single).requestFocus();
        } else if (from == countdown || from == hour || from == minute) adjust(from == countdown ? 0 : from == hour ? 1 : 2, delta);
        else if (from == standby || from == off) {
            if (delta < 0 || off.isEnabled()) {
                shutdown = delta > 0;
                render();
                selectedAction().requestFocus();
            }
        } else if ((from == apply || from == cancel) && cancel.isShown()) (delta < 0 ? cancel : apply).requestFocus();
        return true;
    }
    private boolean changed() { return minutes != saved.minutes(daily) || shutdown != saved.action(daily); }
    void refresh() {
        PowerTimer current = PhonePowerReceiver.read(ui);
        boolean reset = current.revision != saved.revision || current.once != saved.once;
        saved = current;
        if (reset) select(daily);
        else render();
    }
    private final Runnable tick = this::refresh;
    private void render() {
        boolean enabled = saved.enabled(daily);
        boolean available = PhonePowerReceiver.available();
        Boolean support = PhonePowerReceiver.shutdownAvailable();
        boolean supported = Boolean.TRUE.equals(support);
        single.setSelected(!daily);
        repeat.setSelected(daily);
        status.setText(!enabled ? ui.tr("未开启", "Off") : changed() ? ui.tr("修改中", "Editing") : ui.tr("已开启", "On"));
        countdown.setVisibility(daily ? View.GONE : View.VISIBLE);
        clock.setVisibility(daily ? View.VISIBLE : View.GONE);
        if (daily) {
            ((TextView)hour.getChildAt(1)).setText(String.format(Locale.US, "%02d", minutes / 60));
            ((TextView)minute.getChildAt(1)).setText(String.format(Locale.US, "%02d", minutes % 60));
            hour.setContentDescription(String.format(Locale.US, ui.tr("%d 时", "Hour %d"), minutes / 60));
            minute.setContentDescription(String.format(Locale.US, ui.tr("%d 分", "Minute %d"), minutes % 60));
        } else {
            String value = String.format(Locale.US, ui.tr("%d 分钟", "%d min"), minutes);
            ((TextView)countdown.getChildAt(2)).setText(value);
            countdown.setContentDescription(ui.tr("倒计时 ", "Countdown ") + value);
        }
        standby.setSelected(!shutdown);
        off.setSelected(shutdown);
        off.setEnabled(supported);
        standby.setText(SettingsSelectionMark.label(PowerTimer.label(false, zh), !shutdown, ui.unit));
        off.setText(SettingsSelectionMark.label(PowerTimer.label(true, zh), shutdown, ui.unit));
        hint.setText(!available ? ui.tr("请先在「ADB 管理」连接本机", "Connect local ADB in ADB management first")
                : support == null ? ui.tr("正在检查关机支持情况", "Checking shutdown support")
                : !supported ? ui.tr("无法确认支持彻底关机，仅可设置待机", "Shutdown unavailable. Only standby can be scheduled.")
                : shutdown ? ui.tr("彻底关机后，下次使用需重新开机", "After shutdown, power on the TV to use it again.")
                : ui.tr("按遥控器电源键可唤醒电视", "Press the power button to wake the TV."));
        precision.setVisibility(available && !PhonePowerReceiver.exact(ui) ? View.VISIBLE : View.GONE);
        result.setText(saved.result);
        result.setVisibility(saved.result.isEmpty() ? View.GONE : View.VISIBLE);
        long now = System.currentTimeMillis();
        String when = daily ? ui.tr("每天 ", "Daily ") + PowerTimer.clock(minutes) : PowerTimer.when(saved.deadline(minutes, now), zh);
        String format = enabled && !changed() ? "%s  %s" : ui.tr("预计%s  %s", "%s  %s");
        summary.setText(String.format(Locale.US, format, when, PowerTimer.label(shutdown, zh)));
        cancel.setVisibility(enabled ? View.VISIBLE : View.GONE);
        cancel.setText(daily ? ui.tr("关闭每日定时", "Turn off") : ui.tr("取消本次定时", "Cancel timer"));
        apply.setText(!enabled ? ui.tr("开启定时", "Start timer") : changed() ? ui.tr("保存修改", "Save") : ui.tr("完成", "Done"));
        apply.setEnabled(enabled && !changed() || available && (!shutdown || supported));
        summary.removeCallbacks(tick);
        summary.postDelayed(tick, 60000 - now % 60000);
    }
    private void save(boolean clear) {
        if (!clear && saved.enabled(daily) && !changed()) { dismiss(); return; }
        try {
            PhonePowerReceiver.save(ui, daily, clear ? (daily ? -1 : 0) : minutes, shutdown, saved.revision);
            dismiss();
            PhoneSettingsSession.get(ui).configurationChanged();
        } catch (IOException error) {
            refresh();
            ui.message(error.getMessage());
        }
    }
    void dismiss() { sheet.dialog.dismiss(); }
}
