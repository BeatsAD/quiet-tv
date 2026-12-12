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
import java.util.concurrent.Executors;

/** One non-interactive layer for the live desktop, still preview and animation picker. */
@android.annotation.SuppressLint("ViewConstructor")
final class HolidayOverlay extends View {
    static final ExecutorService WORK=Executors.newSingleThreadExecutor(job->new Thread(job,"quiet-holiday"));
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
        Media(Bitmap[] pictures){this.pictures=pictures;}
    }

    static Media load(Context context,HolidayTheme theme,boolean simple){
        if(simple||theme==null||Build.VERSION.SDK_INT<18)return new Media(null);
        Bitmap[] pictures=new Bitmap[theme.images.length];
        for(int i=0;i<pictures.length;i++){
            try(InputStream input=context.getAssets().open("phone-settings/assets/holiday-"+theme.images[i]+".webp")){
                pictures[i]=BitmapFactory.decodeStream(input);
                if(pictures[i]==null)return new Media(null);
            }catch(IOException|RuntimeException|OutOfMemoryError failure){
                DiagnosticLog.info("holiday.image","state=text_only");
                return new Media(null);
            }
        }
        return new Media(pictures);
    }

    HolidayOverlay(Context context,HomeHeaderView header){
        super(context);this.header=header;
        setVisibility(GONE);setFocusable(false);setClickable(false);
        if(Build.VERSION.SDK_INT>=16)setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    boolean showing(){return scene!=null;}
    boolean displayed(){return displayed;}

    void preview(HolidaySettings.Greeting greeting,boolean simple,boolean still,Runnable done){
        end();
        int request=generation;
        Context context=getContext().getApplicationContext();
        WORK.execute(()->{
            if(generation!=request)return;
            Media media=load(context,greeting.theme,simple);
            main.post(()->{if(generation==request)show(greeting,media,still,done);});
        });
    }

    void show(HolidaySettings.Greeting greeting,Media media,boolean still,Runnable done){
        end();
        this.still=still;complete=done;displayed=false;
        scene=new HolidayScene(greeting,media.pictures);
        start=SystemClock.uptimeMillis();
        setVisibility(VISIBLE);
        if(!still)main.postDelayed(finish,DURATION);
        invalidate();
    }

    void end(){
        generation++;
        main.removeCallbacks(finish);
        scene=null;
        setVisibility(GONE);
        Runnable done=complete;complete=null;
        if(done!=null)done.run();
    }

    @Override protected void onDetachedFromWindow(){end();super.onDetachedFromWindow();}

    @Override protected void onDraw(Canvas canvas){
        if(scene==null)return;
        int elapsed=still?scene.still():(int)(SystemClock.uptimeMillis()-start);
        scene.draw(canvas,getWidth(),getHeight(),elapsed,header.greetingTop(),header.greetingBottom(),header.hasForecastCard());
        if(progress!=null)progress.setScaleX(Math.min(1,elapsed/(float)DURATION));
        if(elapsed>=100)displayed=true;
        if(!still)postInvalidateDelayed(Build.VERSION.SDK_INT<21?32:16);
    }
}
