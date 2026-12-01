package home.quiet.tv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/** A white outline edged in dark gray for contrast against both artwork and wallpaper. */
final class AppFocusOutline {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF outline = new RectF();

    void draw(Canvas canvas, RectF card, float radius, float unit) {
        float outset = 2.5f * unit;
        outline.set(card);
        outline.inset(-outset, -outset);
        float corner = radius + outset;

        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0xff17191e);
        paint.setStrokeWidth(5 * unit);
        SurfaceCorners.draw(canvas, outline, corner, corner, paint);
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(3 * unit);
        SurfaceCorners.draw(canvas, outline, corner, corner, paint);
    }
}
