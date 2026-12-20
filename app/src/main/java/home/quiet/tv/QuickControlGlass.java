package home.quiet.tv;

import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import java.util.concurrent.Executor;
import android.view.View;

/** A single desktop sample supplies the panel and all the cards that scroll across it. */
final class QuickControlGlass {
    private final QuickControlCards cards;
    private final View settingsStage;
    private final boolean page, header;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final int[] origin = new int[2], position = new int[2];
    private Bitmap sharp, soft, bevel;
    private BitmapShader softShader, sharpShader;
    private QuickGlassContrast contrast;
    private QuickGlassOptics optics;
    private boolean meshOnly;
    private final Matrix sharpMatrix = new Matrix();
    // The quick panel is already toned. Keep only 40% of the additional
    // card shading so smooth wallpaper does not look embossed.
    private static final ColorMatrixColorFilter CARD_TONE = cardTone(1f);
    private static final ColorMatrixColorFilter QUICK_CARD_TONE = cardTone(.4f);

    private static ColorMatrixColorFilter cardTone(float strength) {
        // Subtract the same luminance offset from all channels to preserve hue.
        float r=-.051f*strength, g=-.172f*strength, b=-.017f*strength, lift=10*strength;
        return new ColorMatrixColorFilter(new float[]{
            1+r,g,b,0,lift, r,1+g,b,0,lift, r,g,1+b,0,lift, 0,0,0,1,0
        });
    }

    private boolean refracting, prepared;
    private int generation;
    private int width, height, left, top;
    private boolean aligned;

    QuickControlGlass(QuickControlCards cards, View settingsStage) {
        this(cards, settingsStage, false, false);
    }

    static QuickControlGlass settings(View stage) {
        return new QuickControlGlass(null, stage, true, false);
    }

    private QuickControlGlass(QuickControlCards cards, View settingsStage, boolean page, boolean header) {
        this.cards = cards;
        this.settingsStage = settingsStage;
        this.page = page;
        this.header = header;
    }

    void source(Bitmap bitmap, boolean lens) {
        if (!matches(bitmap, lens, false)) applyPrepared(prepare(bitmap, lens));
    }

    // The owning page has already blurred and exposed this frame.
    void preparedSource(Bitmap bitmap, boolean lens) {
        if (matches(bitmap, lens, true)) return;
        if (bitmap != null && bitmap.isRecycled()) bitmap = null;
        applyPrepared(new Prepared(bitmap, bitmap, null, lens, true, bitmap == null ? 0 : bitmap.getGenerationId()));
    }

    private boolean matches(Bitmap bitmap, boolean lens, boolean ready) {
        return sharp == bitmap && refracting == lens && prepared == ready &&
                (bitmap == null || !bitmap.isRecycled() && generation == bitmap.getGenerationId());
    }

    static final class Prepared {
        final Bitmap sharp, soft, bevel;
        final boolean refracting, prepared;
        final int generation;

        Prepared(Bitmap sharp, Bitmap soft, Bitmap bevel, boolean refracting, boolean prepared, int generation) {
            this.sharp = sharp;
            this.soft = soft;
            this.bevel = bevel;
            this.refracting = refracting;
            this.prepared = prepared;
            this.generation = generation;
        }

        // Only for captures that have never been published to a view.
        void discard() {
            if (sharp != null) sharp.recycle();
            if (soft != null && soft != sharp) soft.recycle();
            if (bevel != null) bevel.recycle();
        }
    }

    Prepared prepare(Bitmap source, boolean lens) {
        return prepare(source, lens, page ? 160 : 320, page, header);
    }

    static Prepared prepare(Bitmap source, boolean lens, int diffuseWidth, boolean page, boolean header) {
        if (source == null || source.isRecycled()) return new Prepared(null, null, null, lens, false, 0);
        int gen = source.getGenerationId();
        try {
            Bitmap soft = diffuse(source, diffuseWidth);
            QuickGlassContrast.soften(soft, page, header);
            Bitmap bevel = lens && !page ? QuickGlassContrast.bevel(source, null, header) : null;
            return new Prepared(source, soft, bevel, lens, false, gen);
        } catch (OutOfMemoryError error) {
            DiagnosticLog.info("home.quick.glass_sample_unavailable", "using translucent fill");
            return new Prepared(source, null, null, lens, false, gen);
        }
    }

    boolean hasSource() {
        return softShader != null && sharpShader != null && sharp != null && !sharp.isRecycled();
    }

