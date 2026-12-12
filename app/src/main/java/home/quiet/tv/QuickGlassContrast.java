package home.quiet.tv;

import android.graphics.*;

/** Local diffusion and highlight compression, with a separate mask for dark ink. */
final class QuickGlassContrast {
    // Only the few sheets with dark ink need the lightening table.
    private static final class DarkInk {
        private static final float[] LINEAR = new float[256];
        private static final byte[] CORRECTION = new byte[1024];
        static {
            for (int i = 0; i < 256; i++) {
                double c = i / 255.0;
                LINEAR[i] = (float)(c <= .04045 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4));
            }
            for (int i = 0; i < CORRECTION.length; i++) {
                int r = Math.min(255, (i >> 7) * 36), g = Math.min(255, ((i >> 3) & 15) * 17), b = Math.min(255, (i & 7) * 36);
                CORRECTION[i] = (byte)required(r, g, b);
            }
        }

        private static int required(int r, int g, int b) {
            int lo = 0, hi = 255, neutral = 255;
            while (lo < hi) {
                int a = (lo + hi) / 2, keep = 255 - a;
                float lum = .2126f * LINEAR[(r*keep+neutral*a)/255]
                        + .7152f * LINEAR[(g*keep+neutral*a)/255]
                        + .0722f * LINEAR[(b*keep+neutral*a)/255];
                if (lum >= .18f) hi = a; else lo = a+1;
            }
            return lo;
        }
    }

    private final BitmapShader mask;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

    // Work on the shared, downsampled frame once. A bright sky and dark ground
    // can need different diffusion even inside the same panel.
    static void soften(Bitmap material, boolean page, boolean header) {
        int w = material.getWidth(), h = material.getHeight();
        int[] base = new int[w*h];
        material.getPixels(base,0,w,0,0,w,h);
        if (page) DockBackdropDrawable.blurPixels(base,w,h,Math.max(1,Math.round(w*.025f)));
        int[] diffuse = base.clone();
        DockBackdropDrawable.blurPixels(diffuse,w,h,page ? Math.max(1,Math.round(w*.057f)) : header ? 2 : 4);
        for (int i=0;i<base.length;i++) {
            int a=base[i], b=diffuse[i];
            float local=luma(Color.red(b),Color.green(b),Color.blue(b));
            float t=Math.max(0,Math.min(1,(local-55f)/90f));
            t=t*t*(3-2*t);
            float r=Color.red(a)+(Color.red(b)-Color.red(a))*t;
            float g=Color.green(a)+(Color.green(b)-Color.green(a))*t;
            float blue=Color.blue(a)+(Color.blue(b)-Color.blue(a))*t;
            base[i]=tone(Color.alpha(a),r,g,blue,header ? 81f : page ? 105f : 135f,t);
        }
        material.setPixels(base,0,w,0,0,w,h);
    }

    // Keep the full spatial detail for refraction, but don't let a white sky
    // reappear as a thick white border around a toned card.
    static Bitmap bevel(Bitmap source, Bitmap reuse, boolean header) {
        int w=source.getWidth(), h=source.getHeight();
        if (reuse==null || reuse.getWidth()!=w || reuse.getHeight()!=h)
            reuse=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        int[] row=new int[w*Math.min(32,h)];
        for (int y=0;y<h;y+=32) {
            int rows=Math.min(32,h-y);
            source.getPixels(row,0,w,0,y,w,rows);
            for (int x=0;x<w*rows;x++) {
                int c=row[x];
                row[x]=tone(Color.alpha(c),Color.red(c),Color.green(c),Color.blue(c),header ? 120f : 175f,0);
            }
            reuse.setPixels(row,0,w,0,y,w,rows);
        }
        return reuse;
    }

    // Shift channels together to retain colour differences. Limit chroma only
    // when a channel would clip and change hue.
    private static int tone(int alpha,float r,float g,float b,float knee,float tint) {
        float y=luma(r,g,b);
        float excess=Math.max(0,y-80f);
        float target=y-excess*excess/(excess+knee);
        float chroma=1f+.10f*tint;
        float low=y-Math.min(r,Math.min(g,b)), high=Math.max(r,Math.max(g,b))-y;
        if (low>0) chroma=Math.min(chroma,target/low);
        if (high>0) chroma=Math.min(chroma,(255-target)/high);
        return Color.argb(alpha,channel(target+(r-y)*chroma),
                channel(target+(g-y)*chroma),channel(target+(b-y)*chroma));
    }

    private static float luma(float r,float g,float b) {
        return .2126f*r+.7152f*g+.0722f*b;
    }

    private static int channel(float value) {
        return Math.max(0,Math.min(255,Math.round(value)));
    }

    QuickGlassContrast(Bitmap material) {
        int w = material.getWidth(), h = material.getHeight();
        int[] pixels = new int[w*h];
        int[] horizontal = new int[w*h];
        Bitmap maskBitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        mask = new BitmapShader(maskBitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        if (android.os.Build.VERSION.SDK_INT >= 33) QuickGlassOptics.filter(mask);
        material.getPixels(pixels,0,w,0,0,w,h);
        for (int i=0;i<pixels.length;i++) {
            int c = pixels[i];
            int key=((c>>14)&0x380) | ((c>>9)&0x078) | ((c>>5)&7);
            pixels[i] = DarkInk.CORRECTION[key] & 255;
        }
        // Android filters the mask and background separately. Cover adjacent texels
        // so dark labels remain readable across sharp transitions.
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int i=y*w+x;
            horizontal[i]=Math.max(pixels[y*w+Math.max(0,x-1)],Math.max(pixels[i],pixels[y*w+Math.min(w-1,x+1)]));
        }
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int i=y*w+x;
            int alpha=Math.max(horizontal[Math.max(0,y-1)*w+x],Math.max(horizontal[i],horizontal[Math.min(h-1,y+1)*w+x]));
            pixels[i]=(alpha<<24) | 0xffffff;
        }
        maskBitmap.setPixels(pixels,0,w,0,0,w,h);
    }

    void align(Matrix m) {
        mask.setLocalMatrix(m);
    }

    void support(Canvas canvas, RectF bounds, Path outline, float radius) {
        paint.setShader(mask);
        if (outline == null) SurfaceCorners.draw(canvas,bounds,radius,radius,paint);
        else canvas.drawPath(outline,paint);
        paint.setShader(null);
    }
}
