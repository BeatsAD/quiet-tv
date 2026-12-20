package home.quiet.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

/** Transparent foreground in 1920 x 1080 design coordinates. HOME always owns the background. */
final class HolidayScene {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Placement placement=new Placement();
    private final Bitmap[] pictures;
    private final HolidayMotion motion;
    private final Bitmap motionFrame;
    private final Canvas motionCanvas;
    private final Rect skyBounds=new Rect(0,0,1920,754);
    private final HolidayTheme theme;
    private final String title;
    private final Rect lettering;
    private final StaticLayout message;
    private final float titleSize,center;

    @SuppressWarnings("deprecation")
    HolidayScene(HolidaySettings.Greeting greeting,HolidayOverlay.Media media){
        pictures=media.pictures;
        theme=greeting.theme;
        motionFrame=media.motion;
        motion=motionFrame==null?null:new HolidayMotion(theme,pictures);
        motionCanvas=motionFrame==null?null:new Canvas(motionFrame);
        title=greeting.text;
        center=pictures==null?960:title.length()>=5?864:873;
        boolean stockTitle=pictures!=null&&title.equals(theme.title);
        boolean stockWish=stockTitle&&greeting.wish.equals(theme.wish);
        // The lower line starts at y=546. A custom wish must never inherit the stock wish.
        lettering=stockTitle?new Rect(0,0,605,stockWish?357:225):null;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create("serif",Typeface.BOLD));
        paint.setTextSize(90);
        titleSize=Math.min(90,90*(pictures==null?990:550)/Math.max(1,paint.measureText(title)));
        StaticLayout layout=null;
        if(!stockWish&&!greeting.wish.isEmpty()){
            TextPaint text=new TextPaint(Paint.ANTI_ALIAS_FLAG);
            text.setColor(0xfffff2d9);text.setShadowLayer(9,0,4,0xe0040a14);
            text.setTypeface(Typeface.SERIF);
            for(int size=32;size>=16;size--){
                text.setTextSize(size);
                layout=new StaticLayout(greeting.wish,text,pictures==null?930:540,Layout.Alignment.ALIGN_CENTER,1,0,false);
                if(layout.getHeight()<=126)break;
            }
        }
        message=layout;

        if(motionCanvas!=null)motionCanvas.scale(.5f,.5f);
    }

    boolean animated(){return motion!=null;}
    int still(){return animated()?theme.still:HolidayOverlay.DURATION/2;}

    // Fit the whole foreground to the viewport, independent of the clock, quote and app row.
    static final class Placement {
        float x,y,scale;
        int textOffset;
        void measure(int width,int height,boolean gallery){
            scale=Math.min(width/1920f,height/1080f);
            x=(width-1920*scale)*.5f;
            y=(height-1080*scale)*.5f;
            // In Gallery the lettering balances the illustration on either side of the clock.
            textOffset=gallery?-440:0;
        }
    }

    void draw(Canvas canvas,int width,int height,int elapsed,HomeHeaderView header){
        header.placeGreeting(placement,width,height);
        draw(canvas,placement,elapsed);
    }

    void draw(Canvas canvas,Placement position,int elapsed){
        if(elapsed>=HolidayOverlay.DURATION)return;
        float t=elapsed*.001f;
        int save=canvas.save();
        canvas.translate(position.x,position.y);
        canvas.scale(position.scale,position.scale);
        canvas.clipRect(skyBounds);
        if(motion!=null){
            // Batch the thousands of sparks and ribbon segments into one texture. Keep lettering sharp.
            motionFrame.eraseColor(0);
            motion.draw(motionCanvas,t,HolidayMotion.smooth(.08f,1.02f,t)*(1-HolidayMotion.smooth(7.82f,8.9f,t)),position.textOffset);
            paint.setAlpha(255);
            canvas.drawBitmap(motionFrame,null,skyBounds,paint);
            canvas.translate(0,Math.round(10*(1-HolidayMotion.smooth(.42f,1.35f,t))));
        }else if(pictures!=null){
            paint.setAlpha(255);
            canvas.drawBitmap(pictures[0],1150,148,paint);
        }
        canvas.translate(position.textOffset,0);
        float opacity=animated()?HolidayMotion.smooth(.46f,1.32f,t)*(1-HolidayMotion.smooth(7.68f,8.62f,t)):1;
        int alpha=Math.round(255*opacity);
        if(lettering!=null){
            canvas.save();canvas.translate(545,308);
            paint.setAlpha(alpha);
            canvas.drawBitmap(pictures[1],lettering,lettering,paint);
            canvas.restore();
        }else{
            paint.setColor(0xfffff2dc);paint.setAlpha(alpha);paint.setTextSize(titleSize);
            paint.setShadowLayer(10,0,5,0xd0040a14);
            canvas.drawText(title,center,(message==null?484:453)-(paint.ascent()+paint.descent())*.5f,paint);
            paint.clearShadowLayer();
        }
        if(message!=null){
            message.getPaint().setAlpha(alpha);
            canvas.translate(center-message.getWidth()*.5f,563-message.getLineBottom(0)*.5f);
            message.draw(canvas);
        }
        canvas.restoreToCount(save);
    }
}
