package home.quiet.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** Shared by the quick panel, its preview, and the desktop settings sliders. */
final class QuickControlSliderGlass {
    private static final float HALF = 14, INSET = 22;
    private final float scale;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rail = new RectF();
    private LiquidSwitchMotion motion;
    private Bitmap lens;
    private int[] pixels;
    private float lastProgress, lastSize;
    private int lastWidth, lastHeight, lastInk;
    private boolean lastEnabled;

    QuickControlSliderGlass(float scale) { this.scale = scale; }

    static int paddingForThumb(int halfWidth) { return Math.round(halfWidth * INSET / HALF); }

    private float inset(int width) { return Math.min(width / 2f, Math.round(INSET * scale)); }

    float progressAt(float x, int width) {
        float start = inset(width), travel = width - 2f * start;
        return travel > 0 ? clamp((x - start) / travel) : 0f;
    }

    void key(View view, KeyEvent event) {
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)
            pressed(view, event.getAction() == KeyEvent.ACTION_DOWN);
    }

    void touch(View view, MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) pressed(view, true);
        else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) pressed(view, false);
    }

    private void pressed(View view, boolean down) {
        if (!GlassStyle.liquidActive() || !view.isEnabled() || !UiMotion.enabled(view)) {
            reset();
            return;
        }
        if (motion == null) motion = new LiquidSwitchMotion(false, view::invalidate);
        motion.sliderPressed(down);
    }

    void reset() {
        if (motion != null) motion.finish(false);
        motion = null;
    }

    void draw(Canvas canvas, int width, int height, float progress, int ink, boolean enabled) {
        if (width <= 0 || height <= 0) return;
        progress = clamp(progress);
        float size = enabled && motion != null ? motion.size() : 0;
        float start = inset(width), x = start + (width - 2 * start) * progress;
        float y = height / 2f, r = 3 * HALF * scale / 19;
        boolean light = ink == Color.BLACK || ink == UiPalette.INK;
        int empty = light ? 0x43787880 : 0x55c5c5ce;
        int blue = light ? UiPalette.SLIDER_PROGRESS_FOCUSED : UiPalette.SLIDER_PROGRESS;
        if (!enabled) blue = ColorUtils.setAlphaComponent(blue, 105);
        rail.set(start - HALF * scale, y - r, width - start + HALF * scale, y + r);

        // Only rasterize the small patch under the lens. The two exposed rail segments
        // use native round rects and never show through the refracted patch a second time.
        int w = Math.round(52 * scale), h = Math.min(height, Math.round(32 * scale));
        int left = Math.round(x - w / 2f), top = (height - h) / 2;
        segment(canvas, 0, left, height, r, blue);
        segment(canvas, left + w, width, height, r, empty);
        boolean resized = lens == null || lens.getWidth() != w || lens.getHeight() != h;
        if (resized) {
            lens = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            pixels = new int[w * h];
        }
        if (resized || lastWidth != width || lastHeight != height || lastProgress != progress
                || lastSize != size || lastInk != ink || lastEnabled != enabled) {
            lastWidth = width;
            lastHeight = height;
            lastProgress = progress;
            lastSize = size;
            lastInk = ink;
            lastEnabled = enabled;
            render(left, top, x, y, r, blue, empty, progress, size, enabled);
            lens.setPixels(pixels, 0, w, 0, 0, w, h);
        }
        canvas.drawBitmap(lens, left, top, null);
    }

    private void segment(Canvas canvas, int left, int right, int height, float radius, int color) {
        if (right <= left) return;
        int save = canvas.save();
        canvas.clipRect(left, 0, right, height);
        paint.setColor(color);
        canvas.drawRoundRect(rail, radius, radius, paint);
        canvas.restoreToCount(save);
    }

    private static float clamp(float t) { return Math.max(0, Math.min(1, t)); }
    private static float length(float x, float y) { return (float) Math.sqrt(x * x + y * y); }

    private int track(float x, float y, float end, float r, int blue, int empty, float aa) {
        float cap = Math.max(0, Math.max(rail.left + r - x, x - rail.right + r));
        float cover = clamp(.5f + (r - length(cap, y)) / aa);
        if (cover == 0) return 0;
        float filled = clamp(.5f + (r - length(Math.max(0, x - end + r), y)) / aa);
        int color = ColorUtils.blendARGB(empty, blue, filled);
        return ColorUtils.setAlphaComponent(color, Math.round(Color.alpha(color) * cover));
    }

    private void render(int left, int top, float x, float y, float r, int blue, int empty,
                        float progress, float size, boolean enabled) {
        float half = HALF * scale * (1 + .45f * size), radius = half * 13 / 19;
        float unit = radius / 12;
        int w = lens.getWidth(), h = lens.getHeight();
        for (int j = 0, i = 0; j < h; j++) {
            float dy = top + j + .5f - y;
            for (int k = 0; k < w; k++, i++) {
                float px = left + k + .5f, dx = px - x;
                float cap = Math.max(0, Math.abs(dx) - half + radius);
                float depth = radius - length(cap, dy);
                float shadow = clamp(1 + (radius - length(cap, dy - unit)) / (2.4f * unit));
                int base = track(px, dy, x, r, blue, empty, 1);
                base = LiquidSwitchLens.over(base, 0x142146, .22f * shadow * shadow);
                float coverage = clamp(.5f + depth);
                if (coverage == 0) {
                    pixels[i] = base;
                    continue;
                }
                // The rail fans out where it meets either curved wall of the bubble.
                float rim = clamp(1 - depth / (radius * .39f));
                float side = clamp(1.65f * cap / radius);
                float bend = 1 - .86f * rim * rim * side;
                int glass = track(x + dx * (.85f + .3f * rim), dy * bend, x, r, blue, empty, 1 + rim);
                pixels[i] = LiquidSwitchLens.shade(base, glass, dx / unit, dy / unit, half / unit,
                        12, cap / unit, depth / unit, rim, coverage, progress, size, 1 / unit, enabled);
            }
        }
    }
}
