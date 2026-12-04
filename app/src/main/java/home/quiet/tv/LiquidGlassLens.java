package home.quiet.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.LightingColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Shader;

/** Textured rings follow the continuous outline of a glass surface. */
final class LiquidGlassLens {
    private static final float[] DEPTH = {0f, .06f, .19f, .42f, .72f, 1f};

    enum Surface {
        DOCK(13, 1.65f, 5, 400, 230, 255),
        PANEL(8, 1.65f, 7, 260, 184, 188),
        SETTINGS(5, 1.55f, 7, 260, 160, 190),
        CONTROL(6, 1.55f, 3, 64, 184, 150),
        QUICK_CARD(12, 1.8f, 4, 340, 0, 255),
        CLEAR_PANEL(12, 1.8f, 4, 340, 0, 255),
        CLEAR_CONTROL(8, 1.8f, 2, 80, 0, 255);

        final float bevel, refraction, step;
        final int maxSteps, highlight, sampleAlpha;

        // Narrow the visible transition without reducing how far the lens bends the scene.
        float transmissionWidth(float band) {
            return this == QUICK_CARD ? band * .5f : band;
        }

        Surface(float bevel, float refraction, float step, int maxSteps, int highlight, int sampleAlpha) {
            this.bevel = bevel;
            this.refraction = refraction;
            this.step = step;
            this.maxSteps = maxSteps;
            this.highlight = highlight;
            this.sampleAlpha = sampleAlpha;
        }
    }

    final Surface surface;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final PathMeasure perimeter = new PathMeasure();
    private final RectF area = new RectF();
    private final float[] point = new float[2], tangent = new float[2];
    private float[] vertices, samplePoints, uv;
    private short[] indices;
    private int[] glints;
    private int[] transmission;
    private float width, height, radius;
    private float textureScale, textureLeft, textureTop;
    private Bitmap texture;
    private BitmapShader shader;
    private LinearGradient tint;
    private LightingColorFilter dim;
    private int light = 255;

    LiquidGlassLens(Surface surface) {
        this.surface = surface;
    }