    void applyPrepared(Prepared next) {
        refracting = next.refracting;
        prepared = next.prepared;
        generation = next.generation;
        aligned = false;
        sharp = next.sharp;
        soft = next.soft;
        bevel = next.bevel;
        contrast = null;
        softShader = sharpShader = null;
        if (sharp != null && !sharp.isRecycled() && soft != null && !soft.isRecycled()) {
            try {
                sharpShader = new BitmapShader(bevel != null ? bevel : sharp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                softShader = new BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    QuickGlassOptics.filter(sharpShader);
                    QuickGlassOptics.filter(softShader);
                }
            } catch (OutOfMemoryError error) {
                softShader = sharpShader = null;
                soft = null;
                DiagnosticLog.info("home.quick.glass_sample_unavailable", "using translucent fill");
            }
        }
        if (cards != null) cards.glassFrameChanged(sharp == null);
    }

    // Header and desktop each own one filter job. New invalidations never draw into
    // a bitmap used by the worker. The next draw samples the latest position.
    static final class Capture {
        private final QuickControlGlass glass;
        private final DockBackdropDrawable.Background background;
        private final Executor worker;
        private final Runnable redraw;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Paint sampler = new Paint(Paint.FILTER_BITMAP_FLAG);
        private int left, top, width, height, resolution, diffusion;
        private boolean dirty = true, busy;
        private volatile boolean closed;

        Capture(boolean header, DockBackdropDrawable.Background background, Executor worker, Runnable redraw) {
            glass = new QuickControlGlass(null, null, false, header);
            this.background = background;
            this.worker = worker;
            this.redraw = redraw;
        }

        void invalidate() { dirty = true; }
        void close() { closed = true; }

        QuickControlGlass sample(int x, int y, int w, int h, int sharpWidth, int diffuseWidth) {
            if (closed) return null;
            if (!busy && (dirty || left != x || top != y || width != w || height != h ||
                    resolution != sharpWidth || diffusion != diffuseWidth)) {
                int pixelsHigh = Math.max(1, Math.round(sharpWidth * (h / (float) w)));
                Bitmap frame;
                try {
                    frame = Bitmap.createBitmap(sharpWidth, pixelsHigh, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(frame);
                    canvas.drawColor(Color.BLACK);
                    canvas.scale(sharpWidth / (float) w, pixelsHigh / (float) h);
                    canvas.translate(-x, -y);
                    background.draw(canvas, sampler);
                } catch (OutOfMemoryError error) {
                    return glass.hasSource() ? glass : null;
                }
                left = x; top = y; width = w; height = h;
                resolution = sharpWidth; diffusion = diffuseWidth;
                dirty = false;
                busy = true;
                boolean lens = GlassStyle.refracting(GlassStyle.Mode.LIQUID);
                worker.execute(() -> {
                    if (closed) { frame.recycle(); return; }
                    Prepared next = prepare(frame, lens, diffuseWidth, false, glass.header);
                    main.post(() -> {
                        if (closed) { next.discard(); return; }
                        busy = false;
                        if (next.soft == null) next.discard();
                        else glass.applyPrepared(next);
                        redraw.run();
                    });
                });
            }
            return glass.hasSource() ? glass : null;
        }
    }

    // Four bilinear samples form a small low-pass filter. Prepare it once per source frame.
    private static Bitmap diffuse(Bitmap source, int targetWidth) {
        int w = Math.min(targetWidth, source.getWidth());
        int h = Math.max(1, Math.round(w * (source.getHeight() / (float) source.getWidth())));
        Bitmap result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        BitmapShader shader = new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Paint sampler = new Paint(Paint.FILTER_BITMAP_FLAG);
        sampler.setShader(shader);
        Matrix transform = new Matrix();
        float offset = .60f * w / targetWidth;
        for (int tap = 0; tap < 4; tap++) {
            transform.setScale(w / (float) source.getWidth(), h / (float) source.getHeight());
            transform.postTranslate(tap % 2 == 0 ? -offset : offset, tap < 2 ? -offset : offset);
            shader.setLocalMatrix(transform);
            sampler.setAlpha(Math.round(255f / (tap + 1)));
            canvas.drawRect(0, 0, w, h, sampler);
        }
        return result;
    }

