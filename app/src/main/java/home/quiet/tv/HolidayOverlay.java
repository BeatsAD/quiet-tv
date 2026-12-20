package home.quiet.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;

/** One non-interactive layer for the live desktop, still preview and animation picker. */
@android.annotation.SuppressLint("ViewConstructor")
final class HolidayOverlay extends View {
    static final ExecutorService WORK=SerialWorker.daemon("quiet-holiday",30);
    static final int DURATION=9000;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final HomeHeaderView header;
    private final Runnable finish=this::end;
    View progress;
    private HolidayScene scene;
    private Runnable complete;
    private boolean still,displayed;
    private long start;
    private volatile int generation;

    static final class Media {
        final Bitmap[] pictures;
        final Bitmap motion;
        Media(Bitmap[] pictures,Bitmap motion){this.pictures=pictures;this.motion=motion;}
    }

    static Media load(Context context,HolidayTheme theme){
        if(theme==null)return new Media(null,null);
        DesktopMedia.use(context,"holiday");
        String[] files=theme.images();
        Bitmap[] pictures=new Bitmap[files.length];
        for(int i=0;i<pictures.length;i++){
            try(InputStream input=DesktopMedia.image(context,HolidayTheme.asset(files[i]))){
                pictures[i]=BitmapFactory.decodeStream(input);
                if(pictures[i]==null)return new Media(null,null);
                pictures[i].setDensity(Bitmap.DENSITY_NONE);
            }catch(IOException|RuntimeException|OutOfMemoryError failure){
                DiagnosticLog.info("holiday.image","state=text_only");
                return new Media(null,null);
            }
        }
        // A reusable half-scale foreground bounds the cost even on a 4K HOME surface.
        Bitmap motion=null;
        if(theme.animated()){
            try{motion=Bitmap.createBitmap(960,377,Bitmap.Config.ARGB_8888);}
            catch(OutOfMemoryError exhausted){return new Media(null,null);}
        }
        return new Media(pictures,motion);
    }

    HolidayOverlay(Context context,HomeHeaderView header){
        super(context);this.header=header;
        setVisibility(GONE);setFocusable(false);setClickable(false);
        if(Build.VERSION.SDK_INT>=16)setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    boolean showing(){return scene!=null;}
    boolean displayed(){return displayed;}

    void preview(HolidaySettings.Greeting greeting,boolean still,Runnable done){
        end();
        int request=generation;
        Context context=getContext().getApplicationContext();
        home.quiet.components.MediaPacks packs=home.quiet.components.MediaPacks.get(context);
        if(greeting.theme!=null&&!packs.ready("holiday")){
            packs.use("holiday");
            pendingArt=()->{
                if(generation==request&&packs.ready("holiday"))preview(greeting,still,done);
            };
            packs.observe(pendingArt);
            return;
        }
        WORK.execute(()->{
            if(generation!=request)return;
            Media media=load(context,greeting.theme);
            main.post(()->{if(generation==request)show(greeting,media,still,done);});
        });
    }

    void show(HolidaySettings.Greeting greeting,Media media,boolean still,Runnable done){
        end();
        this.still=still;complete=done;displayed=false;
        scene=new HolidayScene(greeting,media);
        if(media.pictures==null&&greeting.theme!=null){
            int request=generation;
            home.quiet.components.MediaPacks packs=home.quiet.components.MediaPacks.get(getContext());
            pendingArt=()->{
                if(!packs.ready("holiday"))return;
                packs.remove(pendingArt);pendingArt=null;
                HolidayOverlay.WORK.execute(()->{
                    Media loaded=load(getContext(),greeting.theme);
                    main.post(()->{
                        if(request!=generation||loaded.pictures==null)return;
                        scene=new HolidayScene(greeting,loaded);invalidate();
                    });
                });
            };
            packs.observe(pendingArt);
        }
        start=SystemClock.uptimeMillis();
        setVisibility(VISIBLE);
        if(!still){
            main.postDelayed(finish,DURATION);
            if(progress!=null){
                progress.setScaleX(0);
                if(!scene.animated())progress.animate().scaleX(1).setDuration(DURATION)
                    .setInterpolator(new android.view.animation.LinearInterpolator()).start();
            }
        }
        invalidate();
    }

    private Runnable pendingArt;
    void end(){
        if(pendingArt!=null){
            home.quiet.components.MediaPacks.get(getContext()).remove(pendingArt);
            pendingArt=null;
        }
        generation++;
        main.removeCallbacks(finish);
        if(progress!=null)progress.animate().cancel();
        scene=null;
        setVisibility(GONE);
        Runnable done=complete;complete=null;
        if(done!=null)done.run();
    }

    @Override protected void onDetachedFromWindow(){end();super.onDetachedFromWindow();}

    @Override protected void onDraw(Canvas canvas){
        if(scene==null)return;
        int elapsed=still?scene.still():(int)(SystemClock.uptimeMillis()-start);
        scene.draw(canvas,getWidth(),getHeight(),elapsed,header);
        if(elapsed>=100)displayed=true;
        if(!still){
            if(scene.animated()){
                if(progress!=null)progress.setScaleX(Math.min(1,elapsed/(float)DURATION));
                if(Build.VERSION.SDK_INT>=16)postInvalidateOnAnimation();
                else postInvalidateDelayed(32);
            }else if(!displayed)postInvalidateDelayed(100);
        }
    }
}
