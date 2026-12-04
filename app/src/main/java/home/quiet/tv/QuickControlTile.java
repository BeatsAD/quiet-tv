package home.quiet.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.Region;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import androidx.core.view.ViewCompat;

/** The live grid and settings preview use the same artwork and switch sizing. */
final class QuickControlTile extends LinearLayout implements GlassStyle.Listener {
    private final int artworkSize;
    private final ImageView artwork;
    private final GlassStyle glassStyle;
    private final QuickControlIcon icon;
    private final DesktopSettingsRow.Toggle toggle;
    private boolean hasToggleState;

    QuickControlTile(Context context, String id, int artworkSize) {
        super(context);
        this.artworkSize = artworkSize;
        glassStyle = GlassStyle.get(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setClipChildren(false);
        setClipToPadding(false);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        artwork = new ImageView(context);
        ViewCompat.setImportantForAccessibility(artwork, ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);

        if (QuickControlStore.toggle(id)) {
            icon = null;
            toggle = new DesktopSettingsRow.Toggle(glassStyle, false, false, true, false, true);
            artwork.setImageDrawable(toggle);
            // The lens can extend around its track without changing the icon row or label position.
            FrameLayout slot = new FrameLayout(context);
            slot.setClipChildren(false);
            slot.setClipToPadding(false);
            slot.addView(artwork, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));
            addView(slot, new LayoutParams(LayoutParams.MATCH_PARENT, artworkSize));
            sizeToggle();
        } else {
            toggle = null;
            icon = new QuickControlIcon(QuickControlPreviewView.glyph(id));
            icon.color(UiPalette.TEXT);
            artwork.setImageDrawable(icon);
            addView(artwork, new LayoutParams(artworkSize, artworkSize));
        }
    }

    private void sizeToggle() {
        boolean liquid = glassStyle.mode() == GlassStyle.Mode.LIQUID;
        float scale = artworkSize / (liquid ? 28f : 24f);
        int width = Math.round(scale * (liquid ? LiquidSwitchLens.WIDTH : 44));
        int height = liquid ? Math.round(scale * LiquidSwitchLens.HEIGHT) : artworkSize;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) artwork.getLayoutParams();
        if (params.width == width && params.height == height) return;
        params.width = width;
        params.height = height;
        artwork.setLayoutParams(params);
    }

    void checked(boolean on, boolean available) {
        toggle.update(on, toggle.focused, available, hasToggleState && UiMotion.enabled(this));
        hasToggleState = true;
    }

    void drawInk(int color, boolean focused) {
        if (icon != null) {
            icon.color(color);
            icon.setFocused(focused);
        } else {
            toggle.update(toggle.on, color != UiPalette.TEXT, toggle.enabled, false);
        }
    }

    void excludeSwitchFromInkMask(Canvas canvas, ViewGroup ancestor, Rect bounds) {
        if (toggle == null) return;
        // The switch keeps its native colors when the white focus surface passes over it.
        View slot = (View) artwork.getParent();
        slot.getDrawingRect(bounds);
        bounds.inset(0, -artworkSize / 6);
        ancestor.offsetDescendantRectToMyCoords(slot, bounds);
        canvas.clipRect(bounds, Region.Op.DIFFERENCE);
    }

    @Override public void setPressed(boolean pressed) {
        boolean changed = pressed != isPressed();
        super.setPressed(pressed);
        if (!changed) return;
        UiMotion.scale(this, pressed && !SettingsFocusMotion.reduced() ? .985f : 1f, pressed ? 80 : 120);
        if (toggle != null && toggle.enabled && UiMotion.enabled(this)) toggle.pressed(pressed);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (toggle == null) return;
        glassStyle.observe(this);
        sizeToggle();
    }

    @Override protected void onDetachedFromWindow() {
        if (toggle != null) {
            glassStyle.forget(this);
            toggle.finish();
        }
        super.onDetachedFromWindow();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused && toggle != null) toggle.finish();
    }

    @Override public void glassChanged(boolean samplingChanged) {
        toggle.finish();
        sizeToggle();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (toggle == null || !toggle.enabled || !isClickable()) return;
        info.setClassName(Switch.class.getName());
        info.setCheckable(true);
        info.setChecked(toggle.on);
    }
}
