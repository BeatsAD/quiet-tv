package home.quiet.tv;

import android.graphics.*;
import android.view.View;
import android.view.ViewGroup;
import java.util.concurrent.ExecutorService;

/** Share one wallpaper crop across the row, keeping all samples in desktop coordinates. */
final class HomeHeaderGlass {
    private static final ExecutorService WORKER = SerialWorker.daemon("quiet-header-glass", 30);
    private final View row, root;
    private final QuickControlGlass.Capture capture;
    private final int[] origin = new int[2], location = new int[2];
    private final int padding;

    HomeHeaderGlass(View row, View root, DockBackdropDrawable.Background background, float unit) {
        this.row = row;
        this.root = root;
        capture = new QuickControlGlass.Capture(true, background, WORKER, this::invalidateRowChildren);
        padding = Math.round(8 * unit);
    }

    void invalidateBackdrop() {
        capture.invalidate();
    }

    private void invalidateRowChildren() {
        if (row instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) row;
            for (int i = 0; i < group.getChildCount(); i++) {
                group.getChildAt(i).invalidate();
            }
        }
        row.invalidate();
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
        int sharpWidth = Math.max(1, Math.round(960f * w / root.getWidth()));
        int diffuseWidth = Math.max(1, Math.round(320f * w / root.getWidth()));
        QuickControlGlass glass = capture.sample(x, y, w, h, sharpWidth, diffuseWidth);
        if (glass == null) return false;
        host.getLocationOnScreen(location);
        float hx = host.getScaleX(), hy = host.getScaleY();
        if (hx <= 0 || hy <= 0) return false;
        int dx = Math.round((x + (origin[0] - location[0]) / sx) / hx);
        int dy = Math.round((y + (origin[1] - location[1]) / sy) / hy);
        if (!glass.alignCrop(dx, dy, Math.round(w / hx), Math.round(h / hy))) return false;
        glass.draw(canvas, bounds, radius, unit, edge);
        return true;
    }
}