    void draw(Canvas canvas, Bitmap backdrop, RectF bounds, float corner, float unit,
              float screenLeft, float screenTop, int screenWidth, int screenHeight, int brightness) {
        float w = bounds.width(), h = bounds.height();
        if (w <= 0 || h <= 0 || screenWidth <= 0 || screenHeight <= 0) return;
        if (width != w || height != h || radius != corner) buildOutline(w, h, corner, unit);
        if (texture != backdrop) {
            texture = backdrop;
            shader = new BitmapShader(texture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        }
        float scale = Math.max(screenWidth / (float)texture.getWidth(), screenHeight / (float)texture.getHeight());
        float left = screenLeft - bounds.left + (screenWidth - texture.getWidth() * scale) / 2;
        float top = screenTop - bounds.top + (screenHeight - texture.getHeight() * scale) / 2;
        if (textureScale != scale || textureLeft != left || textureTop != top) {
            for (int i = 0; i < uv.length; i += 2) {
                uv[i] = (samplePoints[i] - left) / scale;
                uv[i + 1] = (samplePoints[i + 1] - top) / scale;
            }
            textureScale = scale;
            textureLeft = left;
            textureTop = top;
        }
        int save = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        // Sample only the bevel. The caller provides the surface fill and foreground.
        if (light != brightness) {
            light = brightness;
            dim = light == 255 ? null : new LightingColorFilter(Color.rgb(light, light, light), 0);
        }
        paint.setColor(Color.WHITE);
        paint.setColorFilter(dim);
        paint.setShader(shader);
        paint.setAlpha(surface.sampleAlpha);
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, vertices.length, vertices, 0, uv, 0,
                transmission, 0, indices, 0, indices.length, paint);
        paint.setAlpha(255);
        paint.setColorFilter(null);
        if (surface == Surface.DOCK) {
            paint.setShader(tint);
            canvas.drawPath(path, paint);
            paint.setShader(null);
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, vertices.length, vertices, 0, null, 0,
                    glints, 0, indices, 0, indices.length, paint);
        }
        paint.setShader(null);
        canvas.restoreToCount(save);
    }

    private void buildOutline(float w, float h, float corner, float unit) {
        width = w;
        height = h;
        radius = corner;
        textureScale = 0;
        area.set(0, 0, w, h);
        SurfaceCorners.path(path, area, corner);
        perimeter.setPath(path, true);
        float length = perimeter.getLength();
        int steps = Math.max(24, Math.min(surface.maxSteps, (int)Math.ceil(length / (surface.step * unit))));
        if (surface == Surface.DOCK) steps = Math.max(32, steps);
        int rings = DEPTH.length;
        if (vertices == null || vertices.length != steps * rings * 2) {
            vertices = new float[steps * rings * 2];
            samplePoints = new float[vertices.length];
            uv = new float[vertices.length];
            if (surface == Surface.DOCK) glints = new int[steps * rings];
            else transmission = new int[steps * rings];
            indices = new short[steps * (rings - 1) * 6];
        }
        float band = Math.min(surface.bevel * unit, Math.min(corner * .76f, h * .2f));
        float transmissionWidth = surface.transmissionWidth(band);
        boolean panel = surface == Surface.CLEAR_PANEL || surface == Surface.QUICK_CARD;
        boolean clear = surface == Surface.CLEAR_CONTROL || panel;
        int index = 0;
        for (int i = 0; i < steps; i++) {
            perimeter.getPosTan(i * length / steps, point, tangent);
            // The outline runs clockwise in screen coordinates. Its left normal points inward.
            float nx = -tangent[1], ny = tangent[0];
            float vertical = Math.abs(ny);
            float glow = .03f + (ny > 0 ? .54f : .49f) * vertical * vertical * (float)Math.sqrt(vertical);
            for (int j = 0; j < rings; j++) {
                int v = i * rings + j, offset = v * 2;
                float depth = DEPTH[j], inward = transmissionWidth * depth;
                // Prismal's circleMapRealistic: strongest refraction at grazing incidence.
                float edge = 1 - depth;
                float curve = clear ? edge * edge : 1 - (float)Math.sqrt(1 - edge * edge);
                // Broad panel and card edges keep a visible bend through the middle of the bevel.
                if (panel) curve = edge;
                float bend = surface.refraction * band * curve;
                vertices[offset] = point[0] + nx * inward;
                vertices[offset + 1] = point[1] + ny * inward;
                samplePoints[offset] = vertices[offset] + nx * bend;
                samplePoints[offset + 1] = vertices[offset + 1] + ny * bend;
                float gleam = Math.max(0, 1 - depth / .19f);
                if (surface == Surface.DOCK) {
                    glints[v] = Color.argb(Math.round(glow * gleam * surface.highlight), 255, 255, 255);
                } else {
                    // Feather the sampled pixels into the flat centre so the bevel reads as one film.
                    float opacity = clear ? 1 - depth * depth * (3 - 2 * depth) : edge * edge;
                    // Triangles have a hard silhouette. Fade the sampled ring across the outer pixel.
                    if (clear) opacity *= Math.min(1f, inward);
                    transmission[v] = Color.argb(Math.round(255 * opacity), 255, 255, 255);
                }
                if (j == rings - 1) continue;
                int next = ((i + 1) % steps) * rings + j;
                indices[index++] = (short)v;
                indices[index++] = (short)next;
                indices[index++] = (short)(v + 1);
                indices[index++] = (short)(v + 1);
                indices[index++] = (short)next;
                indices[index++] = (short)(next + 1);
            }
        }
        // The lower band sits behind app labels. Keep the upper surface clear.
        if (surface == Surface.DOCK) {
            tint = new LinearGradient(0, 0, 0, h, new int[]{0x19eff5ff, 0x14121a24, 0x890b1018},
                    new float[]{0, .56f, 1}, Shader.TileMode.CLAMP);
        }
    }
}
