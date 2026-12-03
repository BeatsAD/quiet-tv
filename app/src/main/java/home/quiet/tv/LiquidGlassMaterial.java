package home.quiet.tv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;

/** A thin, translucent film with a soft spectral rim and two opposing reflections. */
final class LiquidGlassMaterial {
    static final int TRANSLUCENT_CONTROL = 0xae2f3033;
    static final int TRANSLUCENT_PANEL = 0xc7292a2e;
    static final int LIQUID_CONTROL = 0xa6354151;
    static final int QUICK_PANEL_TINT = 0x78131b25;
    static final int LIQUID_PANEL = 0xe6374652;
    static final int LIQUID_PAGE_FALLBACK = 0xff1d2025;
    static final int CONTROL_BODY = 0xc2e7eff5;
    static final int CONTROL_FOCUS = 0xedf7fcff;
    static final int CONTROL_ACTIVE = 0xdf9ce4b2;
    private static final int[] SPECTRUM = {
            0x67b4daf7, 0x72edbfef, 0x68b5e5d0, 0x76ffe1b4, 0x7cc0dbfc, 0x67b4daf7
    };
    private static final float[] SPECTRUM_STOPS = {0f, .18f, .37f, .60f, .81f, 1f};
    private static final int[] REFLECTION = {0xc9ffffff, 0x9cffffff, 0x00ffffff, 0x00ffffff, 0x8cffffff, 0xc9ffffff};
    private static final float[] REFLECTION_STOPS = {0f, .12f, .31f, .69f, .88f, 1f};

    // Compress bright scenery enough for white settings text while letting its colors show through.
    static final ColorMatrixColorFilter BACKDROP_TONE = new ColorMatrixColorFilter(new float[]{
            .27f,0,0,0,22,
            0,.27f,0,0,25,
            0,0,.27f,0,31,
            0,0,0,1,0
    });

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rimBounds = new RectF();
    private final RectF shaderBounds = new RectF();
    private final Path rimPath = new Path();
    private final Matrix reflectionMatrix = new Matrix();
    private final Matrix spectrumMatrix = new Matrix();
    private final SweepGradient spectrum = new SweepGradient(0, 0, SPECTRUM, SPECTRUM_STOPS);
    private final LinearGradient reflection = new LinearGradient(0, 0, 1, 1, REFLECTION, REFLECTION_STOPS, Shader.TileMode.CLAMP);

    void drawBody(Canvas canvas, RectF area, float radius, int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        SurfaceCorners.draw(canvas, area, radius, radius, paint);
    }

    void drawRim(Canvas canvas, RectF area, Path outline, float radius, float unit) {
        drawRim(canvas, area, outline, radius, unit, false);
    }

    void drawRim(Canvas canvas, RectF area, Path outline, float radius, float unit, boolean clear) {
        drawRim(canvas, area, outline, radius, unit, clear ? 0x85111c27 : Color.WHITE, clear ? null : spectrum);
    }

    void drawReflection(Canvas canvas, RectF area, float radius, float unit) {
        drawReflection(canvas, area, null, radius, unit);
    }

    void drawReflection(Canvas canvas, RectF area, Path outline, float radius, float unit) {
        drawRim(canvas, area, outline, radius, unit, Color.TRANSPARENT, null);
    }

    private void drawRim(Canvas canvas, RectF area, Path outline, float radius, float unit, int rimColor, Shader rimShader) {
        if (area.isEmpty()) return;
        if (!shaderBounds.equals(area)) {
            shaderBounds.set(area);
            spectrumMatrix.setTranslate(area.centerX(), area.centerY());
            spectrum.setLocalMatrix(spectrumMatrix);
            reflectionMatrix.setScale(area.width(), area.height());
            reflectionMatrix.postTranslate(area.left, area.top);
            reflection.setLocalMatrix(reflectionMatrix);
        }
        float width = Math.max(.75f, .95f * unit);
        Path shape = outline;
        if (shape == null) {
            rimBounds.set(area);
            rimBounds.inset(width / 2, width / 2);
            if (rimBounds.isEmpty()) return;
            SurfaceCorners.path(rimPath, rimBounds, Math.max(0, radius - width / 2));
            shape = rimPath;
        }
        paint.setStyle(Paint.Style.STROKE);
        if (rimColor != Color.TRANSPARENT) {
            paint.setStrokeWidth(width);
            paint.setColor(rimColor);
            paint.setShader(rimShader);
            canvas.drawPath(shape, paint);
        }
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(width * .68f);
        paint.setShader(reflection);
        canvas.drawPath(shape, paint);
        paint.setShader(null);
    }

    void drawFocus(Canvas canvas, RectF area, float radius, float unit) {
        float width = Math.max(1f, 1.4f * unit);
        SurfaceCorners.artworkEdge(canvas, area, radius, width * 2, 0xcc17232d, paint, rimBounds);
        SurfaceCorners.artworkEdge(canvas, area, radius, width, Color.WHITE, paint, rimBounds);
    }
}
