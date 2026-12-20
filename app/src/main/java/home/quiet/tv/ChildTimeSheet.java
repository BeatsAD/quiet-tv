package home.quiet.tv;

import android.app.Dialog;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.Function;

import static home.quiet.tv.ChildModePolicy.DAILY;
import static home.quiet.tv.ChildModePolicy.MINUTE;
import static home.quiet.tv.ChildModePolicy.SINGLE;

/** One draft for the whole dialog. Sub-editors return to it without writing the rule. */
final class ChildTimeSheet {
    private static final String[] MODES = {"不限制", "单次限时", "循环限时"};
    private static final String[] DATES = {"每天", "工作日", "周末"};
    private static final int[] MASKS = {ChildModePolicy.EVERY_DAY, ChildModePolicy.WEEKDAYS, ChildModePolicy.WEEKEND};
    private static final String[] DAYS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private final ManagementUi ui;
    private final String target;
    private final ManagementUi.Sheet sheet;
    private final ChildModePolicy.Rule initial, draft;
    private final Function<ChildModePolicy.Rule,String> saveRule;
    private final Consumer<ChildModePolicy.Rule> saved;
    private final SettingsTabBar tabs;
    private final Button[] modes = new Button[MODES.length];
    private final Button close, cancel, save;
    private final LinearLayout form, wheels, daily, editor;
    private final TextView hint, balance, notice;
    private final Duration watch, rest, limit, single;
    private final DesktopSettingsRow dates, window, extra;
    private View returnTo;
    private Runnable complete;
    private ChildModePolicy.Rule current;

    ChildTimeSheet(ManagementUi ui, String target, String appName, Drawable art, ChildModePolicy.Rule initial,
                   Function<ChildModePolicy.Rule,String> saveRule, Consumer<ChildModePolicy.Rule> saved) {
        this.ui = ui;
        this.target = target;
        this.initial = current = initial;
        draft = initial.copy();
        this.saveRule = saveRule;
        this.saved = saved;
        sheet = ui.new Sheet("使用时长");
        close = sheet.settingsLayout("关闭", sheet.dialog::dismiss);
        sheet.fixedSize(570, 466);
        sheet.box.setTag("child-time-sheet");
        sheet.scroll.setFocusable(false);
        LinearLayout.LayoutParams viewport = (LinearLayout.LayoutParams) sheet.scroll.getLayoutParams();
        int side = ui.px(25);
        sheet.box.setPadding(side, ui.px(20), side, ui.px(19));
        viewport.setMargins(-side, 0, -side, 0);
        sheet.scroll.setPadding(side, 0, side, 0);
        sheet.scroll.setFillViewport(true);
        sheet.body.setGravity(Gravity.CENTER_VERTICAL);
        header(appName, art);

        tabs = ui.settingsTabs();
        tabs.setPadding(ui.px(2), ui.px(2), ui.px(2), ui.px(2));
        tabs.setBackgroundDrawable(ui.surface(0x18ffffff, 0x18ffffff, 0, 999));
        LinearLayout.LayoutParams tabsSize = new LinearLayout.LayoutParams(-1, ui.px(38));
        tabsSize.topMargin = ui.px(6);
        sheet.box.addView(tabs, sheet.box.indexOfChild(sheet.scroll), tabsSize);
        for (int i = 0; i < modes.length; i++) {
            final int mode = i;
            Button tab = ui.settingsTab(tabs, MODES[i], () -> {
                selectMode(mode);
                firstControl().requestFocusFromTouch();
            });
            tab.setTag("child-mode-" + i);
            tab.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(14));
            tab.setPadding(0, 0, 0, 0);
            tab.setOnFocusChangeListener((v, focused) -> {
                if (focused && returnTo == null && draft.mode != mode) selectMode(mode);
            });
            tabs.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
            modes[i] = tab;
        }

