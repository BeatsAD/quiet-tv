package home.quiet.tv;

import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.*;
import android.view.View;
import android.widget.*;
import java.util.concurrent.*;

/** Filters only the wallpaper host; bitmap output keeps two bounded page caches. */
final class WallpaperBlur {
    interface Result {void ready(Bitmap image);}
    interface Snapshot {void capture(int width,int height,Result result);}
    private final FrameLayout host;
    private final Snapshot source;
    private final ImageView overlay,secondOverlay;
    private ImageView dissolveSource;
    private float dissolveFraction;
    private int filteredGeneration=-1;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=SerialWorker.create("quiet-wallpaper-blur",30);
    private int[] blurPixels;
    private static final Paint SNAPSHOT_PAINT=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Runnable capture=this::capture;
    private int amount,generation,firstAmount,secondAmount,sourceVersion;
    private float progress;
    private boolean active,scheduled,busy,dirty,destroyed,nativeVideo,suspended;
    private boolean liveWeather;
    private int weatherRetries;
    private long capturedAt=-1000,interactionUntil;
    private final String trace=Integer.toHexString(System.identityHashCode(this));
    private long captures,nullFrames,discarded,submitted,lastSuccess=-1;
    WallpaperBlur(FrameLayout host,Snapshot source){
        this.host=host;this.source=source;overlay=image();secondOverlay=image();
        host.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol||b-t!=ob-ot){++generation;if(!bitmapOutput())Api31.apply(host,amount);invalidate();}});
    }
    private ImageView image(){
        ImageView image=new ImageView(host.getContext());image.setScaleType(ImageView.ScaleType.FIT_XY);image.setVisibility(View.INVISIBLE);image.setFocusable(false);androidx.core.view.ViewCompat.setImportantForAccessibility(image,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);host.addView(image,new FrameLayout.LayoutParams(-1,-1));return image;
    }
    // Fixed page caches avoid compiling a different GPU blur kernel on every scroll frame.
    private boolean bitmapOutput(){return Build.VERSION.SDK_INT<31||nativeVideo||firstAmount!=secondAmount;}
    void nativeVideo(boolean value,int version){
        if(destroyed||nativeVideo==value&&sourceVersion==version)return;
        nativeVideo=value;sourceVersion=version;++generation;
        record("source","reason=backend_or_output_generation");
        if(Build.VERSION.SDK_INT>=31)Api31.apply(host,bitmapOutput()?0:amount);
        if(!bitmapOutput())clear();else renderBitmap();
        invalidate();
    }
    void amount(int value){blend(value,value,0);}
    void blend(int first,int second,float fraction){
        first=Math.max(0,Math.min(100,first));second=Math.max(0,Math.min(100,second));fraction=Math.max(0,Math.min(1,fraction));
        boolean strength=first!=firstAmount||second!=secondAmount,moved=progress!=fraction;
        int next=Math.round(first+(second-first)*fraction);
        if(destroyed||!strength&&!moved&&next==amount)return;
        boolean changed=next!=amount,wasBitmap=bitmapOutput();
        firstAmount=first;secondAmount=second;progress=fraction;amount=next;
        boolean switched=wasBitmap!=bitmapOutput();
        if(switched){++generation;cancelCapture();if(Build.VERSION.SDK_INT>=31)Api31.apply(host,bitmapOutput()?0:amount);if(!bitmapOutput())clear();}
        if(strength)record("apply","backend="+(bitmapOutput()?"bitmap":"render_effect"));
        if(bitmapOutput()){
            if(strength){++generation;}
            if(moved&&nativeVideo)cancelCapture();
            if(first==0&&second==0){cancelCapture();clear();return;}
            renderBitmap();if(strength||nativeVideo)invalidate();
            return;
        }
        if(changed&&!switched){++generation;Api31.apply(host,amount);record("native_submit","backend=render_effect evidence=api_return_not_presentation");}
    }
    private void renderBitmap(){
        boolean same=firstAmount==secondAmount;
        float first=firstAmount==0?0:same?1:secondAmount>0?(progress<1?1:0):1-progress;
        show(overlay,first);
        show(secondOverlay,same||secondAmount==0?0:progress);
    }
    // Keep both full-screen layers measured at the page boundary. GONE would request
    // layout on the first moving frame and again when the user returned home.
    private static void show(ImageView view,float alpha){
        boolean visible=alpha>0&&view.getDrawable()!=null;
        if(visible&&view.getAlpha()!=alpha)view.setAlpha(alpha);
        int visibility=visible?View.VISIBLE:View.INVISIBLE;
        if(view.getVisibility()!=visibility)view.setVisibility(visibility);
    }
    // ImageView.setAlpha(int) changes drawable opacity on a 0-255 scale; use View's float overload.
    private void clear(){overlay.setVisibility(View.INVISIBLE);overlay.setImageDrawable(null);overlay.setAlpha(1f);secondOverlay.setVisibility(View.INVISIBLE);secondOverlay.setImageDrawable(null);}
    void sourceChanged(){++generation;record("invalidate","reason=source_changed");clear();invalidate();}
    // Blur each endpoint once. The two page overlays keep their own scroll opacity.
    void beginDissolve(ImageView next){
        dissolveSource=next;dissolveFraction=0f;++generation;invalidate();
    }
    void dissolve(float fraction){
        dissolveFraction=fraction;
        blendOverlay(overlay);blendOverlay(secondOverlay);
        if(fraction==1f){dissolveSource=null;++generation;filteredGeneration=generation;}
    }
    private void blendOverlay(ImageView view){
        if(!(view.getDrawable() instanceof LayerDrawable))return;
        Drawable next=((LayerDrawable)view.getDrawable()).getDrawable(1);
        next.setAlpha(Math.round(255*dissolveFraction));
        if(dissolveFraction==1f)view.setImageDrawable(next);
    }
    private void setFiltered(ImageView view,Bitmap image){
        Drawable old=view.getDrawable();
        if(dissolveSource==null||old==null||image==null){view.setImageBitmap(image);return;}
        if(old instanceof LayerDrawable)old=((LayerDrawable)old).getDrawable(0);
        Drawable next=new BitmapDrawable(host.getResources(),image);
        view.setImageDrawable(new LayerDrawable(new Drawable[]{old,next}));
        blendOverlay(view);
    }
    void weatherSourceChanged(boolean live){
        liveWeather=live;weatherRetries=2;sourceChanged();
    }
    boolean previewReady(){
        if(!bitmapOutput())return true;
        boolean same=firstAmount==secondAmount;
        // Only the visible endpoint(s) need images. Equal strengths use overlay alone.
        boolean firstNeeded=firstAmount>0&&(same||progress<1);
        boolean secondNeeded=!same&&secondAmount>0&&progress>0;
        return (!firstNeeded||overlay.getDrawable()!=null)&&(!secondNeeded||secondOverlay.getDrawable()!=null);
    }
    String diagnostics(){return "blur="+amount+" first="+firstAmount+" second="+secondAmount+" progress="+progress+" generation="+generation+" sourceVersion="+sourceVersion+" blurVisible="+(overlay.getVisibility()==View.VISIBLE)+" blurAlpha="+overlay.getAlpha()+" secondBlurVisible="+(secondOverlay.getVisibility()==View.VISIBLE)+" secondBlurAlpha="+secondOverlay.getAlpha()+" blurBusy="+busy
        +" captures="+captures+" nullFrames="+nullFrames+" discarded="+discarded+" submitted="+submitted+" lastSuccessUptimeMs="+lastSuccess;}
    private void record(String phase,String detail){try{
        if(!DiagnosticProbe.active()&&(phase.equals("capture")||phase.equals("submit")||phase.equals("empty")&&nullFrames>1||phase.equals("discard")&&discarded>1))return;
        if(DiagnosticProbe.allow("wallpaper.blur."+phase,1000))DiagnosticProbe.observed("wallpaper.blur.stage","trace="+trace+" phase="+phase+" "+detail+" "+diagnostics()+" active="+active+" suspended="+suspended+" destroyed="+destroyed+" evidence=view_state_not_presentation");
    }catch(RuntimeException unavailable){}}
    private String invalidReason(int version,boolean nativeFrame){return destroyed?"destroyed":!active?"inactive":suspended?"suspended":version!=generation?"generation_changed":nativeFrame!=nativeVideo?"backend_changed":"capture_disabled";}
    private void cancelCapture(){if(scheduled){main.removeCallbacks(capture);scheduled=false;}}
    // Input and page motion defer video readback until navigation settles.
    void interaction(){interactionUntil=SystemClock.uptimeMillis()+500;if(nativeVideo){cancelCapture();invalidate();}}
    void suspended(boolean value){if(suspended==value)return;suspended=value;++generation;record("invalidate","reason=suspension_changed");cancelCapture();if(!value)invalidate();}
    void active(boolean value){boolean changed=active!=value;active=value;if(changed)record("state","reason=activity_changed");if(!value){++generation;cancelCapture();}else invalidate();}
    private boolean canCapture(){return !destroyed&&active&&!suspended&&bitmapOutput()&&(nativeVideo?(firstAmount>0&&progress<1||secondAmount>0&&progress>0):firstAmount>0||secondAmount>0);}
    void invalidate(){
        if(!canCapture()||dissolveSource!=null&&filteredGeneration==generation)return;
        dirty=true;if(scheduled||busy)return;scheduled=true;
        int interval=nativeVideo?(amount>0?1200:1500):66;
        long target=Math.max(capturedAt+interval,nativeVideo?interactionUntil:0);
        long delay=Math.max(0,target-SystemClock.uptimeMillis());
        main.postDelayed(capture,delay);
    }
    private void capture(){
        scheduled=false;if(!canCapture()||host.getWidth()==0||host.getHeight()==0)return;
        final int version=generation,width=Math.min(320,host.getWidth()),height=Math.max(1,Math.round(width*host.getHeight()/(float)host.getWidth()));
        final int first=firstAmount,second=secondAmount;final boolean nativeFrame=nativeVideo;
        busy=true;dirty=false;capturedAt=SystemClock.uptimeMillis();
        final long captureId=++captures,started=capturedAt;record("capture","capture="+captureId+" requestedGeneration="+version+" width="+width+" height="+height);
        try{
            if(dissolveSource!=null)filter(still(width,height,dissolveSource),version,width,height,first,second,nativeFrame,captureId,started);
            else source.capture(width,height,image->filter(image,version,width,height,first,second,nativeFrame,captureId,started));
        }
        catch(RuntimeException|OutOfMemoryError e){DiagnosticLog.error("wallpaper.blur.capture_failed",e);completed();}
    }
    private void completed(){busy=false;if(dirty||nativeVideo&&Build.VERSION.SDK_INT>=24)invalidate();}
    private boolean valid(int version,boolean nativeFrame){return canCapture()&&version==generation&&nativeFrame==nativeVideo;}
    private void blur(Bitmap image,int width,int height,int strength){
        int size=width*height;
        int[] pixels=blurPixels;
        if(pixels==null||pixels.length<size){pixels=new int[size];blurPixels=pixels;}
        image.getPixels(pixels,0,width,0,0,width,height);DockBackdropDrawable.blurPixels(pixels,width,height,Math.max(1,Math.round(strength*width/2000f)));image.setPixels(pixels,0,width,0,0,width,height);
    }
    // Use the same serial worker and scratch buffer as the desktop, without touching its page caches.
    void preparePreview(Bitmap source,int strength,Result result){
        if(source==null){result.ready(null);return;}
        if(destroyed){source.recycle();result.ready(null);return;}
        if(strength==0&&source.isMutable()){result.ready(source);return;}
        worker.execute(()->{
            Bitmap image=source;
            try{
                if(!source.isMutable()){image=source.copy(Bitmap.Config.ARGB_8888,true);source.recycle();}
                if(strength>0)blur(image,image.getWidth(),image.getHeight(),strength);
            }catch(RuntimeException|OutOfMemoryError unavailable){if(image!=null)image.recycle();image=null;}
            Bitmap ready=image;
            main.post(()->result.ready(ready));
        });
    }
    private void filter(Bitmap image,int version,int width,int height,int first,int second,boolean nativeFrame,long captureId,long started){
        if(image==null){
            if(liveWeather&&!nativeFrame&&valid(version,nativeFrame)&&weatherRetries>0){--weatherRetries;dirty=true;}
            nullFrames++;record("empty","capture="+captureId+" reason=source_returned_null captureMs="+(SystemClock.uptimeMillis()-started));completed();return;}
        if(!valid(version,nativeFrame)){discarded++;record("discard","capture="+captureId+" stage=before_filter reason="+invalidReason(version,nativeFrame));image.recycle();completed();return;}
        final long queued=SystemClock.uptimeMillis();
        worker.execute(()->{
            long filterStarted=SystemClock.uptimeMillis();
            Bitmap a=first>0?image:null,b=null;
            try{
                b=second==0?null:first==0?image:second==first?a:image.copy(Bitmap.Config.ARGB_8888,true);
                if(a!=null)blur(a,width,height,first);if(b!=null&&b!=a)blur(b,width,height,second);
            }catch(RuntimeException|OutOfMemoryError e){if(a!=null&&a!=image)a.recycle();if(b!=null&&b!=a&&b!=image)b.recycle();image.recycle();a=null;b=null;DiagnosticLog.error("wallpaper.blur.filter_failed",e);}
            final long filtered=SystemClock.uptimeMillis();Bitmap ready=a,other=b;main.post(()->{
                if(ready!=null||other!=null){
                    if(valid(version,nativeFrame)){
                        setFiltered(overlay,ready);setFiltered(secondOverlay,other==ready?null:other);
                        filteredGeneration=version;
                        renderBitmap();
                        submitted++;lastSuccess=SystemClock.uptimeMillis();record("submit","capture="+captureId+" requestedGeneration="+version+" captureMs="+(queued-started)+" queueWaitMs="+(filterStarted-queued)+" filterMs="+(filtered-filterStarted)+" commitWaitMs="+(lastSuccess-filtered));
                    }else{discarded++;record("discard","capture="+captureId+" stage=before_submit reason="+invalidReason(version,nativeFrame));if(ready!=null)ready.recycle();if(other!=null&&other!=ready)other.recycle();}
                }
                completed();
            });
        });
    }
    void destroy(){destroyed=true;active(false);worker.shutdownNow();clear();if(Build.VERSION.SDK_INT>=31)Api31.apply(host,0);}
    /** Capture the incoming center crop at full opacity even at the first animation frame. */
    static Bitmap still(int width,int height,ImageView view){
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);canvas.drawColor(Color.BLACK);
        canvas.scale(width/(float)Math.max(1,view.getWidth()),height/(float)Math.max(1,view.getHeight()));
        view.draw(canvas);
        return image;
    }
    /** Each layer occupies the viewport; View.draw alone does not apply its alpha. */
    static Bitmap snapshot(int width,int height,Bitmap video,View... layers){
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(image);canvas.drawColor(Color.BLACK);
        if(video!=null){float scale=Math.max(width/(float)video.getWidth(),height/(float)video.getHeight()),w=video.getWidth()*scale,h=video.getHeight()*scale;canvas.drawBitmap(video,null,new RectF((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2),SNAPSHOT_PAINT);}
        if(layers.length==0||layers[0].getWidth()==0||layers[0].getHeight()==0)return image;
        canvas.scale(width/(float)layers[0].getWidth(),height/(float)layers[0].getHeight());
        for(View layer:layers){
            if(layer.getVisibility()!=View.VISIBLE)continue;
            int alpha=Math.round(layer.getAlpha()*255);
            if(alpha==0)continue;
            // Only fractional opacity needs an isolated layer for group blending.
            int save=alpha==255?canvas.save():canvas.saveLayerAlpha(0,0,layer.getWidth(),layer.getHeight(),alpha,Canvas.ALL_SAVE_FLAG);
            layer.draw(canvas);canvas.restoreToCount(save);
        }
        return image;
    }
    @androidx.annotation.RequiresApi(31) private static final class Api31 {
        static void apply(View view,int amount){float radius=amount*.48f*Math.max(1,view.getWidth())/960f;view.setRenderEffect(amount==0?null:RenderEffect.createBlurEffect(radius,radius,Shader.TileMode.CLAMP));}
    }
}