    boolean align(View view) {
        if (!hasSource()) return false;
        int w, h;
        if (settingsStage == null) {
            DisplayMetrics metrics = view.getResources().getDisplayMetrics();
            w = metrics.widthPixels;
            h = metrics.heightPixels;
        } else {
            settingsStage.getLocationOnScreen(origin);
            w = settingsStage.getWidth();
            h = settingsStage.getHeight();
        }
        view.getLocationOnScreen(position);
        return alignCrop(origin[0] - position[0], origin[1] - position[1], w, h);
    }

    boolean alignCrop(int xOffset, int yOffset, int regionWidth, int regionHeight) {
        if (!hasSource() || regionWidth < 1 || regionHeight < 1) return false;
        if (aligned && xOffset == left && yOffset == top && regionWidth == width && regionHeight == height) return true;
        aligned = true;
        left = xOffset; top = yOffset; width = regionWidth; height = regionHeight;
        float scale = Math.max(width / (float) soft.getWidth(), height / (float) soft.getHeight());
        matrix.setScale(scale, scale);
        float x = left + (width-soft.getWidth()*scale)/2;
        float y = top + (height-soft.getHeight()*scale)/2;
        matrix.postTranslate(x,y);
        if (contrast != null) contrast.align(matrix);
        float sharpScale=Math.max(width/(float)sharp.getWidth(),height/(float)sharp.getHeight());
        sharpMatrix.setScale(sharpScale,sharpScale);
        sharpMatrix.postTranslate(left+(width-sharp.getWidth()*sharpScale)/2,top+(height-sharp.getHeight()*sharpScale)/2);
        sharpShader.setLocalMatrix(sharpMatrix);
        softShader.setLocalMatrix(matrix);
        return true;
    }

    Bitmap diffusedBackdrop() {
        return soft;
    }

    // Settings bevels must sample the visible page, never the sharp wallpaper.
    void drawDiffusedEdge(Canvas canvas, RectF bounds, float radius, float unit, LiquidGlassLens edge) {
        if (refracting && canvas.isHardwareAccelerated()) {
            edge.draw(canvas, soft, bounds, radius, unit, left, top, width, height, 255);
        }
    }

    void draw(Canvas canvas, RectF bounds, float radius, float unit, LiquidGlassLens edge) {
        drawBody(canvas,bounds,radius,unit,edge,false);
    }

    void drawCard(Canvas canvas, RectF bounds, float radius, float unit, LiquidGlassLens edge) {
        drawBody(canvas,bounds,radius,unit,edge,true);
    }

    private void drawBody(Canvas canvas, RectF bounds, float radius, float unit, LiquidGlassLens edge, boolean card) {
        paint.setColorFilter(card ? (cards == null ? CARD_TONE : QUICK_CARD_TONE) : null);
        paint.setColor(Color.WHITE);
        paint.setAlpha(255);
        paint.setShader(softShader);
        SurfaceCorners.draw(canvas, bounds, radius, radius, paint);
        paint.setShader(null);
        paint.setColorFilter(null);
        if (edge != null && refracting && canvas.isHardwareAccelerated()) {
            if (prepared || page) {
                drawDiffusedEdge(canvas,bounds,radius,unit,edge);
                return;
            }
            if(android.os.Build.VERSION.SDK_INT>=33 && !meshOnly) {
                try {
                    if(optics==null) optics=new QuickGlassOptics();
                    optics.draw(canvas,bounds,radius,unit,sharpShader,edge.surface);
                    return;
                } catch (IllegalArgumentException | IllegalStateException unsupported) {
                    meshOnly=true;
                    DiagnosticLog.info("home.quick.glass_shader", "using mesh lens");
                }
            }
            if (bevel != null && !bevel.isRecycled()) {
                edge.draw(canvas,bevel,bounds,radius,unit,left,top,width,height,255);
            }
        }
    }

    // Explicit light sheets still need a minimum brightness behind their dark ink.
    void drawReadable(Canvas canvas, RectF bounds, Path outline, float radius, float unit,
                      LiquidGlassLens edge, boolean darkInk) {
        if (outline == null) {
            draw(canvas, bounds, radius, unit, edge);
        } else {
            paint.setColor(Color.WHITE);
            paint.setShader(softShader);
            canvas.drawPath(outline, paint);
            paint.setShader(null);
        }
        if (darkInk && contrast == null) {
            contrast = new QuickGlassContrast(soft);
            contrast.align(matrix);
        }
        if (darkInk)
            contrast.support(canvas, bounds, outline, radius);
    }
}
