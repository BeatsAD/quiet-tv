package home.quiet.tv;

import android.app.Activity;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;

/** In-desktop screensaver; the wallpaper controller remains the sole owner of playback. */
final class ScreensaverController {
    interface Host {
        boolean allowed();
        void captureFocus();
        void restoreFocus();
        void desktopVisible(boolean visible,boolean opaqueWall);
        void weatherDemand(boolean enabled);
    }
    private enum State { OFF,ENTERING,ACTIVE,EXITING }
    private final Activity activity;
    private final FrameLayout root;
    private final float unit;
    private final WallpaperController wallpapers;
    private final WallpaperStore media;
    private final ScreensaverStore store;
    private final Host host;
    private final Handler main=new Handler(Looper.getMainLooper());
    private ScreensaverInformationView information;
    private WallpaperWallView wall;
    private FeiniuMovieWall movieWall;
    private final Runnable movieWallChanged=()->{
        if(this.settings!=null&&this.settings.movieWall())settingsChanged();
    };
    private boolean wallBackground;
    private Runnable wallPrepared;
    private final boolean chinese;
    private final Map<Integer,Long> wakeKeys=new HashMap<>();
    private State state=State.OFF;
    private boolean eligible,screenOff,wakeTouch,destroyed;
    private int generation;
    private ScreensaverSettings settings;
    private String mediaKey="",rotationId="";
    private final Set<String> failedMedia=new HashSet<>();
    private long retryMediaAt;
    private final Runnable nextImage=()->advance(rotationId,false);
    private Runnable rotationPrepared;
    private WeatherData weatherData;
    private FlipClockSound flipSound;
    private final Runnable idle=this::enter;
    private long renderedMinute=-1;
    private final Runnable tick=this::clockTick;
    private void scheduleTick(long now){
        main.removeCallbacks(tick);
        main.postDelayed(tick,HomeHeaderView.nextTickDelayMs(now,settings.tickMillis()==1000));
    }
    private final BroadcastReceiver screen=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){
        screenOff=Intent.ACTION_SCREEN_OFF.equals(i.getAction());
        if(screenOff)pause();else{if(host.allowed())wallpapers.resume();availabilityChanged();}
    }};
    ScreensaverController(Activity activity,FrameLayout root,WallpaperController wallpapers,float unit,boolean chinese,Host host){
        this.activity=activity;this.root=root;this.unit=unit;this.wallpapers=wallpapers;this.host=host;this.chinese=chinese;media=WallpaperStore.get(activity);store=ScreensaverStore.get(activity);
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);activity.registerReceiver(screen,filter);
    }
    private FeiniuMovieWall movieWall(){
        if(movieWall==null){movieWall=FeiniuMovieWall.get(activity);movieWall.addListener(movieWallChanged);}
        return movieWall;
    }
    private void ensureViews(){
        if(wall==null){
            wall=new WallpaperWallView(activity,media,this::wallReady);
            wall.setVisibility(View.INVISIBLE);
            root.addView(wall,new FrameLayout.LayoutParams(-1,-1));
        }
        if(information==null){
            information=new ScreensaverInformationView(activity,96*unit,19.2f*unit,chinese);information.setVisibility(View.INVISIBLE);
            information.onLanded(()->{if(state==State.ACTIVE&&settings!=null&&settings.flipping()&&settings.flipSound&&allowed()&&flipSound!=null)flipSound.play();});
            root.addView(information,new FrameLayout.LayoutParams(-1,-1));
        }
    }
    private boolean allowed(){PowerManager power=(PowerManager)activity.getSystemService(Context.POWER_SERVICE);return !destroyed&&!screenOff&&host.allowed()&&power!=null&&(Build.VERSION.SDK_INT>=20?power.isInteractive():power.isScreenOn());}
    private ScreensaverSettings read(){
        try{return media.screensaverSettings();}
        catch(IOException e){DiagnosticLog.error("screensaver.load.failed",e);return null;}
    }
    boolean doubleOkEnabled(){
        ScreensaverSettings current=store.current();
        if(current==null){
            current=read();
            if(current!=null)settings=current;
        }
        return current!=null&&current.doubleOk;
    }
    void availabilityChanged(){
        boolean next=allowed();if(next==eligible)return;eligible=next;
        main.removeCallbacks(idle);if(!next){if(state!=State.OFF)exit();}else interaction();
    }
    void interaction(){
        main.removeCallbacks(idle);if(state!=State.OFF||!allowed())return;
        ScreensaverSettings current=store.current();if(current!=null&&current.idleSeconds>0)main.postDelayed(idle,current.idleSeconds*1000L);
    }
    void enter(){
        main.removeCallbacks(idle);if(state!=State.OFF||!allowed())return;
        settings=read();if(settings==null){OperationFeedback.get(activity).show(OperationFeedback.Kind.ERROR,chinese?"屏保配置无法读取":"Unable to read screensaver settings");return;}
        host.captureFocus();present();
    }
    private static boolean followsRotation(ScreensaverSettings value,WallpaperCatalog catalog){
        return ScreensaverSettings.FOLLOW.equals(value.mode)&&catalog.rotating;
    }
    private String mediaKey(ScreensaverSettings value,WallpaperCatalog catalog){
        // The desktop owns the running playlist. Changing its current item must not restart the saver.
        if(followsRotation(value,catalog))return value.mode+":rotation";
        if(value.rotating())return value.mode+":"+value.selection.ids+":"+value.imageSeconds;
        List<String> ids=value.wall()?WallpaperWall.ids(catalog):Collections.emptyList();
        if(value.movieWall())return value.mode+":"+movieWall().revision();
        if(!ids.isEmpty())return value.mode+":"+ids;
        return value.mode+":"+value.customBlank(catalog)+":"+media.imageKey(value.resolved(catalog))+":"+catalog.weather+":"+catalog.weatherDayNight+":"+catalog.preferStaticWeather;}
    private void updateFlipSound(){if(settings!=null&&settings.flipping()&&settings.flipSound&&(state==State.ENTERING||state==State.ACTIVE)){if(flipSound==null)try{flipSound=new FlipClockSound(activity);}catch(RuntimeException error){DiagnosticLog.error("screensaver.flip_sound.unavailable",error);}}else if(flipSound!=null)flipSound.stop();}
    private void present(){
        stopRotation();
        ensureViews();
        information.active(false);state=State.ENTERING;int version=++generation;main.removeCallbacks(tick);host.weatherDemand(!settings.greetingMode()&&settings.showWeather);if(flipSound!=null)flipSound.stop();updateFlipSound();
        WallpaperCatalog catalog=media.snapshot();mediaKey=mediaKey(settings,catalog);Runnable prepared=()->{
            if(version!=generation||state!=State.ENTERING)return;
            DiagnosticLog.info("screensaver.transition","state=active evidence=background_callback");
            activate(catalog);
            refreshQuote(true);
            wallpapers.setScreensaverDrift(staticImageScreensaver(catalog));
        };
        List<String> ids=settings.movieWall()?movieWall().ids():settings.wall()?WallpaperWall.ids(catalog):Collections.emptyList();
        hideWall();
        if(settings.rotating()){
            rotationPrepared=prepared;
            wallpapers.temporaryRotation(this::advance);
            showRotationItem(settings.selection.ids.get(0));
            return;
        }
        if(ids.isEmpty()){prepareBackground(catalog,prepared);return;}
        wallBackground=true;
        wallPrepared=()->wallpapers.showTemporaryBlank(true,()->{
            if(version!=generation||state!=State.ENTERING||!wallBackground)return;
            wall.setVisibility(View.VISIBLE);
            prepared.run();
        });
        wall.show(ids,settings.movieWall(),settings.movieWall()?movieWall().revision():"");
        wall.active(true);
    }
    private void activate(WallpaperCatalog catalog){
        state=State.ACTIVE;
        host.desktopVisible(false,wallBackground);
        // Cover the retained desktop bitmap only for the lifetime of this screensaver.
        boolean black=settings.blackBackground(catalog)||settings.movieWall()&&!wallBackground;
        information.setBackgroundColor(black?Color.BLACK:Color.TRANSPARENT);
        information.setVisibility(View.VISIBLE);
        information.active(true);
        refreshClock();
    }
    private void stopRotation(){
        main.removeCallbacks(nextImage);
        wallpapers.temporaryRotation(null);
        rotationId="";rotationPrepared=null;failedMedia.clear();retryMediaAt=0;
    }
    private void advance(String id,boolean failed){
        if(!id.equals(rotationId)||!settings.rotating()||state!=State.ACTIVE&&state!=State.ENTERING)return;
        if(failed){
            failedMedia.add(id);
            retryMediaAt=SystemClock.uptimeMillis()+settings.imageSeconds*1000L;
        }else if(!failedMedia.isEmpty()&&SystemClock.uptimeMillis()>=retryMediaAt)failedMedia.clear();
        String next=settings.selection.next(id,failedMedia);
        // If all items failed, keep the normal image timer on a blank background before retrying.
        if(next==null)showRotationItem(WallpaperCatalog.DEFAULT);
        else if(!next.equals(id))showRotationItem(next);
    }
    private void showRotationItem(String id){
        main.removeCallbacks(nextImage);
        rotationId=id;
        WallpaperCatalog.Entry entry=media.entry(id);
        if(entry==null){advance(id,true);return;}
        int version=generation;
        wallpapers.setScreensaverDrift(false);
        wallpapers.showTemporary(id,false,true,entry.video()&&settings.sound?settings.volume:0,()->{
            if(version!=generation||!id.equals(rotationId))return;
            if(rotationPrepared!=null){
                Runnable ready=rotationPrepared;rotationPrepared=null;ready.run();
            }
            if(!entry.video()){
                wallpapers.setScreensaverDrift(!WallpaperCatalog.DEFAULT.equals(id));
                main.postDelayed(nextImage,settings.imageSeconds*1000L);
            }
        });
    }
    private boolean currentVideo(WallpaperCatalog catalog){
        WallpaperCatalog.Entry current=catalog.find(rotationId);
        return settings.rotating()?current!=null&&current.video():settings.video(catalog);
    }
    private void prepareBackground(WallpaperCatalog catalog,Runnable prepared){
        boolean follow=ScreensaverSettings.FOLLOW.equals(settings.mode)||settings.wall();
        if(followsRotation(settings,catalog))wallpapers.followRotation(videoVolume(catalog),prepared);
        else if(settings.greetingMode()||settings.movieWall()||settings.customBlank(catalog))wallpapers.showTemporaryBlank(false,prepared);
        else wallpapers.showTemporary(settings.resolved(catalog),follow&&catalog.weather&&WeatherWallpaperMode.ready(activity),
            catalog.weatherDayNight,videoVolume(catalog),prepared);
    }
    private int videoVolume(WallpaperCatalog catalog){
        if(!settings.sound)return 0;
        // A followed playlist can switch from a picture to a video without re-entering the saver.
        if(followsRotation(settings,catalog))return settings.hasVideo(catalog)?settings.volume:0;
        boolean video=settings.wall()?settings.content(ScreensaverSettings.FOLLOW).video(catalog):currentVideo(catalog);
        return video?settings.volume:0;
    }
    private void wallReady(boolean available){
        if(!wallBackground||state==State.OFF||state==State.EXITING)return;
        if(available){
            Runnable ready=wallPrepared;
            wallPrepared=null;
            if(ready!=null)ready.run();
            return;
        }
        hideWall();
        int version=generation;
        WallpaperCatalog catalog=media.snapshot();
        prepareBackground(catalog,()->{
            if(version!=generation||state==State.OFF||state==State.EXITING)return;
            activate(catalog);
        });
    }
    private void hideWall(){
        if(!wallBackground)return;
        wallBackground=false;
        wallPrepared=null;
        wall.setVisibility(View.INVISIBLE);
        wall.clear();
    }
    private boolean staticImageScreensaver(WallpaperCatalog catalog){
        return !wallBackground&&settings!=null&&!settings.clockOnly()&&!settings.movieWall()&&!settings.greetingMode()
            &&!WallpaperCatalog.DEFAULT.equals(rotationId)&&!settings.customBlank(catalog)&&!currentVideo(catalog)
            &&!(ScreensaverSettings.FOLLOW.equals(settings.mode)&&catalog.weather);
    }
    void settingsChanged(){
        ScreensaverSettings next=read();if(next==null)return;boolean changed=settings!=next;settings=next;updateFlipSound();
        if(state==State.OFF){if(changed)interaction();return;}if(state==State.EXITING)return;
        WallpaperCatalog catalog=media.snapshot();
        if(!mediaKey.equals(mediaKey(settings,catalog)))present();else{
            if(!wallBackground)wallpapers.temporaryVolume(videoVolume(catalog));wallpapers.setScreensaverDrift(state==State.ACTIVE&&staticImageScreensaver(catalog));host.weatherDemand(!settings.greetingMode()&&settings.showWeather);if(state==State.ACTIVE){if(changed)refreshClock();else render(System.currentTimeMillis());}}
    }
    private Runnable pendingExit;
    void exit(){exit(null);}
    void exit(Runnable after){
        if(state==State.OFF){if(after!=null)after.run();return;}
        if(state==State.EXITING){
            if(after!=null){
                Runnable prev=pendingExit;
                pendingExit=prev==null?after:()->{prev.run();after.run();};
            }
            return;
        }
        stopRotation();
        pendingExit=after;
        DiagnosticLog.info("screensaver.transition","state=exiting");if(wall!=null)wall.active(false);if(information!=null)information.active(false);if(flipSound!=null)flipSound.stop();wallpapers.setScreensaverDrift(false);state=State.EXITING;int version=++generation;main.removeCallbacks(tick);host.weatherDemand(false);
        wallpapers.restoreDesktop(()->{
            if(version!=generation||state!=State.EXITING)return;
            hideWall();information.setVisibility(View.INVISIBLE);host.desktopVisible(true,false);state=State.OFF;DiagnosticLog.info("screensaver.transition","state=off evidence=background_callback");host.restoreFocus();interaction();
            Runnable done=pendingExit;pendingExit=null;if(done!=null)done.run();
        });
    }
    void pause(){
        stopRotation();
        pendingExit=null;
        hideWall();if(information!=null)information.active(false);if(flipSound!=null)flipSound.stop();wallpapers.setScreensaverDrift(false);eligible=false;main.removeCallbacks(idle);main.removeCallbacks(tick);++generation;
        if(state!=State.OFF){state=State.OFF;information.setVisibility(View.INVISIBLE);host.desktopVisible(true,false);host.weatherDemand(false);wallpapers.cancelTemporary();host.restoreFocus();}
        // Retain held wake gestures across focus/lifecycle transitions until their releases arrive.
    }
    static boolean systemKey(int key){return key==KeyEvent.KEYCODE_HOME||key==KeyEvent.KEYCODE_POWER||key==KeyEvent.KEYCODE_TV_POWER||key==KeyEvent.KEYCODE_STB_POWER||key==KeyEvent.KEYCODE_AVR_POWER||key==KeyEvent.KEYCODE_SLEEP||key==KeyEvent.KEYCODE_WAKEUP||key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN||key==KeyEvent.KEYCODE_VOLUME_MUTE||key==KeyEvent.KEYCODE_MUTE;}
    boolean key(KeyEvent event){
        int key=event.getKeyCode();if(systemKey(key)){interaction();return false;}
        Long held=wakeKeys.get(key);
        if(held!=null&&event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0&&event.getDownTime()!=held){wakeKeys.remove(key);held=null;}
        if(state==State.OFF&&held==null)return false;
        if(event.getAction()==KeyEvent.ACTION_DOWN){wakeKeys.put(key,event.getDownTime());exit();}
        else if(event.getAction()==KeyEvent.ACTION_UP)wakeKeys.remove(key);
        return true;
    }
    boolean touch(MotionEvent event){
        if(state==State.OFF&&!wakeTouch)return false;
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){wakeTouch=true;exit();}
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)wakeTouch=false;
        return true;
    }
    boolean pointer(MotionEvent event){
        if(state!=State.OFF&&event.getActionMasked()==MotionEvent.ACTION_SCROLL){exit();return true;}return false;
    }
    boolean showing(){return state!=State.OFF;}
    void weatherChanged(WeatherData value){weatherData=value;if(state==State.ACTIVE)render(System.currentTimeMillis());}
    void clockTick(){
        if(state!=State.ACTIVE)return;
        long now=System.currentTimeMillis();
        if(now/60000!=renderedMinute)render(now);
        else information.updateTime(now);
        scheduleTick(now);
    }
    void timeChanged(){
        if(information!=null)information.resetTime();
        if(flipSound!=null)flipSound.stop();
        refreshClock();
    }
    private void refreshClock(){
        if(state!=State.ACTIVE)return;
        long now=System.currentTimeMillis();
        render(now);
        scheduleTick(now);
    }
    void refreshQuote(boolean retry){
        if(state==State.ACTIVE)information.refreshQuote(System.currentTimeMillis(),settings!=null&&!settings.greetingMode()&&!settings.digitalMode()&&new DesktopSettingsStore(activity).showScreensaverQuote(),true,retry);
    }
    private void render(long now){
        if(settings==null)return;
        renderedMinute=now/60000;
        boolean emptyMovieWall=settings.movieWall()&&!wallBackground;
        ScreensaverSettings displayed=emptyMovieWall?settings.content(ScreensaverSettings.CLOCK):settings;
        boolean visible=weatherData!=null&&weatherData.usable(now);
        refreshQuote(false);
        information.show(displayed,now,visible?String.format(Locale.ROOT,"%s  %s  %s",weatherData.city,weatherData.temperatureText(),weatherData.description):"");
    }
    void destroy(){pause();if(movieWall!=null)movieWall.removeListener(movieWallChanged);if(wall!=null)wall.destroy();destroyed=true;if(flipSound!=null)flipSound.destroy();activity.unregisterReceiver(screen);main.removeCallbacksAndMessages(null);}
}