        form = ui.column();
        sheet.body.addView(form, -1, -2);
        wheels = ui.row();
        wheels.setGravity(Gravity.CENTER);
        GradientDrawable split = new GradientDrawable();
        split.setColor(UiPalette.EDGE);
        split.setSize(Math.max(1, ui.px(.75f)), 1);
        wheels.setDividerDrawable(split);
        wheels.setDividerPadding(ui.px(24));
        wheels.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        form.addView(wheels, -1, ui.px(120));
        long round = initial.mode != DAILY && initial.roundLimit == 0 ? 10 * MINUTE : initial.roundLimit;
        watch = new Duration("每次观看", "eye", "child-round-wheel", round, 0,5,10,15,20,25,30,45,60);
        rest = new Duration("每次休息", "circle-pause", "child-rest-wheel", initial.restDuration, 1,3,5,10,15,20,30);
        limit = new Duration("每日上限", "clock", "child-daily-wheel", initial.limit, 15,30,45,60,90,120,180);
        single = new Duration("单次观看", "eye", "child-duration-wheel", initial.limit, 5,10,15,20,25,30,45,60);
        hint = ui.center("", 12);
        hint.setTextColor(0xd9ffffff);
        hint.setMaxLines(2);
        form.addView(hint, -1, ui.px(36));
        daily = ui.column();
        form.addView(daily, -1, -2);
        daily.addView(divider(), -1, Math.max(1, ui.px(.75f)));
        ui.gap(daily, 4);
        dates = row("重复日期", "refresh-cw", "child-repeat", this::editDates);
        window = row("允许观看时段", "clock", "child-window", this::editWindow);
        extra = row("允许家长追加时间", "plus", "child-extra", this::toggleExtra);
        editor = ui.column();
        editor.setGravity(Gravity.CENTER);
        editor.setVisibility(View.GONE);
        sheet.body.addView(editor, -1, -2);

