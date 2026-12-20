package home.quiet.tv;

import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.Choreographer;

/** Runs on the UI clock, so even a blocked EGL call cannot stop the progress check. */
@android.annotation.TargetApi(21)
final class WeatherMonitor implements Choreographer.FrameCallback {
    private final WallpaperGpuView view;
    private final WeatherPerformance budget=new WeatherPerformance();
    private final long vsync;
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private SharedPreferences starts;
    private boolean watching,marked,first,interacted,blocked,choreographerActive;
    private long window,progress,lastFrame,frames,lastCount,ignoreUntil,healthySince,stableWindowStart;
    private int callbacks;
    private final Runnable poll=()->sample(0);
    volatile long presented;
    volatile int tier=WeatherPerformance.STANDARD;
    private String mode="auto";

    WeatherMonitor(WallpaperGpuView view,float hz){
        this.view=view;
        vsync=Math.round(1e9/Math.max(24,Math.min(60,hz)));
    }
    void configure(String value,SharedPreferences home){
        starts=home;
        if(mode.equals(value))return;
        mode=value;budget.reset();
        change(Math.min(tier,limit()),SystemClock.uptimeMillis());
    }
    private int limit(){return WeatherPerformance.limit(mode,view.displayView().getWidth(),view.nativeOutput());}
    void interaction(int ms){ignoreUntil=Math.max(ignoreUntil,SystemClock.uptimeMillis()+ms);interacted=true;stableWindowStart=0;}
    boolean blocked(){return blocked;}
    void visible(boolean active){
        if(watching==active)return;
        watching=active;budget.reset();
        if(!active){
            choreographerActive=false;
            Choreographer.getInstance().removeFrameCallback(this);
            handler.removeCallbacks(poll);
            blocked=false;clearStart();return;
        }
        first=true;healthySince=0;stableWindowStart=0;
        window=progress=SystemClock.uptimeMillis();lastFrame=0;callbacks=0;
        frames=lastCount=presented;
        if(starts!=null){
            int count=starts.getInt("unfinished",0);
            if(count>=2){
                // Never notify the controller re-entrantly during a visibility change.
                blocked=true;
                view.displayView().post(()->{if(blocked)stop("repeated incomplete weather startup");});
                return;
            }
            marked=true;starts.edit().putInt("unfinished",count+1).apply();
        }
        choreographerActive=true;
        Choreographer.getInstance().postFrameCallback(this);
    }
    private void clearStart(){
        if(marked){marked=false;starts.edit().remove("unfinished").apply();}
    }
    private void stop(String reason){
        visible(false);
        if(starts!=null)starts.edit().remove("unfinished").apply();
        view.weatherFailed(reason);
    }
    private void change(int next,long now){
        if(next==tier)return;
        boolean resize=WeatherPerformance.width(next)!=WeatherPerformance.width(tier);
        tier=next;
        if(!resize)return;
        first=true;progress=now;healthySince=0;
        ignoreUntil=now+2000;interacted=true;
        view.weatherSizeChanged();
    }
    @Override public void doFrame(long stamp){
        if(choreographerActive)sample(stamp);
    }
    private void sample(long stamp){
        if(!watching)return;
        long now=SystemClock.uptimeMillis(),count=presented;
        if(count!=lastCount){
            lastCount=count;progress=now;first=false;
            if(healthySince==0)healthySince=now;
            if(marked&&now-healthySince>=8000)clearStart();
        }
        if(now<ignoreUntil){progress=now;interacted=true;}
        if(now-progress>=(first?12000:5000)){stop("weather output stalled");return;}
        if(choreographerActive){
            if(lastFrame==0)lastFrame=stamp;
            callbacks++;
        }
        long elapsed=now-window;
        if(elapsed>=1000){
            double missed=0;
            if(choreographerActive){
                double slots=Math.max(1,(stamp-lastFrame)/(double)vsync);
                missed=Math.max(0,1-(callbacks-1)/slots);
            }
            // Resizing a stalled surface would restart the first-frame timeout.
            // Let the watchdog expire if the worker made no progress at all.
            int next=count==frames&&tier>WeatherPerformance.LOW?tier:budget.sample(tier,limit(),(count-frames)*1000d/elapsed,missed,interacted||first,now);
            window=now;frames=count;lastFrame=stamp;callbacks=1;interacted=false;
            if(next==WeatherPerformance.STATIC){stop("weather overload at minimum quality");return;}
            change(next,now);
            if(choreographerActive&&missed<0.08&&!first&&now>=ignoreUntil){
                if(stableWindowStart==0)stableWindowStart=now;
                // After six stable seconds only the 250 ms watchdog needs to run.
                else if(now-stableWindowStart>=6000)choreographerActive=false;
            }else stableWindowStart=0;
        }
        if(!watching)return;
        if(choreographerActive)Choreographer.getInstance().postFrameCallback(this);
        else handler.postDelayed(poll,250);
    }
}
