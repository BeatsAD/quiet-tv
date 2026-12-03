package home.quiet.tv;

import android.graphics.*;
import android.text.Layout;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;

/** Computes continuous surface contrast for black or white foregrounds. */
final class QuickGlassContrast {
    private static final float[] LINEAR = new float[256];
    private static final short[] CORRECTION = new short[32768];
    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            LINEAR[i] = (float)(c <= .04045 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4));
        }
        for (int i = 0; i < CORRECTION.length; i++) {
            int r = (i >> 10) * 8, g = ((i >> 5) & 31) * 8, b = (i & 31) * 8;
            int light = required(r, g, b, true);
            int dark = required(r + 7, g + 7, b + 7, false);
            CORRECTION[i] = (short)((light << 8) | dark);
        }
    }

    private static int required(int r, int g, int b, boolean lighten) {
        int lo = 0, hi = 255, neutral = lighten ? 255 : 0;
        while (lo < hi) {
            int a = (lo + hi) / 2, keep = 255 - a;
            float lum = .2126f * LINEAR[(r*keep+neutral*a)/255]
                    + .7152f * LINEAR[(g*keep+neutral*a)/255]
                    + .0722f * LINEAR[(b*keep+neutral*a)/255];
            if (lighten ? lum >= .18f : lum <= .177f) hi = a; else lo = a+1;
        }
        return lo;
    }

    static final class Ink {
        final View[] items;
        int color;
        Ink(View... items) { this.items = items; }
    }

    private final RectF sample = new RectF();
    private final int w,h;
    private final short[] corrections;
    private final BitmapShader lift, shade;
    private final Bitmap liftBitmap, shadeBitmap;
    private final int[] pixels, dark;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final int[] location = new int[2];
    private float scale, dx, dy;

    QuickGlassContrast(Bitmap material, boolean diffuse) {
        w = material.getWidth(); h = material.getHeight();
        pixels=new int[w*h]; dark=new int[w*h]; corrections=new short[w*h];
        liftBitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        shadeBitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        lift=new BitmapShader(liftBitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        shade=new BitmapShader(shadeBitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        if(android.os.Build.VERSION.SDK_INT>=33){
            QuickGlassOptics.filter(lift);
            QuickGlassOptics.filter(shade);
        }
        update(material, diffuse);
    }

    boolean fits(Bitmap material){return material.getWidth()==w && material.getHeight()==h;}

    void update(Bitmap material, boolean diffuse){
        material.getPixels(pixels,0,w,0,0,w,h);
        if (diffuse) {
            // Smooth wallpaper has no sharp transitions to expand. Quantizing its colors
            // or clipping all highlights to one brightness creates visible contour bands.
            for (int i = 0; i < pixels.length; i++) corrections[i] = diffuseCorrection(pixels[i]);
        } else {
            sharpCorrections();
        }
        for(int i=0;i<corrections.length;i++){
            int a=corrections[i]&0xffff;
            pixels[i]=((a>>8)<<24)|0xffffff;
            dark[i]=(a&255)<<24;
        }
        liftBitmap.setPixels(pixels,0,w,0,0,w,h);
        shadeBitmap.setPixels(dark,0,w,0,0,w,h);
    }

    private static short diffuseCorrection(int color) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        int light = required(r, g, b, true);
        float brightness = (float)Math.sqrt(.2126f * LINEAR[r] + .7152f * LINEAR[g] + .0722f * LINEAR[b]);
        // Keep shadows intact. The curve joins the original ramp at 0.2 with matching
        // slope and maps pure white to a gain of 0.42 so white text stays legible.
        float excess = brightness - .2f;
        if (excess <= 0) return (short)(light << 8);
        float mapped = .2f + excess / (1 + 3.3f * excess);
        int dark = Math.round(255 * (1 - mapped / brightness));
        return (short)((light << 8) | dark);
    }

    private void sharpCorrections(){
        for (int i=0; i<pixels.length; i++) {
            int c=pixels[i];
            int key=((c>>9)&0x7c00) | ((c>>6)&0x03e0) | ((c>>3)&31);
            int a=CORRECTION[key]&0xffff;
            corrections[i]=(short)a;
        }
        // The low-resolution masks and wallpaper are filtered separately by Android.
        // Cover adjacent texels so the correction still meets contrast across sharp transitions.
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int i=y*w+x;
            dark[i]=maxChannels(corrections[y*w+Math.max(0,x-1)],corrections[i],corrections[y*w+Math.min(w-1,x+1)]);
        }
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int i=y*w+x;
            corrections[i]=(short)maxChannels(dark[Math.max(0,y-1)*w+x],dark[i],dark[Math.min(h-1,y+1)*w+x]);
        }
    }
    private static int maxChannels(int a,int b,int c){
        return Math.max(a&0xff00,Math.max(b&0xff00,c&0xff00)) | Math.max(a&255,Math.max(b&255,c&255));
    }
    void align(Matrix m,float scale,float x,float y) {
        this.scale=scale;dx=x;dy=y;
        lift.setLocalMatrix(m);shade.setLocalMatrix(m);
    }

    void support(Canvas canvas, RectF bounds, Path outline, float radius, boolean darkInk) {
        paint.setShader(darkInk ? lift : shade);
        if (outline == null) SurfaceCorners.draw(canvas,bounds,radius,radius,paint);
        else canvas.drawPath(outline,paint);
        paint.setShader(null);
    }

    // Sample the group for one foreground color. Contrast belongs to the continuous
    // glass surface, so moving a label or a switch never leaves a patch behind it.
    int chooseInk(Ink ink, int hostX, int hostY) {
        int light=0,dark=0;
        RectF r=sample;
        for(View v : ink.items){
            if(v.getVisibility()!=View.VISIBLE || v.getWidth()==0 || v.getHeight()==0)continue;
            v.getLocationOnScreen(location);
            float x=location[0]-hostX,y=location[1]-hostY;
            r.set(x,y,x+v.getWidth(),y+v.getHeight());
            if(v instanceof TextView){
                TextView t=(TextView)v;Layout l=t.getLayout();
                Drawable leading=t.length()==0?t.getCompoundDrawables()[0]:null;
                if(leading!=null){
                    Rect icon=leading.getBounds();
                    float left=x+t.getPaddingLeft(), top=y+(t.getHeight()-icon.height())*.5f;
                    r.set(left,top,left+icon.width(),top+icon.height());
                }else if(l!=null && l.getLineCount()==1){
                    float tx=x+t.getCompoundPaddingLeft()-t.getScrollX();
                    r.left=Math.max(x,tx+l.getLineLeft(0));
                    r.right=Math.min(x+v.getWidth(),tx+l.getLineRight(0));
                }
            }
            if(r.isEmpty()) continue;
            int x0=clamp((int)Math.floor((r.left-dx)/scale),w), x1=clamp((int)Math.ceil((r.right-dx)/scale),w);
            int y0=clamp((int)Math.floor((r.top-dy)/scale),h), y1=clamp((int)Math.ceil((r.bottom-dy)/scale),h);
            int a=0,b=0;
            for(int sy=y0;sy<=y1;sy++)for(int sx=x0;sx<=x1;sx++){
                int adjustment=corrections[sy*w+sx]&0xffff;
                a=Math.max(a,adjustment>>8); b=Math.max(b,adjustment&255);
            }
            light=Math.max(light,a); dark=Math.max(dark,b);
        }
        // Keep the existing polarity through small brightness changes on moving wallpaper.
        if(ink.color==0 || Math.abs(light-dark)>16)
            ink.color=light<dark ? Color.BLACK : Color.WHITE;
        return ink.color;
    }

    private static int clamp(int value,int size){return Math.max(0,Math.min(size-1,value));}
}
