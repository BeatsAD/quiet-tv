package home.quiet.tv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Region;

/** Single white focus ring separated from the artwork by the visible background. */
final class AppFocusOutline {
    private static final float GAP = 4;
    private static final float STROKE = 3;
    private static final float LABEL_GAP = GAP + STROKE + 3;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF outline = new RectF();
    private final Matrix folderTransform = new Matrix();
    private final Path folderBack = new Path(), folderFront = new Path(), gapMask = new Path();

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

    void drawFolder(Canvas canvas, RectF card, AppFolderArtwork.Shape shape, float unit) {
        if(!folderTransform.setRectToRect(shape.frame, card, Matrix.ScaleToFit.FILL))return;
        shape.back.transform(folderTransform, folderBack);
        boolean tabbed=shape!=AppFolderArtwork.Shape.CIRCLE;
        if(tabbed)shape.front.transform(folderTransform, folderFront);

        int save=canvas.save();
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(2 * GAP * unit);
        // Exclude the two expanded parts before drawing, leaving one ring around their union.
        paint.getFillPath(folderBack, gapMask);
        canvas.clipPath(gapMask, Region.Op.DIFFERENCE);
        if(tabbed){
            paint.getFillPath(folderFront, gapMask);
            canvas.clipPath(gapMask, Region.Op.DIFFERENCE);
        }
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(2 * (GAP + STROKE) * unit);
        canvas.drawPath(folderBack, paint);
        if(tabbed)canvas.drawPath(folderFront, paint);
        canvas.restoreToCount(save);
    }
}
