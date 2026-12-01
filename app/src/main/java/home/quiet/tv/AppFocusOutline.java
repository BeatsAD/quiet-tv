package home.quiet.tv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/** Single white focus ring separated from the artwork by the visible background. */
final class AppFocusOutline {
    private static final float GAP = 4;
    private static final float STROKE = 3;
    private static final float LABEL_GAP = GAP + STROKE + 3;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF outline = new RectF();

    static float labelGap(float normal, boolean enabled) {
        return enabled ? Math.max(normal, LABEL_GAP) : normal;
    }

    void draw(Canvas canvas, RectF card, float radius, float unit) {
        float outset = (GAP + STROKE / 2) * unit;
        outline.set(card);
        outline.inset(-outset, -outset);
        float corner = radius + outset;

        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(STROKE * unit);
        SurfaceCorners.draw(canvas, outline, corner, corner, paint);
    }
}
