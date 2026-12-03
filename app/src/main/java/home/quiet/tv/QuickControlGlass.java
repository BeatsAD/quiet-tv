package home.quiet.tv;

import android.graphics.*;
import android.util.DisplayMetrics;
import android.view.View;

/** A single desktop sample supplies the panel and all the cards that scroll across it. */
final class QuickControlGlass {
    private final QuickControlCards cards;
    private final View settingsStage;
    private final float blurWidthFraction;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final int[] origin = new int[2], position = new int[2];
    private Bitmap sharp, soft;
    private BitmapShader softShader, sharpShader;
    private QuickGlassContrast contrast;
    private QuickGlassOptics optics;
    private boolean meshOnly;
    private final Matrix sharpMatrix = new Matrix();
    // A neutral compression gently lifts shadows and attenuates highlights without a dark veil.
    private static final ColorMatrixColorFilter BODY_TONE = new ColorMatrixColorFilter(new float[]{
        .85f,0,0,0,18, 0,.85f,0,0,18, 0,0,.85f,0,18, 0,0,0,1,0
    });
    private boolean refracting;
    private int generation;
    private int width, height, left, top;

    QuickControlGlass(QuickControlCards cards, View settingsStage) {
        this(cards, settingsStage, 0);
    }

    static QuickControlGlass settings(View stage) {
        return new QuickControlGlass(null, stage, 1f / 40);
    }

    private QuickControlGlass(QuickControlCards cards, View settingsStage, float blurWidthFraction) {
        this.cards = cards;
        this.settingsStage = settingsStage;
        this.blurWidthFraction = blurWidthFraction;
    }

    void source(Bitmap bitmap, boolean lens) {
        source(bitmap, lens, blurWidthFraction > 0 ? 160 : 320);
    }

    void source(Bitmap bitmap, boolean lens, int diffuseWidth) {
        int next = bitmap == null || bitmap.isRecycled() ? 0 : bitmap.getGenerationId();
        if (sharp == bitmap && generation == next && refracting == lens) return;
        refracting = lens;
        if (sharp != bitmap || generation != next) {
            generation = next;
            sharp = bitmap;
            soft = null;
            softShader = null;
            sharpShader = null;
            if (bitmap != null && !bitmap.isRecycled()) {
                try {
                    soft = diffuse(bitmap, diffuseWidth);
                    if (blurWidthFraction > 0) {
                        SettingsSheetBackdrop.gaussian(soft, soft.getWidth() * blurWidthFraction);
                    }
                    if (contrast == null || !contrast.fits(soft)) {
                        contrast = new QuickGlassContrast(soft, blurWidthFraction > 0);
                    }
                    else contrast.update(soft, blurWidthFraction > 0);
                    sharpShader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    softShader = new BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    if(android.os.Build.VERSION.SDK_INT>=33){
                        QuickGlassOptics.filter(sharpShader);
                        QuickGlassOptics.filter(softShader);
                    }
                } catch (OutOfMemoryError error) {
                    soft = null;
                    DiagnosticLog.info("home.quick.glass_sample_unavailable", "using translucent fill");
                }
            }else contrast=null;
        }
        if (cards != null) cards.glassFrameChanged(bitmap == null);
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
        sampler.setColorFilter(BODY_TONE);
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
        if (soft == null || sharp == null || sharp.isRecycled()) return false;
        if (settingsStage == null) {
            DisplayMetrics metrics = view.getResources().getDisplayMetrics();
            width = metrics.widthPixels;
            height = metrics.heightPixels;
        } else {
            settingsStage.getLocationOnScreen(origin);
            width = settingsStage.getWidth();
            height = settingsStage.getHeight();
        }
        if (width <= 0 || height <= 0) return false;
        view.getLocationOnScreen(position);
        left = origin[0] - position[0];
        top = origin[1] - position[1];
        return alignRegion(left, top, width, height);
    }

    boolean alignCrop(View view, int xOffset, int yOffset, int regionWidth, int regionHeight) {
        view.getLocationOnScreen(position);
        return alignRegion(xOffset, yOffset, regionWidth, regionHeight);
    }

    private boolean alignRegion(int xOffset, int yOffset, int regionWidth, int regionHeight) {
        if (soft == null || sharp == null || sharp.isRecycled() || regionWidth < 1 || regionHeight < 1) return false;
        left = xOffset; top = yOffset; width = regionWidth; height = regionHeight;
        float scale = Math.max(width / (float) soft.getWidth(), height / (float) soft.getHeight());
        matrix.setScale(scale, scale);
        float x = left + (width-soft.getWidth()*scale)/2;
        float y = top + (height-soft.getHeight()*scale)/2;
        matrix.postTranslate(x,y);
        contrast.align(matrix,scale,x,y);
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

    // Settings cards transmit the page underneath. Only their narrow bevel needs resampling.
    void drawDiffusedEdge(Canvas canvas, RectF bounds, float radius, float unit, LiquidGlassLens edge) {
        if (refracting && canvas.isHardwareAccelerated()) {
            edge.draw(canvas, soft, bounds, radius, unit, left, top, width, height, 255);
        }
    }

    void draw(Canvas canvas, RectF bounds, float radius, float unit, LiquidGlassLens edge) {
        paint.setColor(Color.WHITE);
        paint.setAlpha(255);
        paint.setShader(softShader);
        SurfaceCorners.draw(canvas, bounds, radius, radius, paint);
        paint.setShader(null);
        if (edge != null && refracting && canvas.isHardwareAccelerated()) {
            if (blurWidthFraction > 0) {
                drawDiffusedEdge(canvas,bounds,radius,unit,edge);
                return;
            }
            if(android.os.Build.VERSION.SDK_INT>=33 && !meshOnly) {
                try {
                    if(optics==null) optics=new QuickGlassOptics();
                    optics.draw(canvas,bounds,radius,unit,sharpShader);
                    return;
                } catch (IllegalArgumentException | IllegalStateException unsupported) {
                    meshOnly=true;
                    DiagnosticLog.info("home.quick.glass_shader", "using mesh lens");
                }
            }
            edge.draw(canvas,sharp,bounds,radius,unit,left,top,width,height,255);
        }
    }

    // Menus, folder captions and settings rows already carry stateful or semantic ink.
    // Correct only backdrop pixels that would wash out their foreground.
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
        contrast.support(canvas, bounds, outline, radius, darkInk);
    }

    void updateHeadings(){cards.updateHeadings();}
    void restoreHeadings(){cards.restoreHeadings();}

    int chooseInk(QuickGlassContrast.Ink ink) {
        return contrast.chooseInk(ink,position[0],position[1]);
    }
}