        notice = ui.center("", 12);
        notice.setTextColor(UiPalette.STATUS_WARNING);
        notice.setMaxLines(2);
        notice.setVisibility(View.GONE);
        int footer = sheet.box.indexOfChild(sheet.actions);
        sheet.box.addView(notice, footer, new LinearLayout.LayoutParams(-1, -2));
        sheet.box.addView(divider(), footer + 1, new LinearLayout.LayoutParams(-1, Math.max(1, ui.px(.75f))));
        LinearLayout.LayoutParams actions = (LinearLayout.LayoutParams) sheet.actions.getLayoutParams();
        actions.height = ui.px(35);
        actions.topMargin = ui.px(10);
        balance = ui.muted("", 12);
        balance.setMaxLines(2);
        sheet.actions.addView(balance, new LinearLayout.LayoutParams(0, -1, 1));
        cancel = sheet.action("取消", this::cancel);
        save = sheet.action("保存", this::save);
        cancel.setTag("child-time-cancel");
        save.setTag("child-time-save");
        for (Button action : new Button[]{cancel, save}) {
            action.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(14));
            action.setMinWidth(ui.px(73));
        }
        save.setTypeface(ui.navigationTypeface(true));
        save.setBackgroundDrawable(ui.settingsControl(999, UiPalette.SELECTED, UiPalette.EDGE, false));

        BackNavigation.install(sheet.dialog, this::back);
        sheet.dialog.setOnKeyListener((dialog, key, event) -> KeyFeedback.backKey(ui, event, true, this::back));
        selectMode(draft.mode);
    }

    Dialog dialog() { return sheet.dialog; }
    void show() { sheet.show(modes[draft.mode]); }

    private void header(String appName, Drawable art) {
        LinearLayout header = (LinearLayout) sheet.heading.getParent();
        sheet.heading.setLayoutParams(new LinearLayout.LayoutParams(-2, -1));
        sheet.heading.setTextSize(TypedValue.COMPLEX_UNIT_PX, 21 * ui.unit);
        sheet.heading.setTypeface(ui.navigationTypeface(true));
        LinearLayout.LayoutParams split = new LinearLayout.LayoutParams(Math.max(1, ui.px(1)), ui.px(20));
        split.leftMargin = split.rightMargin = ui.px(14);
        split.gravity = Gravity.CENTER_VERTICAL;
        header.addView(divider(), 1, split);
        if (art != null) {
            Drawable.ConstantState state = art.getConstantState();
            LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(ui.px(21), ui.px(21));
            icon.rightMargin = ui.px(6);
            icon.gravity = Gravity.CENTER_VERTICAL;
            header.addView(ui.icon(state == null ? art : state.newDrawable(ui.getResources()), 21), 2, icon);
        }
        TextView app = ui.muted(appName, 14);
        app.setTextColor(0xe6ffffff);
        app.setSingleLine();
        app.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams name = new LinearLayout.LayoutParams(0, -1, 1);
        name.rightMargin = ui.px(10);
        header.addView(app, header.indexOfChild(close), name);
        close.getLayoutParams().width = ui.px(51);
    }

    private View divider() {
        View line = new View(ui);
        line.setBackgroundColor(UiPalette.EDGE);
        return line;
    }

    private DesktopSettingsRow row(String title, String glyph, String tag, Runnable action) {
        DesktopSettingsRow row = new DesktopSettingsRow(ui, title, "", false);
        row.icon(new QuickControlIcon(glyph));
        row.setTag(tag);
        row.textSizes(14, 14);
        row.setOnClickListener(v -> action.run());
        if (!"child-extra".equals(tag)) row.tail("arrow");
        daily.addView(row, -1, ui.px(38));
        return row;
    }

    /** A custom choice keeps its value when focus moves between wheels. */
    private final class Duration {
        final LinearLayout column = ui.column();
        final TvOptionWheel wheel;
        final String title;
        final int[] presets;
        int minutes;
        View next;

        Duration(String title, String glyph, String tag, long value, int... presets) {
            this.title = title;
            this.presets = presets;
            minutes = (int) (value / MINUTE);
            column.setGravity(Gravity.CENTER);
            wheels.addView(column, new LinearLayout.LayoutParams(0, -1, 1));
            TextView label = ui.label(title, 14);
            QuickControlIcon icon = new QuickControlIcon(glyph);
            icon.setBounds(0, 0, ui.px(15), ui.px(15));
            label.setCompoundDrawables(icon, null, null, null);
            label.setCompoundDrawablePadding(ui.px(6));
            column.addView(label, -2, ui.px(24));
            wheel = new TvOptionWheel(ui, title, this::choose, index -> {
                if (index < presets.length) {
                    minutes = presets[index];
                    updateHint();
                }
            });
            wheel.setTag(tag);
            wheel.setOnFocusChangeListener((v, focused) -> { if (!focused) selectValue(); });
            column.addView(wheel, ui.px(136), ui.px(96));
            selectValue();
        }

        private int selectedIndex() {
            int index = 0;
            while (index < presets.length && presets[index] != minutes) index++;
            return index;
        }

        void selectValue() {
            wheel.setOptions(0, presets.length, selectedIndex(), i -> {
                if (i == presets.length) return selectedIndex() == i ? minutes + " 分钟" : "自定义";
                return presets[i] == 0 ? "不限" : presets[i] + " 分钟";
            }, true);
        }

        void navigate(View left, View right) {
            next = right;
            wheel.setHorizontalNavigation(left::requestFocusFromTouch, right::requestFocusFromTouch);
        }

        void choose() {
            if (wheel.value() == presets.length) editDuration(this);
            else next.requestFocusFromTouch();
        }
    }

    private void selectMode(int mode) {
        if (mode != draft.mode) {
            if (draft.mode == SINGLE) draft.limit = single.minutes * MINUTE;
            if (draft.mode == DAILY) draft.limit = limit.minutes * MINUTE;
            if (mode == SINGLE || mode == DAILY) {
                Duration total = mode == SINGLE ? single : limit;
                total.minutes = (int) (draft.limit / MINUTE);
                total.selectValue();
            }
        }
        draft.mode = mode;
        for (int i = 0; i < modes.length; i++) {
            modes[i].setSelected(mode == i);
            modes[i].setText(SettingsSelectionMark.label(MODES[i], mode == i, ui.unit));
            modes[i].setTypeface(ui.navigationTypeface(mode == i));
        }
        wheels.setVisibility(draft.limited() ? View.VISIBLE : View.GONE);
        watch.column.setVisibility(mode == DAILY ? View.VISIBLE : View.GONE);
        limit.column.setVisibility(mode == DAILY ? View.VISIBLE : View.GONE);
        single.column.setVisibility(mode == SINGLE ? View.VISIBLE : View.GONE);
        daily.setVisibility(mode == DAILY ? View.VISIBLE : View.GONE);
        dates.value(draft.repeatLabel());
        window.value(ChildModePanel.windowLabel(draft));
        extra.checked(draft.allowExtra);
        updateHint();
        updateBalance(target, current);
    }

    private void updateHint() {
        notice.setVisibility(View.GONE);
        boolean cycling = watch.minutes > 0;
        rest.column.setVisibility(draft.mode == DAILY && cycling ? View.VISIBLE : View.GONE);
        if (draft.mode == DAILY) {
            hint.setText(cycling ? "退出应用、待机或关机都算休息。连续满 " + rest.minutes + " 分钟，开始新一轮，今日已用时间保留。"
                    : "只限制每日总时长。设置每次观看时长后，可安排轮间休息。");
        } else {
            hint.setText(draft.mode == SINGLE ? "退出或重启后保留已用时长。用完后可由家长重新开始。" : "不限使用时长");
        }
        routeFocus();
    }

    void updateBalance(String pkg, ChildModePolicy.Rule rule) {
        if (!target.equals(pkg)) return;
        current = rule;
        String text = returnTo == null && rule.mode == draft.mode && rule.limited() ? ChildModePanel.usage(rule) : "";
        if (!text.contentEquals(balance.getText())) balance.setText(text);
    }

    private void toggleExtra() {
        draft.allowExtra = !draft.allowExtra;
        extra.checked(draft.allowExtra);
    }

    private View firstControl() {
        return draft.mode == DAILY ? watch.wheel : draft.mode == SINGLE ? single.wheel : save;
    }

    private void routeFocus() {
        View mode = modes[draft.mode];
        for (int i = 0; i < modes.length; i++) {
            arrows(modes[i], close, firstControl(), modes[(i + modes.length - 1) % modes.length], modes[(i + 1) % modes.length]);
        }
        arrows(close, close, mode, mode, close);
        single.navigate(mode, save);
        watch.navigate(mode, watch.minutes > 0 ? rest.wheel : limit.wheel);
        rest.navigate(watch.wheel, limit.wheel);
        limit.navigate(watch.minutes > 0 ? rest.wheel : watch.wheel, dates);
        arrows(dates, limit.wheel, window, limit.wheel, window);
        arrows(window, dates, extra, dates, extra);
        arrows(extra, window, save, window, save);
        footer(draft.mode == DAILY ? extra : draft.mode == SINGLE ? single.wheel : mode);
    }

    private void footer(View last) {
        arrows(cancel, last, cancel, last, save);
        arrows(save, last, save, cancel, save);
    }

    private void arrows(View button, View up, View down, View left, View right) {
        button.setOnKeyListener((v, key, event) -> {
            if (!KeyFeedback.direction(key)) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                View target = key == KeyEvent.KEYCODE_DPAD_UP ? up : key == KeyEvent.KEYCODE_DPAD_DOWN ? down
                        : key == KeyEvent.KEYCODE_DPAD_LEFT ? left : right;
                target.requestFocusFromTouch();
            }
            return true;
        });
    }

    private Button pill(String name, Runnable action) {
        Button button = ui.button(name, action);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(14));
        button.setSingleLine();
        button.setPadding(0, 0, 0, 0);
        button.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit, 999, 0x09ffffff));
        return button;
    }

    private void beginEditor(View source, String title) {
        returnTo = source;
        tabs.setVisibility(View.GONE);
        form.setVisibility(View.GONE);
        editor.setVisibility(View.VISIBLE);
        editor.addView(ui.center(title, 17), -1, ui.px(40));
        save.setText("完成");
        balance.setText("");
        notice.setVisibility(View.GONE);
        sheet.scroll.scrollTo(0, 0);
    }

    private void finishEditor() {
        editor.removeAllViews();
        editor.setVisibility(View.GONE);
        tabs.setVisibility(View.VISIBLE);
        form.setVisibility(View.VISIBLE);
        save.setText("保存");
        complete = null;
        selectMode(draft.mode);
        returnTo.requestFocusFromTouch();
        returnTo = null;
        updateBalance(target, current);
    }

    private void editDates() {
        beginEditor(dates, "重复日期");
        Button[] presets = new Button[DATES.length], days = new Button[DAYS.length];
        LinearLayout common = ui.row(), week = ui.row();
        editor.addView(common, -1, ui.px(38));
        ui.gap(editor, 16);
        editor.addView(week, -1, ui.px(38));
        for (int i = 0; i < presets.length; i++) {
            final int mask = MASKS[i];
            presets[i] = pill(DATES[i], () -> {
                for (int d = 0; d < days.length; d++) checkDay(days[d], d, (mask & 1 << d) != 0);
                notice.setVisibility(View.GONE);
            });
            common.addView(presets[i], equalCell(i));
        }
        for (int i = 0; i < days.length; i++) {
            int d = i;
            days[i] = pill(DAYS[i], () -> {
                checkDay(days[d], d, !days[d].isSelected());
                notice.setVisibility(View.GONE);
            });
            checkDay(days[d], d, (draft.repeatDays & 1 << d) != 0);
            days[i].setTag("child-repeat-day-" + i);
            week.addView(days[i], equalCell(i));
        }
        for (int i = 0; i < presets.length; i++)
            arrows(presets[i], close, days[i * 3], presets[Math.max(0, i-1)], presets[Math.min(2, i+1)]);
        for (int i = 0; i < days.length; i++)
            arrows(days[i], presets[(i+1)/3], save, days[Math.max(0, i-1)], days[Math.min(6, i+1)]);
        arrows(close, close, presets[0], presets[0], close);
        footer(days[days.length-1]);
        complete = () -> {
            int mask = 0;
            for (int i = 0; i < days.length; i++) if (days[i].isSelected()) mask |= 1 << i;
            if (mask == 0) {
                error("请至少选择一天");
                days[0].requestFocusFromTouch();
                return;
            }
            draft.repeatDays = mask;
            finishEditor();
        };
        presets[0].requestFocusFromTouch();
    }

    private void checkDay(Button day, int index, boolean checked) {
        day.setSelected(checked);
        day.setText(SettingsSelectionMark.label(DAYS[index], checked, ui.unit));
        day.setContentDescription(DAYS[index] + (checked ? "  已选" : "  未选"));
    }

    private LinearLayout.LayoutParams equalCell(int index) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        if (index > 0) params.leftMargin = ui.px(6);
        return params;
    }

    private TvOptionWheel clockWheel(LinearLayout row, String title, String tag, boolean hours, int value) {
        int index = row.getChildCount();
        TvOptionWheel wheel = new TvOptionWheel(ui, title, () -> {
            View next = row.getChildAt(index + 1);
            (next == null ? save : next).requestFocusFromTouch();
        }, i -> notice.setVisibility(View.GONE));
        wheel.setTag(tag);
        wheel.setOptions(0, hours ? 23 : 59, hours ? value / 60 : value % 60, i -> i + (hours ? " 小时" : " 分钟"), true);
        row.addView(wheel, equalCell(index));
        return wheel;
    }

    private void durationMinutes(TvOptionWheel wheel, int hours, int value) {
        int min = hours == 0 ? 1 : 0, max = hours == 24 ? 0 : 59;
        wheel.setOptions(min, max, Math.max(min, Math.min(max, value)), i -> i + " 分钟", true);
    }

    private void editDuration(Duration field) {
        beginEditor(field.wheel, field.title);
        LinearLayout row = ui.row();
        editor.addView(row, ui.px(285), ui.px(100));
        TvOptionWheel minutes = new TvOptionWheel(ui, "分钟", save::requestFocusFromTouch, value -> {});
        minutes.setTag("child-minutes");
        durationMinutes(minutes, field.minutes / 60, field.minutes % 60);
        TvOptionWheel hours = new TvOptionWheel(ui, "小时", minutes::requestFocusFromTouch,
                value -> durationMinutes(minutes, value, minutes.value()));
        hours.setTag("child-hours");
        hours.setOptions(0, 24, field.minutes / 60, i -> i + " 小时", false);
        row.addView(hours, equalCell(0));
        row.addView(minutes, equalCell(1));
        hours.setHorizontalNavigation(close::requestFocusFromTouch, minutes::requestFocusFromTouch);
        minutes.setHorizontalNavigation(hours::requestFocusFromTouch, save::requestFocusFromTouch);
        arrows(close, close, hours, hours, close);
        footer(minutes);
        complete = () -> {
            field.minutes = hours.value() * 60 + minutes.value();
            field.selectValue();
            finishEditor();
        };
        hours.requestFocusFromTouch();
    }

    private void editWindow() {
        beginEditor(window, "允许观看时段");
        boolean allDay = draft.startMinute == 0 && draft.endMinute == 0;
        int start = allDay ? 480 : draft.startMinute, end = allDay ? 1260 : draft.endMinute;
        DesktopSettingsRow unrestricted = new DesktopSettingsRow(ui, "全天", "clock", false);
        editor.addView(unrestricted, -1, ui.px(42));
        unrestricted.checked(allDay);
        LinearLayout labels = ui.row(), row = ui.row();
        editor.addView(labels, -1, ui.px(32));
        labels.addView(ui.center("开始时间", 14), equalCell(0));
        labels.addView(ui.center("结束时间", 14), equalCell(1));
        editor.addView(row, -1, ui.px(100));
        TvOptionWheel fromHour = clockWheel(row, "开始小时", "child-start-hours", true, start);
        TvOptionWheel fromMinute = clockWheel(row, "开始分钟", "child-start-minutes", false, start);
        TvOptionWheel toHour = clockWheel(row, "结束小时", "child-end-hours", true, end);
        TvOptionWheel toMinute = clockWheel(row, "结束分钟", "child-end-minutes", false, end);
        fromHour.setHorizontalNavigation(unrestricted::requestFocusFromTouch, fromMinute::requestFocusFromTouch);
        fromMinute.setHorizontalNavigation(fromHour::requestFocusFromTouch, toHour::requestFocusFromTouch);
        toHour.setHorizontalNavigation(fromMinute::requestFocusFromTouch, toMinute::requestFocusFromTouch);
        toMinute.setHorizontalNavigation(toHour::requestFocusFromTouch, save::requestFocusFromTouch);
        arrows(close, close, unrestricted, unrestricted, close);
        Runnable showHours = () -> {
            boolean active = !unrestricted.checked();
            row.setVisibility(active ? View.VISIBLE : View.GONE);
            labels.setVisibility(row.getVisibility());
            arrows(unrestricted, close, active ? fromHour : save, close, active ? fromHour : save);
            footer(active ? toMinute : unrestricted);
            notice.setVisibility(View.GONE);
        };
        unrestricted.setOnClickListener(v -> {
            unrestricted.checked(!unrestricted.checked());
            showHours.run();
            if (!unrestricted.checked()) fromHour.requestFocusFromTouch();
        });
        showHours.run();
        complete = () -> {
            int a = fromHour.value() * 60 + fromMinute.value(), b = toHour.value() * 60 + toMinute.value();
            if (!unrestricted.checked() && a >= b) {
                error("结束时间需晚于开始时间，请选择同一天内的时段");
                toHour.requestFocusFromTouch();
                return;
            }
            draft.startMinute = unrestricted.checked() ? 0 : a;
            draft.endMinute = unrestricted.checked() ? 0 : b;
            finishEditor();
        };
        unrestricted.requestFocusFromTouch();
    }

    private void cancel() {
        if (returnTo != null) finishEditor();
        else sheet.dialog.dismiss();
    }

    private void back() {
        if (returnTo == null && wheels.hasFocus()) modes[draft.mode].requestFocusFromTouch();
        else cancel();
    }

    private void save() {
        if (returnTo != null) {
            complete.run();
            return;
        }
        ChildModePolicy.Rule result = draft.mode == DAILY ? draft.copy() : initial.copy();
        result.mode = draft.mode;
        if (draft.mode == SINGLE) result.limit = single.minutes * MINUTE;
        if (draft.mode == DAILY) {
            result.limit = limit.minutes * MINUTE;
            result.roundLimit = watch.minutes * MINUTE;
            if (watch.minutes > 0) result.restDuration = rest.minutes * MINUTE;
        }
        String problem = saveRule.apply(result);
        if (problem != null) {
            error(problem);
            return;
        }
        sheet.dialog.dismiss();
        saved.accept(result);
    }

    private void error(String message) {
        notice.setText(message);
        notice.setVisibility(View.VISIBLE);
    }
}
