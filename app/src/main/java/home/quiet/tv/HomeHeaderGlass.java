package home.quiet.tv;

import android.graphics.*;
import android.view.View;

/** Share one wallpaper crop across the row, keeping all samples in desktop coordinates. */
final class HomeHeaderGlass {
    private final View row, root;
    private final DockBackdropDrawable.Background background;
    private final QuickControlGlass glass = new QuickControlGlass(null, null);
    private final int[] origin = new int[2], location = new int[2];
    private final Paint sampler = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final int padding;
    private Bitmap crop;
    private Canvas capture;
    private long frame = Long.MIN_VALUE;
    private int left, top, width, height;

    HomeHeaderGlass(View row, View root, DockBackdropDrawable.Background background, float unit) {
        this.row = row;
        this.root = root;
        this.background = background;
        padding = Math.round(8 * unit);
    }

    boolean draw(Canvas canvas, View host, RectF bounds, float radius, float unit,
                 LiquidGlassLens edge) {
        if (root.getWidth() < 1 || row.getWidth() < 1 || row.getHeight() < 1) return false;
        root.getLocationOnScreen(origin);
        row.getLocationOnScreen(location);
        float sx = root.getScaleX(), sy = root.getScaleY();
        if (sx <= 0 || sy <= 0) return false;
        int x = Math.round((location[0] - origin[0]) / sx) - padding;
        int y = Math.round((location[1] - origin[1]) / sy) - padding;
        int w = row.getWidth() + 2 * padding, h = row.getHeight() + 2 * padding;
        long now = row.getDrawingTime();
        if (frame != now || x != left || y != top || w != width || h != height) {
            int sharpWidth = Math.max(1, Math.round(960f * w / root.getWidth()));
            int sharpHeight = Math.max(1, Math.round(sharpWidth * (h / (float)w)));
            if (crop == null || crop.getWidth() != sharpWidth || crop.getHeight() != sharpHeight) {
                crop = Bitmap.createBitmap(sharpWidth, sharpHeight, Bitmap.Config.ARGB_8888);
                capture = new Canvas(crop);
            }
            int save = capture.save();
            capture.drawColor(Color.BLACK);
            capture.scale(sharpWidth / (float)w, sharpHeight / (float)h);
            capture.translate(-x,-y);
            background.draw(capture,sampler);
            capture.restoreToCount(save);
            glass.source(crop, GlassStyle.refracting(GlassStyle.Mode.LIQUID),
                    Math.max(1, Math.round(320f * w / root.getWidth())));
            frame = now; left = x; top = y; width = w; height = h;
        }
        host.getLocationOnScreen(location);
        float hx = host.getScaleX(), hy = host.getScaleY();
        int dx = Math.round((left + (origin[0]-location[0])/sx)/hx);
        int dy = Math.round((top + (origin[1]-location[1])/sy)/hy);
        if (!glass.alignCrop(host, dx, dy, Math.round(w/hx), Math.round(h/hy))) return false;
        // Keep header glyphs white. Only bright areas of the glass need contrast support.
        glass.drawReadable(canvas, bounds, null, radius, unit, edge, false);
        return true;
    }
}
