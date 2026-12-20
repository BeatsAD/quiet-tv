package home.quiet.tv;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Samples only wallpaper pixels, never the Dock's cards or its own surface. */
final class DockBackdropDrawable extends Drawable implements GlassStyle.Listener {
    private static final int CACHE_WIDTH=320;
    interface Background {void draw(Canvas canvas,Paint paint);}
    private final View host,root;
    private final float unit;
    private float radius;
    private final GlassStyle glassStyle;
    private GlassStyle.Mode glassPreview;
    private LiquidGlassMaterial liquid;
    private final WallpaperController glassWallpaper;
    private LiquidGlassLens edgeLens;
    private HomeHeaderGlass header;

    void headerGlass(HomeHeaderGlass material){header=material;}

    int headerInk(){return showsFocus()?Color.BLACK:Color.WHITE;}

    static DockBackdropDrawable dock(WallpaperController wallpaper, View host, View root, float unit) {
        return wallpaperSurface(wallpaper,host,root,unit,false);
    }

    static DockBackdropDrawable wallpaperSurface(WallpaperController wallpaper, View host, View root, float unit, boolean capsule) {
        return new DockBackdropDrawable(wallpaper,host,root,unit,capsule,false,0);
    }
    private final boolean capsule,card;
    private final int frostedCardTint;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Path clip=new Path();
    private final Path outline=new Path();
    private float outlineWidth;
    private final RectF rect=new RectF();
    private final int[] location=new int[2],origin=new int[2];
    private Shader tint,focusTint;
    private Bitmap capsuleSample;
    private Canvas capsuleCanvas;
    private BitmapShader capsuleShader,wallpaperShader;
    private Bitmap sampledWallpaper;
    private Shader frosted;
    private final Matrix capsuleMatrix=new Matrix();
    private final Paint samplePaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private boolean focused,selected;

