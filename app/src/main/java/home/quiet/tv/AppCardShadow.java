package home.quiet.tv;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

/** Caches the focused card's blurred silhouette for drawing on any Canvas. */
final class AppCardShadow {
    private static final float MASK_SCALE = .5f;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF shadowBounds = new RectF();
    private final RectF sheenBounds = new RectF();
    private final RectF rimBounds = new RectF();
    private final Mask cardMask = new Mask();
    private final Mask coverMask = new Mask();
    private LinearGradient sheenGradient, rimGradient;

    AppCardShadow() {
        paint.setColor(0x9e000000);
        rimPaint.setStyle(Paint.Style.STROKE);
    }

    void draw(Canvas canvas, RectF card, float radius, Bitmap cover, RectF coverBounds, float unit) {
        if (card.isEmpty()) return;
        Mask mask = cover == null ? cardMask : coverMask;
        RectF silhouette = cover == null ? card : coverBounds;
        if (!mask.matches(silhouette, radius, cover, unit)) {
            mask.update(silhouette, radius, cover, unit);
        }
        float left = silhouette.left + mask.offset[0] / MASK_SCALE;
        float baseTop = silhouette.top + mask.offset[1] / MASK_SCALE;
        float width = mask.bitmap.getWidth() / MASK_SCALE;
        float height = mask.bitmap.getHeight() / MASK_SCALE;

        paint.setAlpha(0x48);
        shadowBounds.set(left, baseTop + 1.8f * unit, left + width, baseTop + 1.8f * unit + height);
        canvas.drawBitmap(mask.bitmap, null, shadowBounds, paint);

        paint.setAlpha(0x9e);
        shadowBounds.set(left, baseTop + 6.5f * unit, left + width, baseTop + 6.5f * unit + height);
        canvas.drawBitmap(mask.bitmap, null, shadowBounds, paint);
    }

    void drawFocusSheen(Canvas canvas, RectF card, float radius, float unit) {
        if (card.isEmpty()) return;
        if (!sheenBounds.equals(card) || sheenGradient == null || rimGradient == null) {
            sheenBounds.set(card);
            sheenGradient = new LinearGradient(
                    card.left, card.top, card.left, card.top + card.height() * 0.42f,
                    0x30ffffff, 0x00ffffff, Shader.TileMode.CLAMP);
            rimGradient = new LinearGradient(
                    card.left, card.top, card.left, card.bottom,
                    0x60ffffff, 0x14ffffff, Shader.TileMode.CLAMP);
        }
        sheenPaint.setShader(sheenGradient);
        SurfaceCorners.draw(canvas, card, radius, radius, sheenPaint);

        float stroke = Math.max(1f, 0.9f * unit);
        rimPaint.setStrokeWidth(stroke);
        rimPaint.setShader(rimGradient);
        rimBounds.set(card);
        rimBounds.inset(stroke / 2f, stroke / 2f);
        float rimRadius = Math.max(0f, radius - stroke / 2f);
        SurfaceCorners.draw(canvas, rimBounds, rimRadius, rimRadius, rimPaint);
    }

    private static final class CachedMask {
        final Bitmap bitmap;
        final int[] offset;
        CachedMask(Bitmap bitmap, int[] offset) { this.bitmap = bitmap; this.offset = offset; }
    }
    private static final android.util.LruCache<String, CachedMask> CACHE = new android.util.LruCache<>(16);

    private static final class Mask {
        private final RectF silhouetteBounds = new RectF();
        private final int[] offset = new int[2];
        private Bitmap bitmap;
        private Bitmap cover;
        private float radius;
        private float unit;

        boolean matches(RectF silhouette, float radius, Bitmap cover, float unit) {
            return bitmap != null && this.cover == cover && this.radius == radius
                    && this.unit == unit && silhouetteBounds.equals(silhouette);
        }

        void update(RectF silhouette, float radius, Bitmap cover, float unit) {
            silhouetteBounds.set(silhouette);
            this.radius = radius;
            this.cover = cover;
            this.unit = unit;

            int width = Math.max(1, (int) Math.ceil(silhouette.width() * MASK_SCALE));
            int height = Math.max(1, (int) Math.ceil(silhouette.height() * MASK_SCALE));
            String cacheKey = cover == null ? (width + "x" + height + ":" + Float.floatToRawIntBits(radius) + ":" + Float.floatToRawIntBits(unit)) : null;
            if (cacheKey != null) {
                CachedMask cached = CACHE.get(cacheKey);
                if (cached != null && !cached.bitmap.isRecycled()) {
                    bitmap = cached.bitmap;
                    offset[0] = cached.offset[0];
                    offset[1] = cached.offset[1];
                    return;
                }
            }
            Bitmap alpha = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8);
            Canvas maskCanvas = new Canvas(alpha);
            maskCanvas.scale(MASK_SCALE, MASK_SCALE);
            RectF bounds = new RectF(0, 0, silhouette.width(), silhouette.height());
            Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            // Contained covers can have their own shape and transparent padding.
            if (cover == null) SurfaceCorners.draw(maskCanvas, bounds, radius, radius, maskPaint);
            else maskCanvas.drawBitmap(cover, null, bounds, maskPaint);

            // Blur on a bitmap so the shadow works on older hardware-accelerated Canvas versions.
            maskPaint.setMaskFilter(new BlurMaskFilter(7.5f * unit * MASK_SCALE, BlurMaskFilter.Blur.NORMAL));
            bitmap = alpha.extractAlpha(maskPaint, offset);
            alpha.recycle();
            if (cacheKey != null && bitmap != null) CACHE.put(cacheKey, new CachedMask(bitmap, new int[]{offset[0], offset[1]}));
        }
    }
}
