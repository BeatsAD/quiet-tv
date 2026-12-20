package home.quiet.tv;

import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/** Each field is one D-pad stop. Left/right adjust, up/down move, OK advances. */
final class TvTimeStepper {
    final LinearLayout hour, minute;
    private final ManagementUi ui;
    private final TextView hourUnit, minuteUnit;
    private final Runnable changed;
    private int value;

    TvTimeStepper(ManagementUi ui, LinearLayout parent, Runnable changed) {
        this.ui = ui;
        this.changed = changed;
        hour = field(parent, true);
        hourUnit = ui.label("", 14);
        parent.addView(hourUnit);
        minute = field(parent, false);
        minuteUnit = ui.label(ui.tr(" 分钟", " min"), 14);
        parent.addView(minuteUnit);
    }

    int value() { return value; }

    void set(int minutes, boolean clock) {
        value = minutes;
        hourUnit.setText(clock ? " : " : ui.tr(" 小时 ", " h "));
        minuteUnit.setVisibility(clock ? View.GONE : View.VISIBLE);
        render();
    }

    void navigate(Runnable before, Runnable after) {
        wire(hour, before, minute::requestFocusFromTouch);
        wire(minute, hour::requestFocusFromTouch, after);
    }

    private void wire(LinearLayout field, Runnable up, Runnable down) {
        field.setOnClickListener(v -> down.run());
        field.setOnKeyListener((v, key, event) -> {
            if (!KeyFeedback.direction(key)) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (key == KeyEvent.KEYCODE_DPAD_UP) up.run();
                else if (key == KeyEvent.KEYCODE_DPAD_DOWN) down.run();
                else adjust(field == hour, key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            }
            return true;
        });
    }

    private LinearLayout field(LinearLayout parent, boolean hours) {
        LinearLayout row = ui.row();
        row.setPadding(ui.px(1), 0, ui.px(3), 0);
        ui.focusable(row, 9);
        row.setFocusableInTouchMode(true);
        SettingsTouchClick.attach(row);
        parent.addView(row, -2, ui.px(44));
        for (int d = -1; d <= 1; d++) {
            final int direction = d;
            TextView text = ui.label(d == 0 ? "" : d < 0 ? "‹" : "›", d == 0 ? 15 : 21);
            text.setGravity(Gravity.CENTER);
            text.setDuplicateParentStateEnabled(true);
            text.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));
            if (direction != 0) {
                text.setOnClickListener(v -> { row.requestFocusFromTouch(); adjust(hours, direction); });
                text.setFocusable(false);
                text.setContentDescription(direction < 0 ? ui.tr("减少", "Decrease") : ui.tr("增加", "Increase"));
            }
            row.addView(text, ui.px(d == 0 ? 30 : 27), -1);
        }
        return row;
    }

    private void adjust(boolean hours, int delta) {
        if (hours) value = (value / 60 + delta + 24) % 24 * 60 + value % 60;
        else value = value / 60 * 60 + (value % 60 + delta + 60) % 60;
        render();
        if (changed != null) changed.run();
    }

    private void render() {
        ((TextView)hour.getChildAt(1)).setText(String.format(Locale.US, "%02d", value / 60));
        ((TextView)minute.getChildAt(1)).setText(String.format(Locale.US, "%02d", value % 60));
        hour.setContentDescription(String.format(Locale.US, ui.tr("%d 时", "Hour %d"), value / 60));
        minute.setContentDescription(String.format(Locale.US, ui.tr("%d 分", "Minute %d"), value % 60));
    }
}
