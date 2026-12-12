package home.quiet.tv;

import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Share one wallpaper crop across the row, keeping all samples in desktop coordinates. */
final class HomeHeaderGlass {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final View row, root;
    private final DockBackdropDrawable.Background background;
    private final QuickControlGlass glass = QuickControlGlass.header();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int[] origin = new int[2], location = new int[2];
    private final Paint sampler = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final int padding;
    private Bitmap crop;
    private Canvas capture;
    private int left, top, width, height;
    private int sourceVersion = 1, preparedVersion = 0, generation = 0;
    private boolean busy, pending;

    HomeHeaderGlass(View row, View root, DockBackdropDrawable.Background background, float unit) {
        this.row = row;
        this.root = root;
        this.background = background;
        padding = Math.round(8 * unit);
    }

    void invalidateBackdrop() {
        ++sourceVersion;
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
        boolean needUpdate = preparedVersion != sourceVersion || x != left || y != top || w != width || h != height;
        if (!glass.hasSource() || needUpdate) {
            int sharpWidth = Math.max(1, Math.round(960f * w / root.getWidth()));
            int sharpHeight = Math.max(1, Math.round(sharpWidth * (h / (float) w)));
            int diffuseWidth = Math.max(1, Math.round(320f * w / root.getWidth()));
            boolean lens = GlassStyle.refracting(GlassStyle.Mode.LIQUID);
            if (!glass.hasSource()) {
                if (busy) {
                    pending = true;
                    left = x; top = y; width = w; height = h;
                } else {
                    drawCrop(sharpWidth, sharpHeight, x, y, w, h);
                    left = x; top = y; width = w; height = h;
                    final int targetVersion = sourceVersion;
                    final int gen = ++generation;
                    Bitmap snapshot = null;
                    try {
                        snapshot = crop.copy(Bitmap.Config.ARGB_8888, false);
                    } catch (OutOfMemoryError ignored) {
                    }
                    if (snapshot != null) {
                        busy = true;
                        pending = false;
                        final Bitmap source = snapshot;
                        WORKER.execute(() -> {
                            QuickControlGlass.Prepared prepared = QuickControlGlass.prepare(source, lens, diffuseWidth, false, true);
                            main.post(() -> {
                                busy = false;
                                if (gen == generation) {
                                    glass.applyPrepared(prepared);
                                    preparedVersion = targetVersion;
                                    invalidateRowChildren();
                                }
                                if (pending || preparedVersion != sourceVersion) {
                                    pending = false;
                                    invalidateRowChildren();
                                }
                            });
                        });
                    }
                }
                return false;
            } else if (busy) {
                pending = true;
                left = x; top = y; width = w; height = h;
            } else {
                drawCrop(sharpWidth, sharpHeight, x, y, w, h);
                left = x; top = y; width = w; height = h;
                final int targetVersion = sourceVersion;
                final int gen = ++generation;
                Bitmap snapshot = null;
                try {
                    snapshot = crop.copy(Bitmap.Config.ARGB_8888, false);
                } catch (OutOfMemoryError ignored) {
                }
                if (snapshot != null) {
                    busy = true;
                    pending = false;
                    final Bitmap source = snapshot;
                    WORKER.execute(() -> {
                        QuickControlGlass.Prepared prepared = QuickControlGlass.prepare(source, lens, diffuseWidth, false, true);
                        main.post(() -> {
                            busy = false;
                            if (gen == generation) {
                                glass.applyPrepared(prepared);
                                preparedVersion = targetVersion;
                                invalidateRowChildren();
                            }
                            if (pending || preparedVersion != sourceVersion) {
                                pending = false;
                                invalidateRowChildren();
                            }
                        });
                    });
                }
            }
        }
        host.getLocationOnScreen(location);
        float hx = host.getScaleX(), hy = host.getScaleY();
        int dx = Math.round((left + (origin[0] - location[0]) / sx) / hx);
        int dy = Math.round((top + (origin[1] - location[1]) / sy) / hy);
        if (!glass.alignCrop(host, dx, dy, Math.round(w / hx), Math.round(h / hy))) return false;
        glass.draw(canvas, bounds, radius, unit, edge);
        return true;
    }

    private void drawCrop(int sharpWidth, int sharpHeight, int x, int y, int w, int h) {
        if (crop == null || crop.getWidth() != sharpWidth || crop.getHeight() != sharpHeight) {
            crop = Bitmap.createBitmap(sharpWidth, sharpHeight, Bitmap.Config.ARGB_8888);
            capture = new Canvas(crop);
        }
        int save = capture.save();
        capture.drawColor(Color.BLACK);
        capture.scale(sharpWidth / (float) w, sharpHeight / (float) h);
        capture.translate(-x, -y);
        background.draw(capture, sampler);
        capture.restoreToCount(save);
    }
}