    private DockBackdropDrawable(WallpaperController wallpaper,View host,View root,float unit,boolean capsule,boolean card,int tint){
        glassWallpaper=wallpaper;this.host=host;this.root=root;this.unit=unit;
        this.capsule=capsule;this.card=card;frostedCardTint=tint;radius=(card?SurfaceCorners.CARD:SurfaceCorners.PANEL)*unit;
        glassStyle=GlassStyle.get(host.getContext());glassStyle.observe(this);
    }
    void radiusPixels(float radius){if(this.radius==radius)return;this.radius=radius;onBoundsChange(getBounds());invalidateSelf();}
    void setBoundsAndRadius(int left,int top,int right,int bottom,float radius){
        Rect current=getBounds();
        if(current.left==left&&current.top==top&&current.right==right&&current.bottom==bottom){radiusPixels(radius);return;}
        this.radius=radius;
        setBounds(left,top,right,bottom);
    }
    @Override protected void onBoundsChange(Rect bounds){
        rect.set(bounds);if(capsule)radius=rect.height()/2;else if(card)radius=SurfaceCorners.artworkRadius(rect.width(),rect.height());SurfaceCorners.path(clip,rect,radius);
        updateOutline();
        if(!capsule)return;
        clearSample();
        if(!usesGlass()||bounds.isEmpty())return;
        tint=new LinearGradient(0,bounds.top,0,bounds.bottom,0x2e000000,0x4d000000,Shader.TileMode.CLAMP);
        focusTint=SettingsFocusDrawable.focusFill(bounds.top,bounds.bottom);
    }
    private GlassStyle.Mode mode(){return glassPreview==null?glassStyle.mode():glassPreview;}
    void previewGlass(GlassStyle.Mode draft){
        if(glassPreview==draft)return;
        glassPreview=draft;
        glassChanged(false);
    }
    private boolean usesGlass(){return mode()==GlassStyle.Mode.FROSTED&&GlassStyle.rendering(mode());}
    private void clearSample(){paint.setShader(null);tint=focusTint=null;sampledWallpaper=null;frosted=wallpaperShader=capsuleShader=null;capsuleCanvas=null;if(capsuleSample!=null){capsuleSample.recycle();capsuleSample=null;}}
    @Override public void glassChanged(boolean samplingChanged){
        clearSample();edgeLens=null;invalidateSelf();
        if(capsule&&focused&&host.getBackground()==this)SettingsFocusMotion.update(host,true);
    }
    boolean capsule(){return capsule;}
    private void updateOutline(){
        outlineWidth=card?unit:capsule?(focused?.75f*unit:Math.max(.5f,.5f*unit)):Math.max(1,.5f*unit);
        RectF edge=new RectF(rect);edge.inset(outlineWidth/2,outlineWidth/2);SurfaceCorners.path(outline,edge,radius-outlineWidth/2);
    }
    @Override public boolean isStateful(){return capsule;}
    @Override protected boolean onStateChange(int[] states){
        if(!capsule)return false;boolean enabled=false,window=false,active=false,chosen=false;
        for(int state:states){if(state==android.R.attr.state_enabled)enabled=true;if(state==android.R.attr.state_selected)chosen=true;if(state==android.R.attr.state_window_focused)window=true;if(state==android.R.attr.state_focused||state==android.R.attr.state_activated)active=true;}
        boolean next=enabled&&window&&active,selection=enabled&&chosen;if(next==focused&&selection==selected)return false;focused=next;selected=selection;updateOutline();invalidateSelf();return true;
    }
    @Override public void draw(Canvas canvas){
        GlassStyle.Mode mode=mode();
        if(mode==GlassStyle.Mode.LIQUID){drawLiquid(canvas);return;}
        if(!usesGlass()){clearSample();drawFlat(canvas,mode==GlassStyle.Mode.TRANSLUCENT);return;}
        if(capsule){if(tint==null)onBoundsChange(getBounds());if(tint!=null)drawCapsule(canvas);return;}
        paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(0x18000000);
        if(!card){canvas.save();canvas.translate(0,2*unit);canvas.drawPath(clip,paint);canvas.restore();}
        int save=canvas.save();canvas.clipPath(clip);
        host.getLocationOnScreen(location);root.getLocationOnScreen(origin);
        canvas.translate((origin[0]-location[0])/root.getScaleX(),(origin[1]-location[1])/root.getScaleY());
        glassWallpaper.drawDockBackground(canvas,paint);
        canvas.restoreToCount(save);
        if(card){paint.setColor(frostedCardTint);canvas.drawPath(clip,paint);}
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(outlineWidth);paint.setColor(card?0x38ffffff:0x4dffffff);
        canvas.drawPath(outline,paint);paint.setStyle(Paint.Style.FILL);
    }
    private void drawLiquid(Canvas canvas){
        if(rect.isEmpty())return;
        if(liquid==null)liquid=new LiquidGlassMaterial();
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        if(capsule){
            if(showsFocus()){
                paint.setColor(Color.WHITE);
                canvas.drawPath(clip,paint);
                return;
            }
            if(header==null)headerGlass(new HomeHeaderGlass(host,root,glassWallpaper::drawGlassBackground,unit));
            if(edgeLens==null)edgeLens=new LiquidGlassLens(LiquidGlassLens.Surface.CLEAR_CONTROL);
            if(!GlassStyle.rendering(GlassStyle.Mode.LIQUID) || !header.draw(canvas,host,rect,radius,unit,edgeLens)){
                paint.setColor(0x99424549);
                canvas.drawPath(clip,paint);
            }
            liquid.drawReflection(canvas,rect,radius,unit);
            return;
        }
        if(edgeLens==null)edgeLens=new LiquidGlassLens(LiquidGlassLens.Surface.CLEAR_PANEL);
        if(!glassWallpaper.drawDesktopGlass(canvas,host,rect,radius,edgeLens,card)){
            liquid.drawBody(canvas,rect,radius,LiquidGlassMaterial.QUICK_PANEL_TINT);
        }
        liquid.drawReflection(canvas,rect,radius,unit);
    }
    boolean lightGlassControl(){return capsule&&mode()==GlassStyle.Mode.LIQUID;}
    boolean showsFocus(){return focused&&!SettingsFocusDrawable.backdropSampling();}
    static DockBackdropDrawable wallpaperCard(WallpaperController wallpaper,View host,View root,float unit,int frostedTint){
        return new DockBackdropDrawable(wallpaper,host,root,unit,false,true,frostedTint);
    }
    static DockBackdropDrawable emptyCard(WallpaperController wallpaper,View host,View root,float unit){
        return wallpaperCard(wallpaper,host,root,unit,0x1fffffff);
    }
    private void drawFlat(Canvas canvas,boolean translucent){
        boolean focused=this.focused&&!SettingsFocusDrawable.backdropSampling();
        paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setAlpha(255);paint.setColor(capsule&&focused?UiPalette.TEXT:capsule&&selected?UiPalette.SELECTED:translucent?LiquidGlassMaterial.TRANSLUCENT_CONTROL:0xff202124);canvas.drawPath(clip,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(outlineWidth);paint.setColor(capsule&&focused?0xb8ffffff:0x4dffffff);canvas.drawPath(outline,paint);paint.setStyle(Paint.Style.FILL);
    }
    private void drawCapsule(Canvas canvas){
        boolean focused=this.focused&&!SettingsFocusDrawable.backdropSampling();
        host.getLocationOnScreen(location);root.getLocationOnScreen(origin);
        float dx=(origin[0]-location[0])/root.getScaleX(),dy=(origin[1]-location[1])/root.getScaleY();
        Bitmap source=!focused&&!selected&&android.os.Build.VERSION.SDK_INT>=29
                &&canvas.isHardwareAccelerated()&&host.getScaleX()==1&&host.getScaleY()==1
                &&root.getScaleX()==1&&root.getScaleY()==1?glassWallpaper.frostedWallpaper():null;
        Shader fill;
        if(source!=null){
            // Composite once at the circular edge. During scrolling only the crop moves.
            if(sampledWallpaper!=source){
                sampledWallpaper=source;
                wallpaperShader=new BitmapShader(source,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
                if(android.os.Build.VERSION.SDK_INT>=33)QuickGlassOptics.filter(wallpaperShader);
                frosted=new ComposeShader(wallpaperShader,tint,PorterDuff.Mode.SRC_OVER);
            }
            capsuleMatrix.setScale(root.getWidth()/(float)source.getWidth(),root.getHeight()/(float)source.getHeight());
            capsuleMatrix.postTranslate(dx,dy);wallpaperShader.setLocalMatrix(capsuleMatrix);
            fill=frosted;
        }else fill=sampleCapsule(focused,dx,dy);
        paint.setStyle(Paint.Style.FILL);paint.setAlpha(255);paint.setShader(fill);canvas.drawPath(clip,paint);paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(outlineWidth);paint.setColor(focused?0xb8ffffff:selected?0x66ffffff:0x36ffffff);
        canvas.drawPath(outline,paint);paint.setStyle(Paint.Style.FILL);
    }
    private Shader sampleCapsule(boolean focused,float dx,float dy){
        if(capsuleSample==null){
            capsuleSample=Bitmap.createBitmap(getBounds().width(),getBounds().height(),Bitmap.Config.ARGB_8888);
            capsuleCanvas=new Canvas(capsuleSample);capsuleShader=new BitmapShader(capsuleSample,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            capsuleMatrix.setTranslate(rect.left,rect.top);capsuleShader.setLocalMatrix(capsuleMatrix);
        }
        int save=capsuleCanvas.save();capsuleCanvas.translate(-rect.left,-rect.top);
        int backgroundSave=capsuleCanvas.save();capsuleCanvas.translate(dx,dy);
        samplePaint.setShader(null);samplePaint.setAlpha(255);
        glassWallpaper.drawDockBackground(capsuleCanvas,samplePaint);
        capsuleCanvas.restoreToCount(backgroundSave);
        samplePaint.setAlpha(255);samplePaint.setShader(tint);capsuleCanvas.drawRect(rect,samplePaint);samplePaint.setShader(null);
        if(focused){samplePaint.setShader(focusTint);capsuleCanvas.drawRect(rect,samplePaint);samplePaint.setShader(null);}
        else if(selected){samplePaint.setColor(SettingsFocusDrawable.selectedFill());capsuleCanvas.drawRect(rect,samplePaint);}
        capsuleCanvas.restoreToCount(save);
        return capsuleShader;
    }
    @Override public void setAlpha(int alpha){}
    @Override public void setColorFilter(ColorFilter filter){}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}

    /** Bounded, screen-aligned cache prepared on the wallpaper decoder thread. */
    static Bitmap prepare(Bitmap source,int screenWidth,int screenHeight){return prepare(source,screenWidth,screenHeight,null);}
    static Bitmap prepare(Bitmap source,int screenWidth,int screenHeight,GlassStyle glass){
        int revision=glass==null?0:glass.revision();if(glass!=null&&!glass.valid(revision))return null;
        int width=Math.min(CACHE_WIDTH,screenWidth),height=Math.max(1,Math.round(width*screenHeight/(float)screenWidth));
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        float scale=Math.max(width/(float)source.getWidth(),height/(float)source.getHeight());
        float w=source.getWidth()*scale,h=source.getHeight()*scale;
        new Canvas(bitmap).drawBitmap(source,null,new RectF((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2),new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] pixels=new int[width*height];bitmap.getPixels(pixels,0,width,0,0,width,height);
        // Preserve the screen-space blur strength as the cache resolution changes.
        if(!blurPixels(pixels,width,height,Math.max(1,Math.round(width*8f/480)),glass,revision)){bitmap.recycle();return null;}
        bitmap.setPixels(pixels,0,width,0,0,width,height);return bitmap;
    }

    private static final int MAX_BLUR_SCRATCH = 262144;
    private static final ThreadLocal<int[]> BLUR_SCRATCH = new ThreadLocal<>();

    static void blurPixels(int[] pixels,int width,int height,int radius){blurPixels(pixels,width,height,radius,null,0);}
    static boolean blurPixels(int[] pixels,int width,int height,int radius,GlassStyle glass,int revision){
        if(glass!=null&&!glass.valid(revision))return false;
        if(radius<=0||width<=0||height<=0||pixels.length==0)return glass==null||glass.valid(revision);
        int[] scratch=BLUR_SCRATCH.get();
        if(scratch==null||scratch.length<pixels.length){
            scratch=new int[pixels.length];
            if(pixels.length<=MAX_BLUR_SCRATCH)BLUR_SCRATCH.set(scratch);
        }
        int count=radius*2+1;
        // For count <= 128 the reciprocal error is < 1/count per channel
        // (255 * count^2 < 2^22). The product fits in a signed int.
        int div=count<=128?((1<<22)+count-1)/count:0;
        // Three box passes approximate a Gaussian; edge samples are clamped.
        for(int pass=0;pass<3;pass++){
            if(glass!=null&&!glass.valid(revision))return false;
            blurAxis(pixels,scratch,width,height,radius,true,div);
            if(glass!=null&&!glass.valid(revision))return false;
            blurAxis(scratch,pixels,width,height,radius,false,div);
        }
        return glass==null||glass.valid(revision);
    }
    private static int averageRgb(int red,int green,int blue,int reciprocal){
        return 0xff000000|((red*reciprocal>>>22)<<16)|((green*reciprocal>>>22)<<8)|(blue*reciprocal>>>22);
    }
    private static void blurAxis(int[] source,int[] target,int width,int height,int radius,boolean horizontal,int div){
        int length=horizontal?width:height,lines=horizontal?height:width,step=horizontal?1:width,size=radius*2+1;
        if(length<=2*radius+1||div==0){
            for(int line=0;line<lines;line++){
                int base=horizontal?line*width:line,r=0,g=0,b=0;
                for(int k=-radius;k<=radius;k++){int c=source[base+Math.max(0,Math.min(length-1,k))*step];r+=(c>>16)&255;g+=(c>>8)&255;b+=c&255;}
                for(int x=0;x<length;x++){
                    target[base+x*step]=0xff000000|((r/size)<<16)|((g/size)<<8)|(b/size);
                    int before=source[base+Math.max(0,x-radius)*step],after=source[base+Math.min(length-1,x+radius+1)*step];
                    r+=((after>>16)&255)-((before>>16)&255);g+=((after>>8)&255)-((before>>8)&255);b+=(after&255)-(before&255);
                }
            }
            return;
        }
        for(int line=0;line<lines;line++){
            int base=horizontal?line*width:line;
            int first=source[base];
            int last=source[base+(length-1)*step];
            int r=(radius+1)*((first>>16)&255),g=(radius+1)*((first>>8)&255),b=(radius+1)*(first&255);
            for(int k=1,idx=base+step;k<=radius;k++,idx+=step){
                int c=source[idx];
                r+=(c>>16)&255;g+=(c>>8)&255;b+=c&255;
            }
            int dst=base;
            int afterIdx=base+(radius+1)*step;
            for(int x=0;x<=radius;x++,dst+=step,afterIdx+=step){
                target[dst]=averageRgb(r,g,b,div);
                int after=source[afterIdx];
                r+=((after>>16)&255)-((first>>16)&255);
                g+=((after>>8)&255)-((first>>8)&255);
                b+=(after&255)-(first&255);
            }
            int beforeIdx=base+step;
            int midEnd=length-radius-2;
            for(int x=radius+1;x<=midEnd;x++,dst+=step,beforeIdx+=step,afterIdx+=step){
                target[dst]=averageRgb(r,g,b,div);
                int before=source[beforeIdx],after=source[afterIdx];
                r+=((after>>16)&255)-((before>>16)&255);
                g+=((after>>8)&255)-((before>>8)&255);
                b+=(after&255)-(before&255);
            }
            for(int x=length-radius-1;x<length;x++,dst+=step,beforeIdx+=step){
                target[dst]=averageRgb(r,g,b,div);
                int before=source[beforeIdx];
                r+=((last>>16)&255)-((before>>16)&255);
                g+=((last>>8)&255)-((before>>8)&255);
                b+=(last&255)-(before&255);
            }
        }
    }
}
