package home.quiet.tv;

import android.app.Activity;
import android.content.*;
import android.hardware.display.DisplayManager;
import android.graphics.Matrix;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.FrameLayout;
import java.io.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One playback Looper owns the decoder; each output acknowledges detachment separately. */
final class VideoWallpaperPlayer {
    interface Snapshot {void ready(Bitmap image);}
    interface Listener {void ready();default void looped(){}void failed(Failure reason);void stopped();default void cover(Runnable change){change.run();}}
    interface PlaybackEvents {
        default void looped(){}
        void ready();void failed(Failure reason);void size(int width,int height,float pixelRatio);
        default void softwareDecoderAvailable(boolean available){}
        default void retrySoftware(){failed(Failure.DECODE);}
        default void retrying(){}
    }
    enum Failure {
        UNSUPPORTED,DECODE,FILE,TIMEOUT,OUTPUT,RELEASING,UNKNOWN,INTERRUPTED;
        String message(boolean chinese){
            switch(this){
                case UNSUPPORTED:return chinese?"电视不支持此视频编码或规格":"Video encoding or format unsupported by this TV";
                case DECODE:return chinese?"视频解码失败":"Video decoding failed";
                case FILE:return chinese?"视频文件无法读取":"Unable to read video file";
                case TIMEOUT:return chinese?"视频加载超时":"Video loading timed out";
                case OUTPUT:return chinese?"视频画面输出失败":"Video output failed";
                case RELEASING:return chinese?"播放器资源尚未释放，暂时无法播放":"Player resources are still being released. Video is temporarily unavailable";
                case INTERRUPTED:return chinese?"视频播放已中断":"Video playback interrupted";
                default:return chinese?"视频播放失败":"Video playback failed";
            }
        }
        String hint(boolean chinese){
            if(this==RELEASING)return message(chinese);
            if(this==UNSUPPORTED)return message(chinese)+(chinese?"，请转换为兼容编码后重试":". Convert to a compatible encoding and retry.");
            if(this==DECODE)return message(chinese)+(chinese?"，可尝试转换编码，详情见诊断日志":". Try converting the encoding; see diagnostics for details.");
            return message(chinese)+(chinese?"，按确定键重试":". Press OK to retry.");
        }
    }
    private static final String TAG="QuietTVWallpaper";
    private final Activity activity;
    private final String diagnosticScope;
    private boolean compositeOutput,progressiveBlur,focusPaused,overlayPaused,pauseOnFocusLoss=true;
    private int progressiveStrength;
    private File sourceFile;
    private final FrameLayout host,frame;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService copies=createCopyWorker();
    private static ExecutorService createCopyWorker(){
        java.util.concurrent.ThreadPoolExecutor pool=new java.util.concurrent.ThreadPoolExecutor(0,1,30L,java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.LinkedBlockingQueue<>(),r->{Thread t=new Thread(r,"quiet-video-copy");t.setDaemon(true);return t;});
        pool.allowCoreThreadTimeOut(true);return pool;
    }
    private static final Handler worker=playbackWorker();
    private final BroadcastReceiver screen=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){screenChanged(Intent.ACTION_SCREEN_OFF.equals(i.getAction()));}};
    private Runnable stopDisplayObserver;
    private boolean wakeBroadcastPending=true;
    private int lastDisplayState;
    // Only the playback Looper reads or writes the decoder and its Surface.
    private static final PlaybackHandoff handoff=new PlaybackHandoff();
    private static final java.util.concurrent.atomic.AtomicInteger outputIds=new java.util.concurrent.atomic.AtomicInteger();
    private static Decoder decoder;
    // A grace period allows ordinary switches; a stalled native call must not collect new requests.
    private static volatile long releasingSince=-1;
    private static boolean releaseBlocked(){long started=releasingSince;return started>=0&&SystemClock.elapsedRealtime()-started>=500;}
    private final Object owner=new Object();
    private static final class Decoder {
        final Object owner;
        final PlaybackHandoff.Output outputId;
        final CountDownLatch detached;
        final WallpaperPlayback player;
        final Surface output;
        final boolean ownsOutput;
        String context;
        final String outputEvidence;
        Decoder(Object owner,PlaybackHandoff.Output outputId,CountDownLatch detached,WallpaperPlayback player,Surface output,boolean ownsOutput,String context,String outputEvidence){
            this.owner=owner;this.outputId=outputId;this.detached=detached;this.player=player;this.output=output;this.ownsOutput=ownsOutput;this.context=context;this.outputEvidence=outputEvidence;
        }
    }
    private WallpaperCatalog.Entry entry;
    private Listener listener;
    private Runnable framesChanged;
    void observeFrames(Runnable listener){framesChanged=listener;}
    boolean nativeOutput(){return target!=null&&!target.textureOutput;}
    int outputGeneration(){return generation;}
    boolean snapshotSupported(){return !nativeOutput()||Build.VERSION.SDK_INT>=24;}
    private Target target;
    private boolean enabled,screenOff,rendered,destroyed;
    private volatile boolean paused;
    private volatile int volume;
    void setSound(boolean enabled){setVolume(enabled?100:0);}
    void setVolume(int value){
        if(volume==value)return;
        volume=value;final int request=generation;
        if(!releaseBlocked())worker.post(()->{if(request==generation&&decoder!=null&&decoder.owner==owner)try{decoder.player.setVolume(volume);}catch(RuntimeException e){DiagnosticLog.error("wallpaper.video.sound_failed",e);main.post(()->fail(request,Failure.DECODE));}});
    }
    private volatile int generation;
    private final Runnable timeout=()->{
        if(!outputAllowed()){diagnosticState("timeout_deferred");return;}
        Target pending=target;
        boolean blocked=releaseBlocked();
        DiagnosticLog.info("wallpaper.video.timeout",context(generation)+" reason="+(blocked?"resource_release_pending":"first_frame_timeout")+" paused="+paused+" screenOff="+screenOff
            +" output="+(pending==null?"missing":pending.textureOutput?"texture":"surface")+" surfaceValid="+(pending!=null&&(pending.textureOutput?pending.texture!=null:pending.surface!=null&&pending.surface.isValid()))+" started="+(pending!=null&&pending.started)+" textureUpdated="+(pending!=null&&pending.updated)+" holder="+(pending==null?"unknown":pending.surfaceWidth+"x"+pending.surfaceHeight));
        final int request=generation;
        if(blocked){fail(request,Failure.RELEASING);return;}
        worker.post(()->{
            if(request!=generation)return;
            if(decoder!=null&&decoder.owner==owner&&decoder.player.retrySoftware("first_frame_timeout"))return;
            main.post(()->fail(request,Failure.TIMEOUT));
        });
    };
    private String context(int request){return "request="+request+" wallpaper="+VideoDiagnostics.wallpaper(entry==null?null:entry.id);}
    private boolean interactive(){PowerManager power=(PowerManager)activity.getSystemService(Context.POWER_SERVICE);return power!=null&&(Build.VERSION.SDK_INT>=20?power.isInteractive():power.isScreenOn());}
    private int displayState(){return Build.VERSION.SDK_INT>=20?Api20.state(activity):0;}
    boolean displayReady(){return interactive()&&(Build.VERSION.SDK_INT<20||displayState()==Display.STATE_ON);}
    private boolean outputAllowed(){return !screenOff&&displayReady()&&host.isShown()&&host.getWindowVisibility()==View.VISIBLE&&(!progressiveBlur||host.hasWindowFocus());}
    void diagnosticState(String phase){
        Target t=target;
        DiagnosticLog.info("wallpaper.video.state",context(generation)+" phase="+phase+" uptimeMs="+SystemClock.uptimeMillis()+" displayState="+displayState()+" interactive="+interactive()
            +" enabled="+enabled+" paused="+paused+" screenOff="+screenOff+" wakePending="+wakeBroadcastPending+" rendered="+rendered+" sound="+(volume>0)+" volume="+volume
            +" window="+host.getWindowVisibility()+" shown="+host.isShown()+" focus="+host.hasWindowFocus()+" output="+(t==null?"missing":t.textureOutput?"texture":"surface")
            +" epoch="+(t==null?-1:t.epoch)+" preparing="+(t!=null&&t.preparing)+" started="+(t!=null&&t.started)+" updated="+(t!=null&&t.updated)
            +" surfaceValid="+(t!=null&&(t.textureOutput?t.texture!=null:t.surface!=null&&t.surface.isValid()))+" holder="+(t==null?"unknown":t.surfaceWidth+"x"+t.surfaceHeight)+" evidence=state_only");
    }
    private void sleepOutput(){screenOff=true;wakeBroadcastPending=true;if(target!=null)release(true);}
    private void screenChanged(boolean off){
        if(destroyed)return;
        if(off){diagnosticState("screen_off");sleepOutput();return;}
        screenOff=!interactive();diagnosticState("screen_on");
        if(!wakeBroadcastPending){resumeOutput();return;}
        wakeBroadcastPending=false;
        // Some TVs resume HOME and report a frame before delivering SCREEN_ON. Retire that
        // output once, under a submitted cover, instead of reusing its old preparing/ready flags.
        if(enabled&&!paused&&target!=null&&listener!=null){
            final int request=++generation;rendered=false;main.removeCallbacks(timeout);listener.stopped();
            listener.cover(()->{
                if(request!=generation||destroyed||paused||!enabled)return;
                diagnosticState("wake_rebind");release(true);start();
            });
        }else start();
    }
    private void displayChanged(){
        if(destroyed)return;int state=displayState();if(state==lastDisplayState)return;lastDisplayState=state;
        diagnosticState("display_changed");
        if(state==Display.STATE_OFF||state==Display.STATE_DOZE||state==Display.STATE_DOZE_SUSPEND)sleepOutput();
        else if(state==Display.STATE_ON)resumeOutput();
    }
    private void resumeOutput(){
        if(destroyed||!enabled||paused)return;
        screenOff=!interactive();start();if(target!=null)firstFrame(target);
        if(target!=null&&!rendered&&outputAllowed()){main.removeCallbacks(timeout);main.postDelayed(timeout,8000);}
    }
    void setPauseOnFocusLoss(boolean enabled){pauseOnFocusLoss=enabled;}
    void setOverlayPaused(boolean value){
        if(overlayPaused==value)return;
        overlayPaused=value;
        setPaused(value);
    }
    private void windowFocusChanged(boolean focused){
        if(pauseOnFocusLoss){
            if(!focused&&enabled&&!paused){focusPaused=true;setPaused(true);}
            else if(focused&&focusPaused&&!overlayPaused){focusPaused=false;setPaused(false);}
        }
        if(focused&&!overlayPaused)resumeOutput();
        if(enabled)diagnosticState(focused?"focus_gain":"focus_loss");
    }
    @android.annotation.TargetApi(20) private static final class Api20 {
        static int state(Activity activity){return activity.getWindowManager().getDefaultDisplay().getState();}
        static Runnable observe(Activity activity,Handler handler,Runnable changed){
            DisplayManager manager=(DisplayManager)activity.getSystemService(Context.DISPLAY_SERVICE);
            int id=activity.getWindowManager().getDefaultDisplay().getDisplayId();
            DisplayManager.DisplayListener listener=new DisplayManager.DisplayListener(){public void onDisplayAdded(int display){}public void onDisplayRemoved(int display){}public void onDisplayChanged(int display){if(display==id)changed.run();}};
            manager.registerDisplayListener(listener,handler);return ()->manager.unregisterDisplayListener(listener);
        }
    }
    private static Handler playbackWorker(){
        HandlerThread thread=new HandlerThread("QuietTV-wallpaper");thread.start();return new Handler(thread.getLooper());
    }
    static boolean textureOutput(int sdk,boolean legacy,boolean composite){return composite||(legacy?sdk<17:sdk<27);}
    private boolean textureOutput(boolean composite){return textureOutput(composite,entry);}
    private boolean textureOutput(boolean composite,WallpaperCatalog.Entry candidate){return textureOutput(Build.VERSION.SDK_INT,BuildConfig.LEGACY_19,composite||progressiveBlur||BuildConfig.LEGACY_19&&candidate!=null&&candidate.rotation!=0);}
    boolean outputModeChanges(boolean composite){return textureOutput(compositeOutput)!=textureOutput(composite);}
    /** The caller submits an opaque cover before replacing a visible output. */
    void setCompositeOutput(boolean composite){
        boolean change=outputModeChanges(composite);compositeOutput=composite;
        if(change&&enabled){release();start();}
    }

    void progressive(boolean enabled,int strength){
        boolean requested=enabled&&WallpaperGpuSupport.available(activity);progressiveStrength=Math.max(0,Math.min(100,strength));
        if(progressiveBlur==requested){if(target!=null&&target.view instanceof WallpaperGpuView)((WallpaperGpuView)target.view).strength(progressiveStrength);return;}
        progressiveBlur=requested;if(!this.enabled||target==null)return;
        final int request=++generation;rendered=false;main.removeCallbacks(timeout);Listener previous=listener;if(previous!=null)previous.stopped();
        Runnable replace=()->{if(request!=generation||destroyed||!this.enabled)return;release();start();};if(previous!=null)previous.cover(replace);else replace.run();
    }
    VideoWallpaperPlayer(Activity activity,FrameLayout host){this(activity,host,false);}
    VideoWallpaperPlayer(Activity activity,FrameLayout host,boolean compositeOutput){
        this(activity,host,compositeOutput,null);
    }
    VideoWallpaperPlayer(Activity activity,FrameLayout host,boolean compositeOutput,String diagnosticScope){
        this.activity=activity;this.host=host;this.compositeOutput=compositeOutput;this.diagnosticScope=diagnosticScope;
        frame=new FrameLayout(activity){
            @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility==View.VISIBLE)main.post(VideoWallpaperPlayer.this::resumeOutput);}
            @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);VideoWallpaperPlayer.this.windowFocusChanged(focused);}
        };frame.setClipChildren(true);frame.setVisibility(View.GONE);host.addView(frame,new FrameLayout.LayoutParams(-1,-1));
        host.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->layout());
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);activity.registerReceiver(screen,filter);
        lastDisplayState=displayState();if(Build.VERSION.SDK_INT>=20)stopDisplayObserver=Api20.observe(activity,main,this::displayChanged);
    }
    void play(WallpaperCatalog.Entry entry,Listener listener){play(entry,null,listener);}
    void play(WallpaperCatalog.Entry entry,File source,Listener listener){
        sourceFile=source;
        if(destroyed)return;
        if(releaseBlocked()){listener.failed(Failure.RELEASING);return;}
        if(requested(entry.id)){this.listener=listener;if(rendered)listener.ready();else start();return;}
        boolean nextTexture=textureOutput(compositeOutput,entry);
        boolean reuseTarget=!BuildConfig.LEGACY_19&&target!=null&&!target.retired&&target.textureOutput==nextTexture
            &&(nextTexture?target.texture!=null:(target.surface!=null&&target.surface.isValid()));
        if(reuseTarget){
            ++generation;main.removeCallbacks(timeout);rendered=false;
            if(this.listener!=null)this.listener.stopped();
            this.entry=entry;this.listener=listener;enabled=true;screenOff=!interactive();
            target.request=generation;target.preparing=false;target.started=false;target.updated=false;target.softwareFallback=false;target.reusedOutput=true;
            target.unappliedRotation=VideoGeometry.manualRotation(Build.VERSION.SDK_INT,entry.rotation)?entry.rotation:0;
            target.aspect=VideoGeometry.aspect(entry.width,entry.height,entry.pixelRatio,entry.rotation);
            frame.setVisibility(View.VISIBLE);start();return;
        }
        release();this.entry=entry;this.listener=listener;enabled=true;
        screenOff=!interactive();
        frame.setVisibility(View.VISIBLE);start();
    }
    boolean requested(String id){return enabled&&!releaseBlocked()&&entry!=null&&entry.id.equals(id);}
    boolean ready(){return rendered;}
    boolean visible(){return enabled&&frame.getVisibility()==View.VISIBLE;}
    private volatile boolean reportLoop;
    void reportLoop(boolean enabled){
        if(!BuildConfig.LEGACY_19||reportLoop==enabled)return;
        reportLoop=enabled;
        final int request=generation;
        worker.post(()->{
            if(request==generation&&decoder!=null&&decoder.owner==owner)decoder.player.reportLoop(enabled);
        });
    }
    void setPaused(boolean value){
        paused=value;final int request=generation;final String diagnosticContext=context(request);
        if(!value)screenOff=!interactive();
        main.removeCallbacks(timeout);
        // Detach native output before an obscured window can destroy its Surface on the UI thread.
        // Keep the SurfaceView attached under the cover; resume must await a fresh decoder frame.
        if(target!=null&&target.view instanceof WallpaperGpuView)((WallpaperGpuView)target.view).active(!value);
        if(value&&enabled&&target!=null&&(!target.textureOutput||target.request!=generation)){release(target.request!=generation);return;}
        if(!releaseBlocked())worker.post(()->{if(request==generation&&decoder!=null&&decoder.owner==owner)try{decoder.player.setPaused(value);}catch(RuntimeException e){DiagnosticLog.error("wallpaper.video.pause_failed",diagnosticContext+" paused="+value+" "+VideoDiagnostics.failureDetails(e),e);main.post(()->fail(request,Failure.DECODE));}});
        if(!value){start();if(target!=null)firstFrame(target);if(enabled&&!rendered&&!screenOff)main.postDelayed(timeout,8000);}
    }
    Bitmap captureCurrentFrame(int maxWidth,int maxHeight){
        Target captured=target;
        if(captured==null||!rendered||!current(captured)||!captured.textureOutput||captured.unappliedRotation!=0)return null;
        int viewWidth=captured.view.getWidth(),viewHeight=captured.view.getHeight();
        if(viewWidth<=0||viewHeight<=0)return null;
        float aspect=captured.aspect>0f?captured.aspect:viewWidth/(float)viewHeight;
        int targetWidth,targetHeight;
        if(aspect>=maxWidth/(float)maxHeight){
            targetWidth=Math.min(maxWidth,viewWidth);
            targetHeight=Math.max(1,Math.round(targetWidth/aspect));
        }else{
            targetHeight=Math.min(maxHeight,viewHeight);
            targetWidth=Math.max(1,Math.round(targetHeight*aspect));
        }
        try{
            Bitmap bitmap=((TextureView)captured.view).getBitmap(targetWidth,targetHeight);
            if(bitmap==null)return null;
            if(!hasPixels(bitmap)){bitmap.recycle();return null;}
            return bitmap;
        }catch(RuntimeException|OutOfMemoryError ignored){return null;}
    }
    void sourceSnapshot(Snapshot callback){
        Target captured=target;if(captured==null||!(captured.view instanceof WallpaperGpuView)){snapshot(callback);return;}
        if(!rendered||!current(captured)||captured.view.getWidth()==0||captured.view.getHeight()==0){callback.ready(null);return;}
        int request=generation;float scale=Math.min(1f,WallpaperBackdropCache.MAX_EDGE/(float)Math.max(captured.view.getWidth(),captured.view.getHeight()));
        ((WallpaperGpuView)captured.view).sourceSnapshot(Math.max(1,Math.round(captured.view.getWidth()*scale)),Math.max(1,Math.round(captured.view.getHeight()*scale)),bitmap->{if(bitmap==null){callback.ready(null);return;}if(rendered&&current(captured,request))callback.ready(bitmap);else{bitmap.recycle();callback.ready(null);}});
    }
    void snapshot(Snapshot callback){
        Target captured=target;
        if(captured==null||!rendered||!current(captured)||captured.view.getWidth()==0||captured.view.getHeight()==0){callback.ready(null);return;}
        float scale=Math.min(1f,WallpaperBackdropCache.MAX_EDGE/(float)Math.max(captured.view.getWidth(),captured.view.getHeight()));
        int width=Math.max(1,Math.round(captured.view.getWidth()*scale)),height=Math.max(1,Math.round(captured.view.getHeight()*scale));
        snapshot(width,height,callback);
    }
    void snapshot(int width,int height,Snapshot callback){
        Target captured=target;final int request=generation;
        if(captured==null||!rendered||!current(captured)||captured.view.getWidth()==0||captured.view.getHeight()==0){snapshotEvidence("output_unavailable");callback.ready(null);return;}
        if(captured.textureOutput){
            Bitmap image=null;try{image=((TextureView)captured.view).getBitmap(width,height);}catch(RuntimeException|OutOfMemoryError ignored){}
            if(image==null){snapshotEvidence("texture_bitmap_null");callback.ready(null);return;}
            Bitmap copy=image;
            copies.execute(()->{
                boolean copied=false;try{copied=hasPixels(copy);}catch(RuntimeException|OutOfMemoryError ignored){}
                boolean validCopy=copied;
                main.post(()->{if(validCopy&&rendered&&current(captured,request)){snapshotEvidence("texture_pixels_ready");callback.ready(copy);}else{snapshotEvidence(validCopy?"texture_generation_or_state_changed":"texture_pixels_transparent");copy.recycle();callback.ready(null);}});
            });return;
        }
        if(Build.VERSION.SDK_INT<24){snapshotEvidence("native_snapshot_unsupported");callback.ready(null);return;}
        // Preserve the native view's aspect; the wallpaper snapshot applies the viewport crop.
        float scale=Math.min(width/(float)captured.view.getWidth(),height/(float)captured.view.getHeight());
        int copyWidth=Math.max(1,Math.round(captured.view.getWidth()*scale)),copyHeight=Math.max(1,Math.round(captured.view.getHeight()*scale));
        Surface surface=((SurfaceView)captured.view).getHolder().getSurface();
        // Android 12 copies before posting the callback. Keep the request itself off the UI and decoder Loopers.
        copies.execute(()->{
            if(request!=generation){snapshotEvidence("copy_generation_changed");main.post(()->callback.ready(null));return;}
            Bitmap image;
            try{image=Bitmap.createBitmap(copyWidth,copyHeight,Bitmap.Config.ARGB_8888);}catch(OutOfMemoryError e){snapshotEvidence("copy_allocation_failed");main.post(()->callback.ready(null));return;}
            try{Api24.copy(surface,image,main,success->{
                if(success&&rendered&&current(captured,request))callback.ready(image);else{image.recycle();callback.ready(null);}
            });}catch(RuntimeException e){snapshotEvidence("pixel_copy_exception");image.recycle();main.post(()->callback.ready(null));}
        });
    }
    private void snapshotEvidence(String reason){if(DiagnosticProbe.allow("wallpaper.snapshot",1000))DiagnosticProbe.observed("wallpaper.snapshot",context(generation)+" reason="+reason+" evidence=readback_not_presentation");}
    // API21-23 can return an allocated but transparent bitmap when texture copying fails.
    // A decoded black frame is opaque and must remain valid.
    static boolean hasPixels(Bitmap image){
        int width=image.getWidth();int[] row=new int[width];
        for(int y=0;y<image.getHeight();y++){
            image.getPixels(row,0,width,0,y,width,1);
            for(int pixel:row)if((pixel>>>24)!=0)return true;
        }
        return false;
    }
    @android.annotation.TargetApi(24) private static final class Api24 {
        interface Result {void ready(boolean success);}
        static void copy(Surface surface,Bitmap image,Handler handler,Result result){
            Trace.beginSection("QuietTV.PixelCopy");
            try{PixelCopy.request(surface,image,status->{if(DiagnosticProbe.allow("wallpaper.pixel_copy",1000))DiagnosticProbe.observed("wallpaper.blur.pixel_copy","status="+status+" width="+image.getWidth()+" height="+image.getHeight()+" success="+(status==PixelCopy.SUCCESS));result.ready(status==PixelCopy.SUCCESS);},handler);}finally{Trace.endSection();}
        }
    }
    void stop(){enabled=false;release();if(target==null)frame.setVisibility(View.GONE);entry=null;listener=null;}
    void destroy(){
        if(destroyed)return;destroyed=true;stop();copies.shutdownNow();activity.unregisterReceiver(screen);if(stopDisplayObserver!=null)stopDisplayObserver.run();main.removeCallbacksAndMessages(null);
    }
    private boolean current(Target candidate){return candidate==target&&candidate.request==generation&&!candidate.retired&&enabled&&!screenOff&&!destroyed;}
    private boolean current(Target candidate,int request){return candidate.request==request&&current(candidate);}
    private void invalidateSurfaceFrame(){
        if(!rendered)return;rendered=false;
        if(listener!=null)listener.stopped();
        main.removeCallbacks(timeout);if(enabled&&!paused&&!screenOff)main.postDelayed(timeout,8000);
    }
    private void layout(){
        if(entry==null||target==null||host.getWidth()==0||host.getHeight()==0)return;
        float videoAspect=target.aspect,viewAspect=host.getWidth()/(float)host.getHeight();
        if(!target.textureOutput){
            int width=host.getWidth(),height=host.getHeight();
            FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)target.view.getLayoutParams();
            int croppedWidth=Math.round(width*Math.max(1f,videoAspect/viewAspect)),croppedHeight=Math.round(height*Math.max(1f,viewAspect/videoAspect));
            if(params.width!=croppedWidth||params.height!=croppedHeight){
                target.surfaceWidth=target.surfaceHeight=0;
                invalidateSurfaceFrame();
                params.width=croppedWidth;params.height=croppedHeight;target.view.setLayoutParams(params);
            }return;
        }
        Matrix crop=new Matrix();
        if(target.unappliedRotation!=0){
            crop.setRotate(target.unappliedRotation,host.getWidth()/2f,host.getHeight()/2f);
            android.graphics.RectF bounds=new android.graphics.RectF(0,0,host.getWidth(),host.getHeight());crop.mapRect(bounds);
            crop.postScale(host.getWidth()/bounds.width(),host.getHeight()/bounds.height(),host.getWidth()/2f,host.getHeight()/2f);
        }
        crop.postScale(Math.max(1f,videoAspect/viewAspect),Math.max(1f,viewAspect/videoAspect),host.getWidth()/2f,host.getHeight()/2f);
        // Crop the texture, not an oversized View/layer (portrait video on a 4K UI can exceed GPU limits).
        ((TextureView)target.view).setTransform(crop);
    }
    private void start(){
        if(destroyed||!enabled||paused||entry==null||!outputAllowed())return;
        if(releaseBlocked()){fail(generation,Failure.RELEASING);return;}
        boolean textureOutput=textureOutput(compositeOutput);
        if(target!=null){
            if(target.preparing)return;
            if(target.textureOutput){
                target.aspect=VideoGeometry.aspect(entry.width,entry.height,entry.pixelRatio,entry.rotation);layout();
                if(target.texture!=null)begin(target,entry);
                main.removeCallbacks(timeout);main.postDelayed(timeout,8000);return;
            }
            if(!target.textureOutput&&!textureOutput){
                target.aspect=VideoGeometry.aspect(entry.width,entry.height,entry.pixelRatio,entry.rotation);layout();
                if(target.surface!=null&&target.surface.isValid())begin(target,entry);
                main.removeCallbacks(timeout);main.postDelayed(timeout,8000);return;
            }
            Target old=target;target=null;retire(old);frame.removeView(old.view);
        }
        Target next=new Target(++generation);target=next;
        frame.addView(next.view,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));layout();
        next.view.post(()->{if(next.textureOutput&&current(next)&&!next.view.isHardwareAccelerated()){DiagnosticLog.info("wallpaper.video.output_failed",context(next.request)+" reason=hardware_acceleration_unavailable");fail(next.request,Failure.OUTPUT);}});
        main.postDelayed(timeout,8000);
    }
    private final class Target implements TextureView.SurfaceTextureListener,SurfaceHolder.Callback {
        final PlaybackHandoff.Output outputId=new PlaybackHandoff.Output();
        final int epoch;
        int request;
        final View view;
        final boolean textureOutput;
        final String outputEvidence;
        volatile boolean retired,released;
        volatile SurfaceTexture texture;
        volatile Surface surface;
        boolean preparing,started,updated,softwareFallback,reusedOutput;
        int unappliedRotation;
        int surfaceWidth,surfaceHeight;
        float aspect;
        final float[] transform=new float[16];
        Target(int request){
            this.request=request;epoch=request;aspect=VideoGeometry.aspect(entry.width,entry.height,entry.pixelRatio,entry.rotation);
            // API17+ platform playback supplies a rendering-start event for native output.
            // Composited previews and legacy rotation retain their texture path.
            textureOutput=textureOutput(compositeOutput);
            outputEvidence=diagnosticScope==null?"":" outputId="+outputIds.incrementAndGet()+" scope="+diagnosticScope
                +" outputPath="+(textureOutput?(progressiveBlur?"gles":"texture_view"):"surface_view");
            if(!BuildConfig.LEGACY_19&&VideoGeometry.manualRotation(Build.VERSION.SDK_INT,entry.rotation))unappliedRotation=entry.rotation;
            if(textureOutput&&progressiveBlur){
                WallpaperGpuView gpu=new WallpaperGpuView(activity,new WallpaperGpuView.Listener(){public void ready(){}public void failed(String detail){}},new WallpaperGpuView.VideoSurface(){
                    public void available(SurfaceTexture input,int width,int height){onSurfaceTextureAvailable(input,width,height);}
                    public void presented(SurfaceTexture input){onSurfaceTextureUpdated(input);}
                    public void destroyed(SurfaceTexture input){onSurfaceTextureDestroyed(input);}
                    public void failed(String detail){if(current(Target.this)){DiagnosticLog.info("wallpaper.video.gpu_unavailable",detail);fail(Target.this.request,Failure.OUTPUT);}}
                    public void lifecycle(String phase,String resource,SurfaceTexture texture,int width,int height){textureLifecycle(phase,resource,texture,width,height);}
                });
                gpu.strength(progressiveStrength);gpu.active(!paused);view=gpu;
            }
            else if(textureOutput){TextureView textureView=new TextureView(activity);textureView.setSurfaceTextureListener(this);view=textureView;}
            else{SurfaceView surfaceView=new SurfaceView(activity);if(Build.VERSION.SDK_INT>=34)Api34.attachedLifecycle(surfaceView);surfaceView.getHolder().addCallback(this);view=surfaceView;}
            view.setKeepScreenOn(false);view.setFocusable(false);androidx.core.view.ViewCompat.setImportantForAccessibility(view,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override public void surfaceCreated(SurfaceHolder holder){surface=holder.getSurface();surfaceWidth=surfaceHeight=0;surfaceEvent("created");if(current(this))begin(this,entry);}
        @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){
            if(retired)return;
            surfaceWidth=width;surfaceHeight=height;surfaceEvent("changed");
            if(current(this)){
                if(width<=0||height<=0){invalidateSurfaceFrame();return;}
                begin(this,entry);firstFrame(this);
            }
        }
        @Override public void surfaceDestroyed(SurfaceHolder holder){
            surface=null;surfaceWidth=surfaceHeight=0;surfaceEvent("destroyed");
            detached();
            // Wait only for this output's detachment, not the global decoder retirement queue.
            try{
                if(!outputId.retire().await(400,TimeUnit.MILLISECONDS))DiagnosticLog.info("wallpaper.video.detach_timeout","surface destroyed before detachment confirmed");
            }catch(InterruptedException e){Thread.currentThread().interrupt();}
        }
        private void surfaceEvent(String phase){DiagnosticLog.info("wallpaper.video.surface",context(request)+outputEvidence+" epoch="+epoch+" phase="+phase+" view="+view.getWidth()+"x"+view.getHeight()+" holder="+surfaceWidth+"x"+surfaceHeight+" evidence=holder_callback_not_buffer_or_presentation");}
        @Override public void onSurfaceTextureAvailable(SurfaceTexture texture,int width,int height){
            this.texture=texture;
            textureLifecycle("texture_available","decoder_input",texture,width,height);
            if(!current(this)){retire(this);return;}
            if(!view.isHardwareAccelerated()){DiagnosticLog.info("wallpaper.video.output_failed",context(request)+" reason=hardware_acceleration_unavailable");fail(request,Failure.OUTPUT);return;}
            begin(this,entry);
        }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture,int width,int height){}
        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture){
            // Returning false keeps the producer's queue alive until its owning Looper has released it.
            textureLifecycle("texture_destroy_callback","decoder_input",texture,0,0);
            detached();return false;
        }
        private void detached(){
            retire(this);
            if(this==target){
                ++generation;target=null;rendered=false;main.removeCallbacks(timeout);
                if(listener!=null)listener.stopped();
                main.post(()->{frame.removeView(view);start();});
            }
        }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture texture){
            if(this.texture!=texture||!current(this))return;
            if(BuildConfig.LEGACY_19&&entry.rotation!=0){
                texture.getTransformMatrix(transform);
                // Producers may apply metadata rotation after their first update, or omit it entirely.
                int rotation=(entry.rotation%180!=0?Math.abs(transform[0])>.001f:transform[0]>0)?entry.rotation:0;
                if(unappliedRotation!=rotation){unappliedRotation=rotation;layout();}
            }
            updated=true;firstFrame(this);if(framesChanged!=null)framesChanged.run();
        }
        void releaseTexture(){
            SurfaceTexture retiring=texture;
            if(released||retiring==null)return;
            released=true;
            if(view instanceof WallpaperGpuView)((WallpaperGpuView)view).releaseInput(retiring);
            else{
                retiring.release();
                textureLifecycle("texture_release_returned","decoder_input",retiring,0,0);
            }
        }
        void textureLifecycle(String phase,String resource,SurfaceTexture texture,int width,int height){
            if(outputEvidence.isEmpty()||!DiagnosticLog.recording())return;
            String detail="phase="+phase+outputEvidence+" resource="+resource;
            if(texture!=null)detail+=" textureId="+Integer.toHexString(System.identityHashCode(texture));
            if(width>0&&height>0)detail+=" viewSize="+width+"x"+height;
            DiagnosticLog.info("wallpaper.output.lifecycle",detail);
        }
    }
    @androidx.annotation.RequiresApi(34) private static final class Api34 {
        static void attachedLifecycle(SurfaceView view){view.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT);}
    }
    private void begin(Target next,WallpaperCatalog.Entry selected){
        if(!current(next)||next.preparing||paused||!outputAllowed())return;
        if(releaseBlocked()){fail(generation,Failure.RELEASING);return;}
        next.preparing=true;final int request=next.request;final String diagnosticContext="request="+request+" wallpaper="+VideoDiagnostics.wallpaper(selected.id)+next.outputEvidence;
        File file=sourceFile!=null?sourceFile:selected.custom()?WallpaperStore.get(activity).file(selected.id):null;
        Log.i(TAG,"prepare request="+next.request);DiagnosticLog.info("media.evidence.use",diagnosticContext+" transfer="+selected.diagnosticTransfer+" fingerprint="+selected.diagnosticFingerprint+" fingerprintStage=imported_source_bytes actualFileContent=not_rehashed");DiagnosticLog.info("wallpaper.video.prepare",diagnosticContext+" mime="+VideoDiagnostics.mime(selected.videoMime)+" size="+selected.width+"x"+selected.height+" fps="+selected.fps+" backend="+(BuildConfig.LEGACY_19?"platform":"media3")+" output="+(next.textureOutput?"texture":"surface")+" source="+(file==null?"asset":"local")+" filePresent="+(file==null?"unknown":file.isFile())+" bytes="+(file==null?-1:file.length()));
        final PlaybackEvents playbackEvents=new PlaybackEvents(){
            @Override public void looped(){main.post(()->{
                if(current(next,request)&&listener!=null)listener.looped();
            });}
            @Override public void ready(){main.post(()->{
                if(!current(next,request))return;
                next.started=true;
                if(next.textureOutput&&next.reusedOutput){
                    next.updated=false;next.reusedOutput=false;
                    main.postDelayed(()->{
                        if(current(next,request)&&next.started&&!rendered){next.updated=true;firstFrame(next);}
                    },120);
                }
                firstFrame(next);
            });}
            @Override public void failed(Failure reason){main.post(()->fail(request,reason));}
            @Override public void retrying(){main.post(()->{
                if(!current(next,request))return;
                rendered=false;next.started=false;next.updated=false;next.softwareFallback=true;
                if(listener!=null)listener.stopped();
                main.removeCallbacks(timeout);if(!paused&&outputAllowed())main.postDelayed(timeout,8000);
            });}
            @Override public void size(int width,int height,float pixelRatio){main.post(()->{if(current(next,request)&&width>0&&height>0){DiagnosticLog.info("wallpaper.video.output_size",diagnosticContext+" size="+width+"x"+height+" pixelRatio="+pixelRatio+" evidence=video_size_callback_only");next.aspect=VideoGeometry.aspect(width,height,pixelRatio,0);layout();}});}
        };
        worker.post(()->handoff.submit(done->{
            if(request!=generation||next.retired){done.run();return;}
            if(!BuildConfig.LEGACY_19&&decoder!=null&&decoder.owner==owner&&decoder.outputId==next.outputId&&decoder.player.canReuse(selected.rotation)){
                try{
                    if(decoder.player.switchSource(file,selected,diagnosticContext,volume,paused,playbackEvents)){
                        decoder.context=diagnosticContext;
                        DiagnosticLog.info("wallpaper.video.switch",diagnosticContext+" phase=reuse_player output="+(next.textureOutput?"texture":"surface"));
                        main.post(()->{if(current(next,request)&&!paused){main.removeCallbacks(timeout);main.postDelayed(timeout,8000);}});
                        done.run();return;
                    }
                }catch(IOException|RuntimeException e){
                    DiagnosticLog.error("wallpaper.video.switch_failed",diagnosticContext+" "+VideoDiagnostics.failureDetails(e),e);
                }
            }
            releaseDecoder(()->{
                if(request!=generation||next.retired){done.run();return;}
                CountDownLatch detached=next.outputId.acquire();
                if(detached==null){main.post(()->fail(request,Failure.OUTPUT));done.run();return;}
                Surface output=null;
                try{
                    output=next.textureOutput?new Surface(next.texture):next.surface;
                    if(next.textureOutput)surfaceLifecycle("surface_created",next.outputEvidence);
                    if(output==null||!output.isValid()){DiagnosticLog.info("wallpaper.video.output_failed",diagnosticContext+" reason=invalid_surface");main.post(()->fail(request,Failure.OUTPUT));return;}
                    WallpaperPlayback player=new WallpaperPlayback(activity.getApplicationContext(),worker,output,file,selected,diagnosticContext,playbackEvents);
                    decoder=new Decoder(owner,next.outputId,detached,player,output,next.textureOutput,diagnosticContext,next.outputEvidence);
                    main.post(()->{if(current(next,request)&&!paused){main.removeCallbacks(timeout);main.postDelayed(timeout,8000);}});
                    player.setVolume(volume);player.setPaused(paused);player.reportLoop(reportLoop);player.prepare();
                }catch(IOException|RuntimeException e){DiagnosticLog.error("wallpaper.video.prepare_failed",diagnosticContext+" "+VideoDiagnostics.failureDetails(e),e);main.post(()->fail(request,e instanceof IOException?Failure.FILE:Failure.DECODE));}
                finally{if(decoder==null){detached.countDown();if(next.textureOutput&&output!=null)releaseSurface(output,next.outputEvidence);}done.run();}
            });
        }));
    }
    private void firstFrame(Target next){
        if(!current(next)||paused||!next.started||rendered)return;
        if(!outputAllowed()){diagnosticState("frame_deferred");return;}
        boolean outputReady=next.textureOutput?next.updated:next.surfaceWidth>0&&next.surfaceHeight>0&&next.surface!=null&&next.surface.isValid();
        if(!outputReady)return;
        rendered=true;main.removeCallbacks(timeout);Log.i(TAG,"first frame request="+next.request);DiagnosticLog.info("wallpaper.video.rendered",context(next.request)+next.outputEvidence+" output="+(next.textureOutput?"texture":"surface")+" epoch="+next.epoch+" holder="+next.surfaceWidth+"x"+next.surfaceHeight+" evidence="+(next.softwareFallback?"software_rendered_first_frame_callback":BuildConfig.LEGACY_19?(Build.VERSION.SDK_INT>=17?"platform_rendering_start_callback":"platform_prepared_and_texture_updated"):"rendered_first_frame_callback"));
        diagnosticState("first_frame");
        final int request=next.request;
        main.post(()->{if(current(next,request)&&rendered&&listener!=null)listener.ready();});
    }
    private void fail(int request,Failure reason){
        if(request!=generation||!enabled||destroyed)return;
        rendered=false;main.removeCallbacks(timeout);Log.w(TAG,"video unavailable request="+request+" reason="+reason);DiagnosticLog.info("wallpaper.video.failed",context(request)+" reason="+reason.name()+" paused="+paused+" screenOff="+screenOff);
        // A service death does not invalidate the media. Keep this request enabled so the
        // existing screen/focus/resume hooks can rebind it, without changing the saved selection.
        if(reason==Failure.INTERRUPTED){release(true);return;}
        enabled=false;
        Listener failed=listener;release();
        if(failed!=null)failed.failed(reason);
    }
    private void release(){release(false);}
    private void release(boolean discardOutput){
        ++generation;main.removeCallbacks(timeout);rendered=false;
        if(listener!=null)listener.stopped();
        Target old=target;
        if(old!=null&&!old.textureOutput&&!destroyed&&!discardOutput){
            // Keep the native output attached under the opaque cover while retiring only the decoder.
            // Removing/readding SurfaceView also changes the window's transparent region.
            old.request=generation;old.preparing=false;old.started=false;old.updated=false;old.reusedOutput=false;
            if(!releaseBlocked())worker.post(()->handoff.submit(this::releasePlayer));return;
        }
        target=null;
        if(old!=null){retire(old);frame.removeView(old.view);}
        else if(!releaseBlocked())worker.post(()->handoff.submit(this::releasePlayer));
    }
    private void retire(Target old){
        if(old.view instanceof WallpaperGpuView)((WallpaperGpuView)old.view).destroy();
        if(old.retired){if(old.outputId.retire().getCount()==0)old.releaseTexture();return;}
        old.retired=true;
        if(old.outputId.retire().getCount()==0){old.releaseTexture();return;}
        Runnable cleanup=()->handoff.submit(done->{
            if(decoder!=null&&decoder.outputId==old.outputId)releasePlayer(()->{try{old.releaseTexture();}finally{done.run();}});
            else{try{old.releaseTexture();}finally{done.run();}}
        });
        // A late detach after destroy has no decoder left; its texture still belongs to this target.
        if(!worker.post(cleanup))old.releaseTexture();
    }
    private void releasePlayer(Runnable completed){
        if(decoder==null||decoder.owner!=owner){completed.run();return;}releaseDecoder(completed);
    }
    private static void releaseDecoder(Runnable completed){
        Decoder old=decoder;decoder=null;
        if(old==null){completed.run();return;}
        releasingSince=SystemClock.elapsedRealtime();
        final java.util.concurrent.atomic.AtomicBoolean finished=new java.util.concurrent.atomic.AtomicBoolean();
        Runnable retired=()->{
            if(!finished.compareAndSet(false,true))return;
            old.detached.countDown();
            try{if(old.ownsOutput)releaseSurface(old.output,old.outputEvidence);}
            finally{DiagnosticLog.info("wallpaper.video.detach",old.context+" phase=release_complete");releasingSince=-1;completed.run();}
        };
        // A failed release must not be treated as acknowledgement of Surface ownership.
        try{boolean acknowledged=old.player.detachOutput();if(acknowledged)old.detached.countDown();DiagnosticLog.info("wallpaper.video.detach",old.context+" phase=detach_result acknowledged="+acknowledged);old.player.release(retired);}
        catch(RuntimeException e){DiagnosticLog.error("wallpaper.video.release_failed",old.context+" "+VideoDiagnostics.failureDetails(e),e);retired.run();}
    }
    private static void releaseSurface(Surface surface,String outputEvidence){
        surface.release();
        surfaceLifecycle("surface_release_returned",outputEvidence);
    }
    private static void surfaceLifecycle(String phase,String outputEvidence){
        if(!outputEvidence.isEmpty()&&DiagnosticLog.recording())DiagnosticLog.info("wallpaper.output.lifecycle","phase="+phase+outputEvidence+" resource=decoder_surface");
    }
}
