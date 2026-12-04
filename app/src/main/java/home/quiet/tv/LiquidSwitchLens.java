package home.quiet.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import androidx.core.graphics.ColorUtils;

/** A small local lens over the switch track. The transparent surroundings show the actual row. */
final class LiquidSwitchLens {
    // Allow the raised lens and its shadow to extend beyond both ends of the 64 x 28 track.
    static final int WIDTH = 92, HEIGHT = 56, MARGIN = 14;
    private static final int[] FILM = {0xffffc287, 0xff83edff, 0xfff1a6ee, 0xff95dfff, 0xffffdc88};
    private Bitmap image;
    private int[] pixels;
    private float lastPosition, lastSize, lastWidthScale, lastHeightScale;
    private int lastOff;
    private boolean lastEnabled;

    void draw(Canvas canvas, Rect bounds, float position, float size, float widthScale,
              float heightScale, boolean focused, boolean enabled) {
        int w = bounds.width(), h = bounds.height();
        if (w == 0 || h == 0) return;
        int off = focused ? 0x43787880 : 0x46b5b5bd;
        boolean resized = image == null || image.getWidth() != w || image.getHeight() != h;
        if (resized) {
            image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            pixels = new int[w * h];
        }
        if (resized || position != lastPosition || size != lastSize
                || widthScale != lastWidthScale || heightScale != lastHeightScale
                || off != lastOff || enabled != lastEnabled) {
            lastPosition = position;
            lastSize = size;
            lastWidthScale = widthScale;
            lastHeightScale = heightScale;
            lastOff = off;
            lastEnabled = enabled;
            render(w, h, position, size, widthScale, heightScale, off, enabled);
            image.setPixels(pixels, 0, w, 0, 0, w, h);
        }
        canvas.drawBitmap(image, null, bounds, null);
    }

    private static float clamp(float t) { return Math.max(0, Math.min(1, t)); }
    private static float length(float x, float y) { return (float) Math.sqrt(x * x + y * y); }
    private static float square(float x) { return x * x; }

    static int over(int base, int rgb, float opacity) {
        int a = Math.round(255 * clamp(opacity));
        if (a == 0) return base;
        return ColorUtils.compositeColors((rgb & 0xffffff) | (a << 24), base);
    }

    private static int filmColor(float phase) {
        float t = clamp(.5f + .37f * phase) * (FILM.length - 1);
        int index = Math.min((int) t, FILM.length - 2);
        return ColorUtils.blendARGB(FILM[index], FILM[index + 1], t - index);
    }

    // Signed distance to the rounded track and the advancing green cap.
    private static int track(float x, float y, float fill, int off, float aa) {
        float d = length(Math.max(0, Math.abs(x) - 18), y) - 14;
        float cover = clamp(.5f - d / aa);
        if (cover == 0) return 0;
        float green = fill;
        if (fill > 0 && fill < 1) {
            float end = 64 * fill - 32;
            float inset = 14 - (float) Math.sqrt(Math.max(0, 196 - y * y));
            green = clamp(.5f + (end - x - inset * (1 - Math.abs(2 * fill - 1))) / aa);
        }
        int color = over(off, UiPalette.SWITCH_ON, green);
        return ColorUtils.setAlphaComponent(color, Math.round(Color.alpha(color) * cover));
    }

    private void render(int w, int h, float position, float size, float widthScale,
                        float heightScale, int off, boolean enabled) {
        float aa = (float) HEIGHT / h, fill = clamp(position);
        float cx = (position - .5f) * 22;
        float radius = 12 * heightScale;
        float half = 19 * widthScale, straight = half - radius;
        for (int j = 0, i = 0; j < h; j++) {
            float y = (j + .5f) * HEIGHT / h - HEIGHT / 2f;
            for (int k = 0; k < w; k++, i++) {
                float x = (k + .5f) * WIDTH / w - WIDTH / 2f;
                float dx = x - cx, cap = Math.max(0, Math.abs(dx) - straight);
                float depth = radius - length(cap, y);
                int base = track(x, y, fill, off, aa);
                float shadow = radius - length(cap, y - 1 - size);
                base = over(base, 0x182134, (.08f + .11f * size) * square(clamp(1 + shadow / (3 + size))));
                float coverage = clamp(.5f + depth / aa);
                if (coverage == 0) {
                    pixels[i] = base;
                    continue;
                }

                // Magnify the centre. At grazing angles the film folds the local track back
                // into a narrow reflected band. No desktop capture or wallpaper sampling.
                float rim = clamp(1 - depth / (radius * .39f));
                float bend = .79f - .49f * rim * rim + .97f * rim * rim * rim * rim;
                int glass = track(cx + dx * bend, y * bend, fill, off, aa * (1 + 2 * rim));
                pixels[i] = shade(base, glass, dx, y, half, radius, depth, rim, coverage,
                        position, size, aa, enabled);
            }
        }
    }

    // Both controls refract their own track, then use the same film and moving reflections.
    static int shade(int base, int glass, float dx, float y, float half, float radius,
                     float depth, float rim, float coverage, float position,
                     float size, float aa, boolean enabled) {
        float u = dx / half, v = y / radius;
        glass = over(glass, 0xdaf6ff, .075f + .055f * (1 - v));
        glass = over(glass, 0x163450, .105f * rim * (1 - rim) * 4);
        // The colored film follows the capsule as it swells.
        if (rim > 0) {
            float phase = u + .52f * v + .32f * size + .26f * position + .38f * rim;
            glass = over(glass, filmColor(phase), .49f * rim * rim);
            // The straight track-facing edges have vertical normals. The caps fade
            // continuously towards their horizontal tips, including during a press.
            float vertical = clamp(Math.abs(y) / (radius - depth));
            float facing = vertical * vertical * (float)Math.sqrt(vertical);
            float edge = clamp(.5f + (.65f - depth) / aa);
            float light = .035f * edge + facing * (.48f * edge + .22f * rim * rim);
            glass = over(glass, 0xffffff, y < 0 ? light : .9f * light);
        }
        if (!enabled) glass = over(glass, 0x8997a1, .42f);
        if (coverage == 1) return glass;
        // Interpolate coverage in premultiplied space to avoid dark transparent edges.
        float front = Color.alpha(glass) * coverage;
        float alpha = front + Color.alpha(base) * (1 - coverage);
        int mixed = ColorUtils.blendARGB(base, glass, front / alpha);
        return ColorUtils.setAlphaComponent(mixed, Math.round(alpha));
    }
}
