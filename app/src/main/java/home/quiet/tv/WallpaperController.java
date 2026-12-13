package home.quiet.tv;

import static home.quiet.tv.WallpaperUi.CARD_INSET;
import static home.quiet.tv.WallpaperUi.CARD_RADIUS;

import android.animation.ValueAnimator;
import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.format.Formatter;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import home.quiet.components.ComponentRepository;
import static home.quiet.components.ComponentManifest.WEATHER_STATIC;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** Native full-screen picker with separate preview and committed wallpaper identities. */
final class WallpaperController implements GlassStyle.Listener {
    interface Message {void show(String text);}
    private Message messages;
    interface PreviewResult {void result(long operation,String error);}
    private PreviewResult previewResult;
    private long previewOperation;
    private String previewSyncError="";
    private boolean previewQueued,previewDone;
    private Runnable previewDraw;

    private static final int CARD_STROKE=2;
    private static final String TEMPORARY_OPAQUE="__screensaver_opaque__";
    private final Activity activity;
    private final FrameLayout root,background;
    private TopShelfBackdrop topShelfBackdrop;
    private final WallpaperStore store;
    private final DesktopSettingsStore desktopSettings;
    private final ScreensaverStore screensavers;
    interface RotationEvent {void finished(String id,boolean failed);}
    private RotationEvent temporaryRotation;
    void temporaryRotation(RotationEvent callback){temporaryRotation=callback;}
    private String temporaryMedia;
    private int temporaryVolume;
    private boolean temporaryWeather,temporaryDayNight;
    private final WallpaperBackdropCache backdropCache;
    private final WallpaperUploadPanel uploads;
    private TextView soundToggle,volumeButton,localFile,applySaver,saverTime,saverWeather;
    private final Map<Integer,TextView> saverWaits=new LinkedHashMap<>();
    private final DailyWallpaperController daily;
    private final float unit,homeUnit;
    private final WallpaperUi ui;
    private final boolean chinese,previewOnly;
    private String previewId,previewImageKey,previewGpuFailure="",gpuKind="",gpuImageKey="";
    private boolean previewWeather,previewDayNight=true,previewMuted=true,gpuRequested,gpuShowing;
    private WallpaperGpuView gpu;
    private boolean componentRemoving,componentReady;
    private final StaticWeatherWallpaper staticWeather;
    private String staticPackKey="";
    private Bitmap staticWeatherBackdrop;
    private String staticBackdropKey="";
    private float staticHeaderLuminance=-1f;
    private final home.quiet.components.ComponentRepository.Listener componentsChanged=this::componentChanged;
    private int ambientVersion;
    private Bitmap liveBackdrop,weatherStill,liquidVideoFrame;
    private final ImageView weatherCover;
    private String liveBackdropKey="",weatherStillKey="",phoneWeatherKey="";
    private volatile String gpuWeatherKey="";
    private String blurWeatherSource="";
    private Bitmap phoneWeatherStill;private boolean weatherStillRaw;
    private boolean backdropQueued,backdropBusy;
    private int backdropRetries;
    private long backdropAt;
    private final Runnable captureBackdrop=this::captureBackdrop;
    private Boolean progressiveOverride;
    private final Runnable weatherTick=new Runnable(){public void run(){if(active){
        if(video.visible())ComponentRepository.deferStaticUpdates(61_000L);
        staticPackKey=ComponentRepository.get(activity).readyKey(WEATHER_STATIC);
        boolean wasStatic=staticWeather.showing();
        if(!refreshStaticWeather()&&wasStatic)restoreSelected();
        updateGpuBackground();
        main.postDelayed(this,60000-System.currentTimeMillis()%60000);
    }}};
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService decoder=Executors.newSingleThreadExecutor();
    private final ExecutorService thumbnailDecoder=new ThreadPoolExecutor(0,1,30,TimeUnit.SECONDS,new LinkedBlockingQueue<>(),r->{Thread t=new Thread(()->{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);r.run();},"quiet-wallpaper-thumbs");t.setDaemon(true);return t;});
    private final ExecutorService glassWorker=Executors.newSingleThreadExecutor();
    private ImageLoad pendingPreviewImage,pendingStaticImage;
    private boolean previewImageDecoding;
    private long lastBackdropSavedAt;
    private static Bitmap sharedDefaultThumbnail;
    private Runnable pendingFocusVideo;
    private final ImageView current,incoming,videoTransition;
    private static final int VIDEO_DISSOLVE_MS=1100;
    private Bitmap ownedVideoFrame;
    private final View pickerShade;
    private final Ambient ambient;
    private final VideoWallpaperPlayer video;
    private final WallpaperBlur wallpaperBlur;
    private final GlassStyle glassStyle;
    private volatile GlassStyle.Mode glassPreview;
    private volatile int previewGlassRevision;
    private final WallpaperAppearance appearance;
    private int desktopBlur,firstBlur,secondBlur;
    private String diagnosticBlurContext="";
    private float desktopProgress;
    private int desktopBrightness=100,desktopFade=600;
    private boolean fadePending,desktopRevealed;
    private volatile String playingVideo="";
    private String failedVideo="";
    private final Set<String> failedMedia=new HashSet<>();
    private long manualVersion=-1;
    private VideoWallpaperPlayer.Failure videoFailure=VideoWallpaperPlayer.Failure.UNKNOWN;
    private volatile int videoRequest;
    private boolean commitPending,leaving,destroyed,restoreDesktopPending;
    private int rotationCommit;
    private long rotationVideoVersion=-1L,scheduledRotationVersion;
    private KeyFeedback.Popup rotationMenu;
    private WallpaperIntervalEditor rotationEditor;
    private TextView rotationOff;
    private Bitmap restoredCover;
    private boolean dynamicTab;
    private final LruCache<String,Bitmap> thumbnails=new LruCache<String,Bitmap>(6*1024){@Override protected int sizeOf(String id,Bitmap bitmap){return bitmap.getByteCount()/1024;}};
    private final Map<String,View> cards=new LinkedHashMap<>();
    private final Map<View,Integer> pickerVisibility=new LinkedHashMap<>();
    private Bitmap entry,currentBlur,incomingBlur;
    private Runnable dockInvalidation,backdropInvalidation,posterSaved;
    private boolean backdropPending;
    private final RectF dockScreen=new RectF();
    private volatile int request;
    private int saverApplyVersion;
    private int pickerVersion,themeColor=0xff557eac;
    private String preview,shown,shownKey;
    private boolean active;
    private java.time.Clock skyClock=java.time.Clock.systemUTC();
    private WeatherGlassView glassSurface;
    void glassSurface(WeatherGlassView surface){glassSurface=surface;}
    float precipitationSlope(){return gpuShowing&&gpu!=null?gpu.precipitationSlope():0;}
    Bitmap cachedWeatherStill(){return weatherStill!=null&&!weatherStill.isRecycled()?weatherStill:null;}
    void sampleGlassSky(WallpaperGpuView.Capture callback){
        if(destroyed||!active||!gpuShowing||gpu==null||!gpuRequested||!"weather".equals(gpuKind)){callback.ready(null);return;}
        gpu.sourceSnapshot(320,180,callback);
    }
    private Dialog picker,confirmation;
    private LinearLayout pickerHeader;
    private FrameLayout content;
    private LinearLayout rail,actions;
    private HorizontalScrollView scroll;
    private View pendingCardFocus;
    private TextView title,subtitle,auto,upload,staticTab,videoTab,dynamicToggle;
    private String pressedWallpaper;
    private int pressedKey=KeyEvent.KEYCODE_UNKNOWN;
    private long pressedAt;
    private boolean longPressed;
    private final Runnable holdCard=()->{
        View card=cards.get(pressedWallpaper);
        if(card==null||!card.hasFocus()||picker==null||!picker.isShowing())return;
        longPressed=true;confirmDelete(pressedWallpaper,pressedKey,pressedAt);
    };
    private ValueAnimator transition,videoFade,screensaverDrift;
    private String rotatingTo;
    private Runnable pendingCover,coverCommit,pendingVideoStart;
    private ViewTreeObserver coverTree;
    private Runnable coverDraw,startupDraw;
    private final Runnable rotate=this::rotateWallpaper;
    private void rotateWallpaper(){
        long expected=scheduledRotationVersion;
        if(store.manualVersion()!=expected){schedule();return;}
        WallpaperCatalog state=store.snapshot();
        if(previewOnly||!active||temporaryMedia!=null||picker!=null||!state.rotating)return;
        long remain=interactionUntil-SystemClock.uptimeMillis();
        if(remain>0){
            main.removeCallbacks(rotate);
            main.postDelayed(rotate,remain+350);
            return;
        }
        if(state.subset()){
            String next=store.advanceSelection(expected,failedMedia);
            if(next==null)return;
            WallpaperCatalog.Entry item=store.entry(next);
            if(item!=null&&item.video())startVideo(next,false);
            else display(next,true,null,WallpaperRotation.dissolveMillis(state.rotationSeconds));
            schedule();
            return;
        }
        if(state.dynamic()){
            String next=state.nextPlayableVideo(state.current,failedMedia);
            if(next==null||next.equals(state.current)){schedule();return;}
            startVideo(next,true,state.rotationSeconds,null,expected);
            return;
        }
        String next=store.advanceImageAsync(expected);
        if(next!=null)display(next,true,null,WallpaperRotation.dissolveMillis(state.rotationSeconds));
        schedule();
    }

    WallpaperController(Activity activity,FrameLayout root,float unit,boolean chinese){this(activity,root,unit,chinese,false);}
    WallpaperController(Activity activity,FrameLayout root,float unit,boolean chinese,boolean previewOnly){
        this.activity=activity;this.root=root;this.homeUnit=unit;this.unit=WallpaperUi.pickerUnit(unit);this.ui=new WallpaperUi(activity,this.unit);this.ui.wallpaper=this;this.chinese=chinese;this.previewOnly=previewOnly;store=WallpaperStore.get(activity);screensavers=ScreensaverStore.get(activity);uploads=new WallpaperUploadPanel(activity,store,chinese);
        desktopSettings=new DesktopSettingsStore(activity);glassStyle=GlassStyle.get(activity);backdropCache=new WallpaperBackdropCache(activity);daily=new DailyWallpaperController(activity,store,chinese,this::dailyChanged);
        background=new FrameLayout(activity){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                if(getScaleX()==2f){
                    widthSpec=View.MeasureSpec.makeMeasureSpec((View.MeasureSpec.getSize(widthSpec)+1)/2,View.MeasureSpec.getMode(widthSpec));
                    heightSpec=View.MeasureSpec.makeMeasureSpec((View.MeasureSpec.getSize(heightSpec)+1)/2,View.MeasureSpec.getMode(heightSpec));
                }
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        background.setPivotX(0);background.setPivotY(0);
        root.addView(background,new FrameLayout.LayoutParams(-1,-1));
        // Compose video and cover in the same View frame; ready waits for the texture update.
        video=new VideoWallpaperPlayer(activity,background,true,previewOnly?"desktop_preview":"home");
        current=image();current.setBackgroundColor(Color.BLACK);incoming=image();incoming.setAlpha(0f);background.addView(current,new FrameLayout.LayoutParams(-1,-1));background.addView(incoming,new FrameLayout.LayoutParams(-1,-1));
        videoTransition=image();videoTransition.setVisibility(View.GONE);background.addView(videoTransition,new FrameLayout.LayoutParams(-1,-1));
        weatherCover=image();weatherCover.setVisibility(View.GONE);background.addView(weatherCover,new FrameLayout.LayoutParams(-1,-1));
        if(WallpaperGpuSupport.available(activity))createGpu();
        pickerShade=new View(activity);pickerShade.setBackgroundDrawable(WallpaperUi.shade());pickerShade.setVisibility(View.INVISIBLE);background.addView(pickerShade,new FrameLayout.LayoutParams(-1,-1));
        ambient=new Ambient(activity,homeUnit);ambient.colorChanged=()->{++ambientVersion;invalidateDock();};background.addView(ambient,new FrameLayout.LayoutParams(-1,-1));ambient.setColor(themeColor);ambient.setVisibility(View.VISIBLE);
        wallpaperBlur=new WallpaperBlur(background,(width,height,result)->{
            if(visibleGpuWeather()){
                captureGpuBlur(width,height,result);
            }else if(weatherCover.getVisibility()==View.VISIBLE){
                result.ready(WallpaperBlur.snapshot(width,height,null,weatherCover,pickerShade));
            }else if(video.visible()&&video.ready()&&current.getAlpha()<1f){
                // Before PixelCopy, native output can only blur its existing poster.
                if(!video.snapshotSupported()){
                    result.ready(blurVideoFrame(width,height,null));return;
                }
                video.snapshot(width,height,frame->{
                    try{result.ready(blurVideoFrame(width,height,frame));}finally{if(frame!=null)frame.recycle();}
                });
            }else if(gpuShowing&&gpu!=null){captureGpuBlur(width,height,result);}
            else result.ready(WallpaperBlur.snapshot(width,height,null,current,incoming,videoTransition,pickerShade,ambient));
        });video.observeFrames(()->{wallpaperBlur.invalidate();if(liquidDesktop()&&liveBackdropVisible())requestBackdrop();checkPreview();});
        appearance=new WallpaperAppearance(background,this::invalidateDock);
        staticWeather=new StaticWeatherWallpaper(activity,main,decoder,current,incoming,()->interactionUntil,
            new StaticWeatherWallpaper.Listener(){
                @Override public void entering(){
                    if(transition!=null){transition.end();transition=null;}
                    cancelPendingPreviewImage();++request;
                    setScreensaverDrift(false);gpuRequested=false;hideGpu();
                    weatherCover.setVisibility(View.GONE);ambient.setVisibility(View.INVISIBLE);
                    clearVideoTransition();stopVideo();shown=null;shownKey=null;currentBlur=incomingBlur=null;
                    wallpaperBlur.sourceChanged();updateWallpaperLayers();
                }
                @Override public void changed(boolean settled){staticWeatherFrame(settled);}
                @Override public void failed(){
                    if(previewOnly&&!staticWeather.showing())previewFailed(tr("静态天气图片暂不可用","Weather image unavailable"));
                }
            });
        String id=store.snapshot().current;
        WallpaperCatalog.Entry selected=store.entry(id);
        boolean videoCover=selected!=null&&selected.video();
        android.util.DisplayMetrics screen=activity.getResources().getDisplayMetrics();
        String sourceKey=WallpaperBackdropCache.key(store,id,screen.widthPixels,screen.heightPixels);
        WallpaperBackdropCache.Picture cached=WallpaperCatalog.DEFAULT.equals(id)?null:WallpaperBackdropCache.prepared(sourceKey);
        if(cached==null&&!WallpaperCatalog.DEFAULT.equals(id)&&!previewOnly)cached=backdropCache.read(sourceKey,renderingGlass());
        if(cached!=null){
            restoredCover=cached.fullResolution?null:cached.image;
            // The cached cover is a startup placeholder, not the full-resolution static image.
            current.setImageBitmap(cached.image);currentBlur=renderingGlass()?cached.blur:null;ambient.setVisibility(View.INVISIBLE);
            shown=id;if(videoCover||previewOnly&&cached.fullResolution)shownKey=store.imageKey(id);
            // Install before the window's first draw; the regular cover takes over immediately.
            BitmapDrawable backgroundImage=new BitmapDrawable(activity.getResources(),cached.image);backgroundImage.setGravity(Gravity.FILL);
            activity.getWindow().setBackgroundDrawable(backgroundImage);
            startupDraw=UiCompat.onDraw(root,()->root.post(this::finishStartupCover));
            DiagnosticLog.info("wallpaper.backdrop.restored","prepared cover");
        }
        // The desktop preview can borrow HOME's bitmap before its first resume.
        if(!previewOnly||videoCover||WallpaperCatalog.DEFAULT.equals(id))display(id,false);
        glassStyle.observe(this);
        home.quiet.components.ComponentRepository.get(activity).observe(componentsChanged);
    }
    private void createGpu(){
        gpu=new WallpaperGpuView(activity,new WallpaperGpuView.Listener(){public void ready(){if(gpuRequested&&!destroyed){gpuShowing=true;gpu.displayView().setAlpha(1f);weatherCover.setVisibility(View.GONE);ambient.setVisibility(View.INVISIBLE);updateWallpaperLayers();if(dockInvalidation!=null)notifyGlassViews();if(liveBackdropVisible())requestBackdrop();checkPreview();}}public void failed(String detail){gpuFailed();}});
        gpu.displayView().setAlpha(0f);gpu.displayView().setVisibility(View.GONE);background.addView(gpu.displayView(),background.indexOfChild(weatherCover)+1,new FrameLayout.LayoutParams(-1,-1));
    }
    private void componentChanged(){
        if(destroyed)return;
        ComponentRepository components=ComponentRepository.get(activity);
        String staticReady=components.readyKey(WEATHER_STATIC);
        // Keep drawing the current pack until the minute callback or a visible resume.
        if(staticReady.isEmpty()!=staticPackKey.isEmpty()){
            staticPackKey=staticReady;
            if(weatherRequested())settingsChanged();
        }
        org.json.JSONObject state=components.state("weather");
        boolean removing=state.optString("state").equals("removing")||state.optString("state").equals("remove_failed");
        boolean ready=!removing&&components.isReady("weather");
        if(removing&&!componentRemoving){
            componentRemoving=true;componentReady=false;gpuRequested=gpuShowing=false;gpuKind=gpuImageKey=gpuWeatherKey=previewGpuFailure="";
            weatherCover.setImageDrawable(null);weatherCover.setVisibility(View.GONE);weatherStill=null;weatherStillKey="";
            if(phoneWeatherStill!=null){phoneWeatherStill.recycle();phoneWeatherStill=null;}phoneWeatherKey="";
            if(gpu!=null){WallpaperGpuView old=gpu;gpu=null;background.removeView(old.displayView());old.destroy();createGpu();}
            settingsChanged();
        }else if(!removing&&componentRemoving){
            componentRemoving=false;componentReady=ready;settingsChanged();
        }else if(ready!=componentReady){
            componentReady=ready;
            if(weatherRequested())settingsChanged();
        }
    }
    private void finishStartupCover(){if(startupDraw!=null){startupDraw.run();startupDraw=null;activity.getWindow().setBackgroundDrawable(null);}}
    private int px(float value){return Math.round(value*unit);}
    private String tr(String zh,String en){return chinese?zh:en;}
    void observeMessages(Message listener){messages=listener;}
    private void notice(String message){notice(OperationFeedback.Kind.ERROR,message);}
    private void notice(OperationFeedback.Kind kind,String message){if(previewOnly&&!message.isEmpty())previewFailed(message);if(messages!=null)messages.show(message);else if(!message.isEmpty())OperationFeedback.get(activity).show(kind,message);}
    void setThemeColor(int color){themeColor=color;if(ambient.getVisibility()==View.VISIBLE)ambient.setColor(color);}
    private QuickControlGlass desktopGlass;
    private Bitmap desktopSample;
    private Canvas desktopCanvas;
    private boolean sampleDirty=true,desktopGlassBusy,desktopGlassPending;
    private int sampleRootWidth,sampleRootHeight,desktopGlassGeneration;
    private long lastDissolveGlassAt;
    private final int[] glassRoot=new int[2],glassHost=new int[2];
    private final Paint glassSampler=new Paint(Paint.FILTER_BITMAP_FLAG);

    static long liveBackdropIntervalMs(boolean liquid,boolean weatherFrame){
        if(liquid)return weatherFrame?250L:150L;
        return 350L;
    }
    static boolean shouldNotifyDissolveGlass(long nowMs,long lastAtMs){
        return lastAtMs<=0L||nowMs-lastAtMs>=64L;
    }
    private void notifyDynamicBackdrop(){
        if(!destroyed&&backdropInvalidation!=null&&appearance!=null&&appearance.revealed()){
            backdropInvalidation.run();
        }
    }
    private void notifyGlassViews(){
        sampleDirty=true;
        if(desktopGlassBusy)desktopGlassPending=true;
        invalidateGlassOverlays();
    }
    private void invalidateGlassOverlays(){
        if(dockInvalidation!=null)dockInvalidation.run();
        if(pickerHeader!=null&&liquidDesktop()){
            for(int i=0;i<pickerHeader.getChildCount();i++)pickerHeader.getChildAt(i).invalidate();
        }
    }
    private void releaseDesktopGlass(){
        ++desktopGlassGeneration;desktopGlassBusy=false;desktopGlassPending=false;
        desktopGlass=null;desktopCanvas=null;desktopSample=null;sampleDirty=true;
    }

    boolean liquidDesktop(){return (glassPreview==null?glassStyle.mode():glassPreview)==GlassStyle.Mode.LIQUID;}

    // The Dock, empty card and visible labels share one screen-aligned wallpaper frame.
    boolean drawDesktopGlass(Canvas canvas,View host,RectF bounds,float radius,LiquidGlassLens edge,boolean whiteInk){
        if(!liquidDesktop() || !GlassStyle.rendering(GlassStyle.Mode.LIQUID))return false;
        int width=root.getWidth(),height=root.getHeight();
        if(width<1||height<1)return false;
        if(desktopGlass==null)desktopGlass=new QuickControlGlass(null,root);
        if(sampleDirty||width!=sampleRootWidth||height!=sampleRootHeight){
            int sw=Math.min(480,width),sh=Math.max(1,Math.round(sw*(height/(float)width)));
            if(desktopSample==null||desktopSample.getWidth()!=sw||desktopSample.getHeight()!=sh){
                desktopSample=Bitmap.createBitmap(sw,sh,Bitmap.Config.ARGB_8888);
                desktopCanvas=new Canvas(desktopSample);
            }
            sampleDirty=false;sampleRootWidth=width;sampleRootHeight=height;
            int save=desktopCanvas.save();
            desktopCanvas.drawColor(Color.BLACK);
            desktopCanvas.scale(sw/(float)width,sh/(float)height);
            drawGlassBackground(desktopCanvas,glassSampler);
            desktopCanvas.restoreToCount(save);
            boolean lens=GlassStyle.refracting(GlassStyle.Mode.LIQUID);
            scheduleDesktopGlassPrepare(desktopSample,lens);
            if(!desktopGlass.hasSource())return false;
        }
        root.getLocationOnScreen(glassRoot);host.getLocationOnScreen(glassHost);
        float hx=host.getScaleX(),hy=host.getScaleY(),sx=root.getScaleX()*hx,sy=root.getScaleY()*hy;
        if(sx<=0||sy<=0||!desktopGlass.alignCrop(host,Math.round((glassRoot[0]-glassHost[0])/sx),
                Math.round((glassRoot[1]-glassHost[1])/sy),Math.round(width/hx),Math.round(height/hy)))return false;
        if(whiteInk)desktopGlass.drawCard(canvas,bounds,radius,homeUnit,edge);
        else desktopGlass.draw(canvas,bounds,radius,homeUnit,edge);
        return true;
    }

    private void scheduleDesktopGlassPrepare(Bitmap source,boolean lens){
        if(destroyed)return;
        if(desktopGlassBusy){desktopGlassPending=true;return;}
        Bitmap copy=null;
        try{copy=source.copy(Bitmap.Config.ARGB_8888,false);}catch(OutOfMemoryError ignored){}
        if(copy==null)return;
        desktopGlassBusy=true;desktopGlassPending=false;
        final int gen=desktopGlassGeneration;
        final Bitmap sample=copy;
        glassWorker.execute(()->{
            QuickControlGlass.Prepared prepared=QuickControlGlass.prepare(sample,lens,320,false,false);
            main.post(()->{
                desktopGlassBusy=false;
                if(destroyed||gen!=desktopGlassGeneration||!liquidDesktop()||!GlassStyle.rendering(GlassStyle.Mode.LIQUID)||desktopGlass==null)return;
                desktopGlass.applyPrepared(prepared);
                invalidateGlassOverlays();
                if(desktopGlassPending){
                    desktopGlassPending=false;
                    sampleDirty=true;
                    invalidateGlassOverlays();
                }
            });
        });
    }

    void observeDock(Runnable invalidation){dockInvalidation=invalidation;}
    void observePoster(Runnable listener){posterSaved=listener;}
    MovieWallpaperFeed displayedMovie(){
        return temporaryMedia==null&&!(previewOnly?previewWeather:store.weatherEnabled())&&WallpaperCatalog.DAILY.equals(selectedId())&&WallpaperCatalog.DAILY.equals(shown)?store.displayedMovie(shownKey):null;
    }
    void observeBackdrop(Runnable invalidation){backdropInvalidation=invalidation;}
    // Source commits mark one pending snapshot; reveal frames only flush it when stable.
    private void backdropReady(){backdropPending=true;flushBackdrop();}
    private void flushBackdrop(){if(destroyed||!backdropPending||appearance==null||!appearance.revealed()||incomingBlur!=null)return;backdropPending=false;if(backdropInvalidation!=null)backdropInvalidation.run();}
    private void invalidateDock(){updateGpuBackground();checkPreview();if(dockInvalidation!=null)notifyGlassViews();if(wallpaperBlur!=null)wallpaperBlur.invalidate();flushBackdrop();}
    private Bitmap blurVideoFrame(int width,int height,Bitmap frame){
        if(DiagnosticProbe.allow("wallpaper.frame_source",1000))DiagnosticProbe.observed("wallpaper.blur.source","source="+(frame!=null?"video_snapshot":"poster_fallback")+" frame="+(frame!=null?"present":"null")+" outputGeneration="+video.outputGeneration()+" preview="+(picker!=null)+" wallpaper="+VideoDiagnostics.wallpaper(shown));
        if(frame!=null)return WallpaperBlur.snapshot(width,height,frame,current,incoming,videoTransition,pickerShade,ambient);
        // A playing TextureView may not allow readback. Its hidden cover is still a valid blur source.
        Bitmap poster=current.getDrawable() instanceof BitmapDrawable?((BitmapDrawable)current.getDrawable()).getBitmap():null;
        return poster==null?null:WallpaperBlur.snapshot(width,height,poster,videoTransition,pickerShade,ambient);
    }
    void setDesktopEffects(int blur,int brightness,int fade){setDesktopEffects(blur,blur,0,brightness,fade);}
    void setDesktopEffects(int first,int second,float progress,int brightness,int fade){firstBlur=first;secondBlur=second;desktopProgress=progress;desktopBlur=Math.round(first+(second-first)*progress);desktopBrightness=brightness;desktopFade=fade;updateDesktopEffects();}
    private long interactionUntil;
    void interaction(){interaction(200);}
    void interaction(int duration){interactionUntil=SystemClock.uptimeMillis()+duration;ComponentRepository.deferStaticUpdates(Math.max(1500,duration));wallpaperBlur.interaction();if(gpu!=null&&(weatherSelected()||video.visible()))gpu.interaction(duration);}
    private void updateDesktopEffects(){
        boolean separate=temporaryMedia!=null||picker!=null;boolean progressive=progressive();
        String context="scope="+(temporaryMedia!=null?"temporary_media":picker!=null?"picker_preview":"desktop")+" configuredFirst="+firstBlur+" configuredSecond="+secondBlur+" appliedFirst="+(separate?0:firstBlur)+" appliedSecond="+(separate?0:secondBlur);
        if(!context.equals(diagnosticBlurContext)){diagnosticBlurContext=context;DiagnosticLog.info("wallpaper.blur.context",context+" progress="+desktopProgress+" persistence=caller_values");}
        // Filter the moving texture at half size; sharp wallpaper and all foreground UI stay full size.
        float scale=Build.VERSION.SDK_INT>=31&&!separate&&video.visible()&&!video.nativeOutput()&&!progressive&&desktopBlur>0?2f:1f;
        if(background.getScaleX()!=scale){background.setScaleX(scale);background.setScaleY(scale);background.requestLayout();}
        // Reuse both page caches for live video; compiling blur filters during scroll stalls the render thread.
        updateWallpaperLayers();
        int strength=!separate&&progressive?Math.round(firstBlur*(1-desktopProgress)):0;
        video.progressive(!separate&&progressive,strength);if(separate)wallpaperBlur.amount(0);else wallpaperBlur.blend(progressive?0:firstBlur,secondBlur,desktopProgress);
        if(gpu!=null&&gpuRequested&&!"weather".equals(gpuKind))gpu.strength(strength);
        else if(gpu==null&&progressive&&firstBlur>0&&desktopProgress<1)updateGpuBackground();
        appearance.brightness(separate?100:desktopBrightness);if(separate){fadePending=false;appearance.finish();}
    }
    private boolean visibleGpuWeather(){return gpuShowing&&gpu!=null&&"weather".equals(gpuKind);}
    private void captureGpuBlur(int width,int height,WallpaperBlur.Result result){
        gpu.backdropSnapshot(width,height,frame->{
            try{result.ready(frame==null?null:WallpaperBlur.snapshot(width,height,frame,pickerShade));}
            finally{if(frame!=null)frame.recycle();}
        });
    }
    private void updateWallpaperLayers(){
        if(wallpaperBlur==null)return;
        boolean nativeWeather=active&&gpuRequested&&gpu!=null&&gpu.nativeOutput();
        wallpaperBlur.nativeVideo(nativeWeather||video.visible()&&video.ready()&&video.nativeOutput()&&!progressive(),nativeWeather?-1-gpu.outputGeneration():video.outputGeneration());
        boolean live=visibleGpuWeather();
        String source=live?"gpu:"+gpuWeatherKey+":"+gpu.outputGeneration()
                :weatherCover.getVisibility()==View.VISIBLE?"cover:"+weatherStillKey:"";
        if(!source.equals(blurWeatherSource)){
            blurWeatherSource=source;
            wallpaperBlur.weatherSourceChanged(live);
        }
    }
    @Override public void glassChanged(boolean samplingChanged){
        if(!liquidDockEnabled())liquidVideoFrame=null;
        if(!liquidDesktop()||!GlassStyle.rendering(GlassStyle.Mode.LIQUID))releaseDesktopGlass();
        if(samplingChanged&&glassPreview==null)refreshGlassBackdrop();
        else if(!destroyed&&dockInvalidation!=null)notifyGlassViews();
    }
    void previewGlass(GlassStyle.Mode draft){
        if(glassPreview==draft)return;
        boolean wasRendering=renderingGlass();
        glassPreview=draft;
        if(!liquidDockEnabled())liquidVideoFrame=null;
        if(!liquidDesktop()||!GlassStyle.rendering(GlassStyle.Mode.LIQUID))releaseDesktopGlass();
        if(wasRendering!=renderingGlass())refreshGlassBackdrop();
        else if(dockInvalidation!=null)notifyGlassViews();
    }
    private void refreshGlassBackdrop(){
        if(destroyed)return;
        if(previewOnly)++previewGlassRevision;
        main.removeCallbacks(captureBackdrop);
        backdropQueued=false;
        backdropRetries=0;
        if(!renderingGlass()){
            liquidVideoFrame=null;
            currentBlur=incomingBlur=null;
            if(liveBackdrop!=null){liveBackdrop.recycle();liveBackdrop=null;}
            liveBackdropKey="";
        }else if(active){
            if(staticWeather.showing())prepareStaticBackdrop();else ensureCurrentBlur(shown);
            if(liveBackdropVisible())requestBackdrop();
        }
        if(dockInvalidation!=null)notifyGlassViews();
        checkPreview();
    }
    private boolean renderingGlass(){
        GlassStyle.Mode draft=glassPreview;
        return draft==null?glassStyle.rendering():GlassStyle.rendering(draft);
    }
    private int glassRevision(){return previewOnly?previewGlassRevision:glassStyle.revision();}
    private boolean validGlass(int revision){return revision==glassRevision()&&renderingGlass();}
    private Bitmap prepareGlass(Bitmap source,int width,int height){
        int revision=glassRevision();
        if(!validGlass(revision))return null;
        Bitmap prepared=DockBackdropDrawable.prepare(source,width,height,previewOnly?null:glassStyle);
        if(prepared!=null&&!validGlass(revision)){prepared.recycle();return null;}
        return prepared;
    }
    private boolean progressive(){return WallpaperGpuSupport.available(activity)&&(staticWeather==null||!staticWeather.showing())&&(progressiveOverride==null?"progressive".equals(desktopSettings.homeBlurMode()):progressiveOverride);}
    void previewProgressive(Boolean value){progressiveOverride=value;updateDesktopEffects();}
    /** Share prepared pixels without retaining HOME or starting its media players. */
    void seedPreview(WallpaperController source){
        if(!previewOnly||source==null||source.destroyed||source.temporaryMedia!=null||source.picker!=null)return;
        if(source.staticWeather.showing()){
            WallpaperBackdropCache.Picture prepared=WallpaperBackdropCache.prepared("static-weather:"+source.staticWeatherKey());
            if(prepared!=null){++request;current.setImageBitmap(prepared.image);currentBlur=prepared.blur;ambient.setVisibility(View.INVISIBLE);}
            return;
        }
        String id=store.currentId(),key=store.imageKey(id);
        if(weatherSelected()&&source.weatherStill!=null&&source.weatherStillKey.equals(source.weatherPreviewKey())){weatherStill=source.weatherStill;weatherStillKey=source.weatherStillKey;weatherStillRaw=source.weatherStillRaw;weatherCover.setImageBitmap(weatherStill);showWeatherCover();}
        if(!id.equals(source.shown)||!key.equals(source.shownKey)||!(source.current.getDrawable() instanceof BitmapDrawable))return;
        WallpaperCatalog.Entry entry=store.entry(id);if((entry==null||!entry.video())&&source.currentBlur==null&&renderingGlass())return;
        ++request;current.setImageBitmap(((BitmapDrawable)source.current.getDrawable()).getBitmap());currentBlur=renderingGlass()?source.currentBlur:null;shown=id;shownKey=key;
        ambient.setVisibility(View.INVISIBLE);
    }
    boolean previewCoverReady(){
        if(!previewSyncError.isEmpty())return true;
        if(active){
            if(gpuRequested&&!gpuShowing)return false;
            WallpaperCatalog.Entry selected=store.entry(selectedId());
            if(selected!=null&&selected.video()&&!weatherSelected()&&(!video.ready()||current.getAlpha()>0f))return false;
            if(!wallpaperBlur.previewReady())return false;
        }
        if(staticWeather.showing()||weatherSelected()&&weatherCover.getVisibility()==View.VISIBLE||gpuShowing&&weatherSelected())return true;
        WallpaperCatalog state=store.snapshot();
        String id=selectedId();
        if(WallpaperCatalog.DAILY.equals(id)&&!store.cached(state.dailyImages.get(state.dailySource)))id=state.dailyFallback();
        WallpaperCatalog.Entry entry=state.find(id);
        if(entry==null)return true;
        return id.equals(shown)&&store.imageKey(id).equals(shownKey)&&(WallpaperCatalog.DEFAULT.equals(id)||entry!=null&&entry.video()||!renderingGlass()||currentBlur!=null);
    }
    private String selectedId(){return previewOnly&&previewId!=null?previewId:store.currentId();}
    private boolean weatherRequested(){return picker==null&&(temporaryMedia!=null?temporaryWeather:previewOnly?previewWeather:store.weatherEnabled());}
    private boolean weatherSelected(){return weatherRequested()&&WeatherWallpaperMode.ready(activity);}
    private boolean gpuWeatherFailed(){return "weather".equals(previewGpuFailure)&&failedWeatherVersion==store.manualVersion();}
    private boolean staticSelected(WeatherData weather){
        return weatherRequested()&&!staticPackKey.isEmpty()&&(gpuWeatherFailed()||weather==null
            ||!weather.usable(System.currentTimeMillis())||WEATHER_STATIC.equals(WeatherWallpaperMode.selected(activity)));
    }
    private boolean refreshStaticWeather(){
        WeatherData weather=weatherRequested()?new WeatherStore(activity).cached(chinese):null;
        if(!staticSelected(weather))return false;
        if(active)staticWeather.update(staticPackKey,weather,skyClock.millis(),followWeatherDayNight());
        return true;
    }
    String staticWeatherKey(){return staticWeather.previewKey();}
    float staticWeatherHeaderLuminance(){return staticWeather.showing()?staticHeaderLuminance:-1f;}
    private void staticWeatherFrame(boolean settled){
        wallpaperBlur.invalidate();
        if(settled){
            updateDesktopEffects();
            prepareStaticBackdrop();
            if(fadePending){fadePending=false;desktopRevealed=true;}
            backdropReady();
            checkPreview();
        }
        if(dockInvalidation!=null)notifyGlassViews();
    }
    private void prepareStaticBackdrop(){
        if(!staticWeather.showing()||root.getWidth()<1||root.getHeight()<1)return;
        String key=staticWeatherKey();
        if(key.equals(staticBackdropKey)&&staticWeatherBackdrop!=null)return;
        Bitmap cover;
        try{cover=WallpaperBlur.snapshot(320,Math.max(1,Math.round(320*root.getHeight()/(float)root.getWidth())),null,current,incoming);}
        catch(RuntimeException|OutOfMemoryError error){DiagnosticLog.error("wallpaper.weather_static.cover",error);return;}
        if(cover==null)return;
        int width=root.getWidth(),height=root.getHeight();
        decoder.execute(()->{
            Bitmap blur=null;
            try{blur=prepareGlass(cover,width,height);}
            catch(RuntimeException|OutOfMemoryError error){DiagnosticLog.error("wallpaper.weather_static.backdrop",error);}
            Bitmap ready=blur;
            main.post(()->{
                if(destroyed||!key.equals(staticWeatherKey())){cover.recycle();if(ready!=null)ready.recycle();return;}
                themeColor=cover.getPixel(cover.getWidth()/2,cover.getHeight()/3);
                int color=cover.getPixel(cover.getWidth()/3,cover.getHeight()/8);
                staticHeaderLuminance=(.2126f*Color.red(color)+.7152f*Color.green(color)+.0722f*Color.blue(color))/255f;
                staticWeatherBackdrop=ready==null?cover:ready;staticBackdropKey=key;
                if(!previewOnly)WallpaperBackdropCache.prepare("static-weather:"+key,cover,ready,false);
                else if(ready!=null&&ready!=cover)cover.recycle();
                if(dockInvalidation!=null)notifyGlassViews();
                backdropReady();
            });
        });
    }
    void updateVideoVolume(){
        if(destroyed)return;
        if(!active){video.setVolume(0);return;}
        if(temporaryMedia!=null){video.setVolume(temporaryWeather?0:temporaryVolume);return;}
        WallpaperCatalog catalog=store.snapshot();
        if(picker!=null&&volumeButton!=null)refreshVolumeButton(catalog);
        boolean audible=previewOnly?!previewMuted:catalog.audible();
        video.setVolume(audible?catalog.volume:0);
    }
    void previewWallpaper(String id,boolean weather,boolean dayNight,boolean muted){
        if(!previewOnly)throw new IllegalStateException("Not a settings preview");String imageKey=store.imageKey(id);boolean changed=store.manualVersion()!=manualVersion||!java.util.Objects.equals(previewId,id)||!java.util.Objects.equals(previewImageKey,imageKey)||previewWeather!=weather||previewDayNight!=dayNight;refreshManualSelection();previewId=id;previewImageKey=imageKey;previewWeather=weather;previewDayNight=dayNight;previewMuted=muted;updateVideoVolume();if(changed){previewSyncError="";if(messages!=null)messages.show("");if(active){restoreSelected();updateDesktopEffects();daily.environmentChanged();}}
    }
    void awaitPreview(long operation,PreviewResult listener){
        cancelPreview();if(!previewGpuFailure.isEmpty()&&!weatherSelected()&&!(progressive()&&firstBlur>0))previewSyncError="";previewOperation=operation;previewResult=listener;checkPreview();
    }
    private void cancelPreview(){
        previewResult=null;previewQueued=false;previewDone=false;
        if(previewDraw!=null){previewDraw.run();previewDraw=null;}if(gpu!=null)gpu.afterFrame(null);
    }
    private void previewFailed(String error){
        previewSyncError=error;
        if(previewResult!=null&&!error.isEmpty()){previewDone=true;previewResult.result(previewOperation,error);}
    }
    private void checkPreview(){
        if(!previewOnly||previewResult==null||!active||destroyed||previewDone||previewQueued)return;
        if(!previewSyncError.isEmpty()){previewFailed(previewSyncError);return;}
        WallpaperCatalog state=store.snapshot();
        String id=selectedId();
        if(WallpaperCatalog.DAILY.equals(id)&&!store.cached(state.dailyImages.get(state.dailySource)))id=state.dailyFallback();
        WallpaperCatalog.Entry selected=state.find(id);
        if(weatherSelected()){
            WeatherData data=new WeatherStore(activity).cached(chinese);
            if(staticSelected(data)){if(!staticWeather.showing())return;}
            else{
                if(gpu==null||!previewGpuFailure.isEmpty()||data==null||!data.usable(System.currentTimeMillis())){previewFailed(tr("天气效果暂不可用，预览未同步","Weather preview unavailable"));return;}
                if(!gpuRequested||!gpuShowing)return;
            }
        }else if(selected!=null&&selected.video()){
            if(id.equals(failedVideo)){previewFailed(videoFailure.hint(chinese));return;}
            if(!id.equals(playingVideo)||!video.ready())return;
        }else{
            if(selected==null&&!WallpaperCatalog.DEFAULT.equals(id)){previewFailed(tr("背景素材不可用","Background media unavailable"));return;}
            if(!id.equals(shown)||!store.imageKey(id).equals(shownKey)&&!WallpaperCatalog.DEFAULT.equals(id))return;
            if(!previewGpuFailure.isEmpty()&&progressive()&&firstBlur>0){previewFailed(tr("背景效果暂不可用，预览未同步","Background effect unavailable"));return;}
            if(gpuRequested&&!gpuShowing)return;
        }
        previewQueued=true;long operation=previewOperation;
        if(gpuRequested&&gpu!=null)gpu.afterFrame(()->previewDraw(operation));else previewDraw(operation);
    }
    private void previewDraw(long operation){
        if(previewResult==null||previewOperation!=operation||previewDone||!active)return;
        previewDraw=UiCompat.onDraw(root,()->root.post(()->{
            if(previewResult==null||previewOperation!=operation||previewDone||!active)return;
            if(previewDraw!=null){previewDraw.run();previewDraw=null;}previewDone=true;previewResult.result(operation,"");
        }));root.invalidate();
    }
    void previewFade(int millis){if(active)appearance.fadeIn(millis);}
    void previewFinish(){appearance.finish();}
    void weatherChanged(){if(weatherRequested())restoreSelected();updateGpuBackground();}
    private void showWeatherCover(){if(weatherSelected()&&!staticWeather.showing())showWeatherCover(weatherPreviewKey());}
    private void showWeatherCover(String weatherKey){
        if(weatherStill==null||!weatherStillKey.equals(weatherKey))return;
        weatherCover.setVisibility(View.VISIBLE);ambient.setVisibility(View.INVISIBLE);updateWallpaperLayers();
    }
    private long failedWeatherVersion=-1;
    boolean lightWeather(){return gpu!=null&&gpu.lightWeather();}
    boolean slowGlass(){return SystemClock.uptimeMillis()<interactionUntil||gpu!=null&&gpu.economyWeather();}
    private void gpuFailed(){
        if(destroyed||!gpuRequested)return;
        previewGpuFailure=gpuKind;
        gpuRequested=false;
        if("weather".equals(gpuKind)){
            WeatherWallpaperMode.rendererFailed(activity);
            failedWeatherVersion=store.manualVersion();
            if(refreshStaticWeather()){
                showWeatherCover();
                hideGpu();
                return;
            }
            weatherCover.setVisibility(View.GONE);
            if(glassSurface!=null)glassSurface.update(null,false);
            final long version=failedWeatherVersion=store.manualVersion();
            if(!previewOnly&&temporaryMedia==null&&store.weatherEnabled()){
                // Keep the existing still and let an explicit new selection win the race.
                decoder.execute(()->{
                    try{
                        long fallbackVersion;
                        synchronized(store){
                            if(version!=store.manualVersion()||!store.weatherEnabled())return;
                            store.removeWeather();
                            fallbackVersion=store.manualVersion();
                        }
                        main.post(()->{
                            if(destroyed||weatherSelected()||store.manualVersion()!=fallbackVersion)return;
                            restoreSelected();updateGpuBackground();
                            PhoneSettingsSession.get(activity).configurationChanged();
                            if(active&&!WeatherWallpaperMode.staticReady(activity))OptionalComponentsUi.offerAfterFailure(activity,chinese);
                        });
                    }catch(IOException error){DiagnosticLog.error("wallpaper.weather.fallback",error);}
                });
            }
        }
        hideGpu();
        if(active&&(!"weather".equals(gpuKind)||previewOnly))
            notice(tr("背景效果暂不可用，已使用静态背景","Background effect unavailable; using the static background"));
    }
    private void hideGpu(){
        backdropRetries=0;
        if(gpu==null)return;gpu.active(false);gpu.displayView().setVisibility(View.GONE);gpu.displayView().setAlpha(0f);if(gpuShowing){gpuShowing=false;boolean plain=current.getDrawable()==null&&!video.ready()&&weatherCover.getVisibility()!=View.VISIBLE;ambient.setVisibility(plain?View.VISIBLE:View.INVISIBLE);}updateWallpaperLayers();
    }
    private void updateGpuBackground(){
        if(gpu==null||destroyed||ambient==null)return;
        boolean separate=temporaryMedia!=null||picker!=null;boolean weather=weatherRequested()&&WeatherWallpaperMode.gpuReady(activity);
        WeatherData weatherData=weather?new WeatherStore(activity).cached(chinese):null;
        if("weather".equals(previewGpuFailure)&&(!weather||failedWeatherVersion!=store.manualVersion()))previewGpuFailure="";
        if(staticSelected(weatherData)){
            gpuRequested=false;
            if(glassSurface!=null)glassSurface.update(null,false);
            hideGpu();
            return;
        }
        if(weatherData==null||!weatherData.usable(System.currentTimeMillis()))weather=false;
        if(glassSurface!=null)glassSurface.update(weather&&!separate&&!"weather".equals(previewGpuFailure)?weatherData:null,active);
        String kind=weather?"weather":"image";
        WallpaperCatalog.Entry entry=store.entry(selectedId());boolean picture=entry==null||!entry.video();boolean need=weather||!separate&&progressive()&&firstBlur>0&&desktopProgress<1&&picture;
        String weatherKey=weather?weatherPreviewKey(weatherData):"";
        if(!weather||!weatherStillKey.equals(weatherKey))weatherCover.setVisibility(View.GONE);
        if(!weather&&picture&&!selectedId().equals(shown)&&!selectedId().equals(rotatingTo)){gpuRequested=false;hideGpu();return;}
        if(!need||previewGpuFailure.equals(kind)){gpuRequested=false;hideGpu();return;}
        if(!gpuKind.equals(kind)&&gpuShowing){
            gpuShowing=false;gpu.displayView().setAlpha(0f);
        }
        if(weather&&!gpuShowing)showWeatherCover(weatherKey);
        // Losing focus to a translucent panel stops updates without destroying its visible Surface.
        if(!active){gpu.active(false);updateWallpaperLayers();return;}
        gpuKind=kind;gpuRequested=true;gpu.displayView().setVisibility(View.VISIBLE);gpu.strength(!separate&&progressive()?Math.round(firstBlur*(1-desktopProgress)):0);
        if(weather){if(gpuShowing){ambient.setVisibility(View.INVISIBLE);}boolean follow=followWeatherDayNight();gpu.weatherMode(store.weatherQuality(),!previewOnly);gpu.weather(WeatherWallpaperScene.key(weatherData),WeatherIllumination.at(skyClock.millis(),weatherData.latitude,weatherData.longitude,follow),weatherData.atmosphere);gpuWeatherKey=weatherKey;}
        else{gpu.weather("");if(video.visible()&&!playingVideo.isEmpty()){updateWallpaperLayers();return;}
            boolean dissolve=rotatingTo!=null&&hasBackdropBitmap(incoming);
            ImageView target=dissolve?incoming:current;
            String key=hasBackdropBitmap(target)&&(dissolve||incoming.getDrawable()==null&&current.getAlpha()==1f)
                    ?"image:"+System.identityHashCode(((BitmapDrawable)target.getDrawable()).getBitmap())
                    :System.identityHashCode(current.getDrawable())+":"+System.identityHashCode(incoming.getDrawable())+":"+current.getAlpha()+":"+incoming.getAlpha()+":"+ambientVersion;
            if(!key.equals(gpuImageKey)&&background.getWidth()>0){
                Bitmap image=null;
                try{
                    int w=Math.min(1280,background.getWidth()),h=Math.min(720,background.getHeight());
                    if(dissolve)image=WallpaperBlur.still(w,h,incoming);
                    else if(current.getDrawable()!=null)image=WallpaperBlur.snapshot(w,h,null,current,incoming);
                    else{w=Math.min(960,background.getWidth());h=Math.max(1,Math.round(w*background.getHeight()/(float)background.getWidth()));image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(image);canvas.scale(w/(float)Math.max(1,ambient.getWidth()),h/(float)Math.max(1,ambient.getHeight()));ambient.draw(canvas);}
                    gpu.image(image,dissolve);gpuImageKey=key;
                }catch(RuntimeException|OutOfMemoryError error){DiagnosticLog.error("wallpaper.gpu.image_failed",error);previewGpuFailure=kind;gpuRequested=false;hideGpu();}
                finally{if(image!=null)image.recycle();}
            }
        }
        gpu.active(active);updateWallpaperLayers();
    }
    private int fadeDuration(int original){return temporaryMedia!=null||picker!=null?original:desktopFade;}
    private void revealDesktop(boolean changed){if(!active||temporaryMedia!=null||picker!=null)return;if(fadePending||changed){fadePending=false;desktopRevealed=true;appearance.fadeIn(desktopFade);}}
    String settingsWeatherKey(){
        if(!previewOnly||destroyed||!weatherSelected()||!store.weatherEnabled()||followWeatherDayNight()!=store.weatherDayNight())return null;
        WeatherData data=new WeatherStore(activity).cached(chinese);
        return (staticSelected(data)?"static:":"")+weatherPreviewKey(data);
    }
    void captureSettingsWeather(String key,int width,int height,WallpaperGpuView.Capture callback){
        if(active&&staticWeather.showing()&&key.startsWith("static:"))callback.ready(WallpaperBlur.snapshot(width,height,null,current,incoming));
        else if(active&&visibleGpuWeather()&&key.equals(gpuWeatherKey))gpu.sourceSnapshot(width,height,callback);
        else callback.ready(null);
    }
    /** Sample the current background source, before desktop dimming and the phone's own blur. */
    void phoneDesktopBackground(WallpaperGpuView.Capture callback){
        phoneBackground(source->wallpaperBlur.preparePreview(source,desktopBlur,image->{
            if(image!=null)appearance.drawShade(new Canvas(image));
            callback.ready(image);
        }));
    }
    void phoneBackground(WallpaperGpuView.Capture callback){
        if(destroyed||temporaryMedia!=null||picker!=null||root.getWidth()<1){callback.ready(null);return;}
        int width=Math.min(640,root.getWidth()),height=Math.max(1,Math.round(width*root.getHeight()/(float)root.getWidth()));
        if(staticWeather.showing())callback.ready(WallpaperBlur.snapshot(width,height,null,current,incoming));
        else if(weatherSelected()){
            // The QR panel pauses HOME. Its unchanged native frame remains a valid preview.
            if(gpu!=null&&gpuWeatherKey.equals(weatherPreviewKey())){
                String sourceKey=weatherPreviewKey();
                gpu.sourceSnapshot(width,height,image->{
                    if(destroyed||!sourceKey.equals(weatherPreviewKey())){
                        if(image!=null)image.recycle();
                        callback.ready(null);
                        return;
                    }
                    if(image==null){callback.ready(phoneWeatherFrame(width,height));return;}
                    // The phone session recycles the frame after encoding it.
                    try{
                        Bitmap cached=image.copy(Bitmap.Config.ARGB_8888,false);
                        if(cached!=null){
                            if(phoneWeatherStill!=null)phoneWeatherStill.recycle();
                            phoneWeatherStill=cached;
                            phoneWeatherKey=sourceKey;
                        }
                    }catch(OutOfMemoryError unavailable){}
                    callback.ready(image);
                });
            }
            else callback.ready(phoneWeatherFrame(width,height));
        }else if(video.visible()&&video.ready())video.snapshot(width,height,callback::ready);
        else callback.ready(WallpaperBlur.snapshot(width,height,null,current,incoming,ambient));
    }
    private Bitmap phoneWeatherFrame(int width,int height){String key=weatherPreviewKey();Bitmap source=phoneWeatherStill!=null&&phoneWeatherKey.equals(key)?phoneWeatherStill:weatherStill!=null&&weatherStillRaw&&weatherStillKey.equals(key)?weatherStill:null;if(source==null)return null;Bitmap image=Bitmap.createScaledBitmap(source,width,height,true);return image==source?image.copy(Bitmap.Config.ARGB_8888,false):image;}
    private boolean followWeatherDayNight(){return temporaryMedia!=null?temporaryDayNight:previewOnly?previewDayNight:store.weatherDayNight();}
    private String weatherPreviewKey(){return weatherPreviewKey(new WeatherStore(activity).cached(chinese));}
    private String weatherPreviewKey(WeatherData data){return new WeatherStore(activity).key(chinese)+":"+(data==null?0:data.fetchedAt)+":"+followWeatherDayNight()+":"+(data!=null&&data.usable(System.currentTimeMillis()));}
    void topShelf(Bitmap image) {
        if (topShelfBackdrop == null) {
            if (image == null) return;
            topShelfBackdrop = new TopShelfBackdrop(activity);
            root.addView(topShelfBackdrop, root.indexOfChild(background) + 1, new FrameLayout.LayoutParams(-1, -1));
        }
        topShelfBackdrop.image(image);
        if (dockInvalidation != null) notifyGlassViews();
    }

    private boolean liquidDockEnabled() {
        return Build.VERSION.SDK_INT >= 29 && (glassPreview == null ? glassStyle.mode() : glassPreview) == GlassStyle.Mode.LIQUID;
    }
    Bitmap liquidGlassSource() {
        if (pickerShade.getVisibility() == View.VISIBLE || topShelfBackdrop != null && topShelfBackdrop.getVisibility() == View.VISIBLE) return null;
        if (liveBackdropSource()) {
            if (liveBackdropVisible()) requestBackdrop();
            if (liveBackdrop != null && liveBackdropKey.equals(backdropKey())) {
                if (visibleGpuWeather()) return weatherStill != null ? weatherStill : liveBackdrop;
                return liquidVideoFrame != null ? liquidVideoFrame : liveBackdrop;
            }
        }
        if(staticWeather.showing()&&staticWeatherKey().equals(staticBackdropKey))return staticWeatherBackdrop;
        if (weatherSelected() && !staticWeather.showing() && weatherStill != null) return weatherStill;
        if (ambient.getVisibility() == View.VISIBLE || incoming.getAlpha() > 0 && hasBackdropBitmap(incoming)) return null;
        if (!hasBackdropBitmap(current)) return null;
        return desktopBlur > 0 && currentBlur != null ? currentBlur : ((BitmapDrawable)current.getDrawable()).getBitmap();
    }
    int liquidGlassBrightness() { return appearance.visibleBrightness(); }

    private void drawSheetBackground(Canvas canvas,Paint paint){
        if(GlassStyle.liquidActive()){drawGlassBackground(canvas,paint);return;}
        drawDockBackground(canvas,paint);
        if(content!=null)content.draw(canvas);
    }
    void drawGlassBackground(Canvas canvas,Paint paint){
        Bitmap source=glassStyle.refracting()?liquidGlassSource():null;
        if(source==null||source.isRecycled()){
            drawDockBackground(canvas,paint,glassStyle.refracting()&&desktopBlur==0&&rotatingTo!=null);
            return;
        }
        float width=root.getWidth(),height=root.getHeight();
        float scale=Math.max(width/source.getWidth(),height/source.getHeight());
        float w=source.getWidth()*scale,h=source.getHeight()*scale;
        dockScreen.set((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2);
        paint.setAlpha(255);
        canvas.drawBitmap(source,null,dockScreen,paint);
        appearance.drawShade(canvas);
    }

    void drawDockBackground(Canvas canvas,Paint paint){
        drawDockBackground(canvas,paint,false);
    }
    private void drawDockBackground(Canvas canvas,Paint paint,boolean sharp){
        canvas.drawColor(Color.BLACK);
        if(!renderingGlass())return;
        if(topShelfBackdrop!=null&&topShelfBackdrop.getVisibility()==View.VISIBLE){topShelfBackdrop.draw(canvas);return;}
        if(staticWeather.showing()&&staticWeatherBackdrop!=null&&staticWeatherKey().equals(staticBackdropKey)){
            dockScreen.set(0,0,root.getWidth(),root.getHeight());paint.setAlpha(255);
            canvas.drawBitmap(staticWeatherBackdrop,null,dockScreen,paint);
            appearance.drawShade(canvas);return;
        }
        if(liveBackdropSource()){
            if(liveBackdropVisible())requestBackdrop();
            if(liveBackdrop!=null&&liveBackdropKey.equals(backdropKey())){
                dockScreen.set(0,0,root.getWidth(),root.getHeight());paint.setAlpha(255);canvas.drawBitmap(liveBackdrop,null,dockScreen,paint);
                if(pickerShade.getVisibility()==View.VISIBLE)pickerShade.draw(canvas);appearance.drawShade(canvas);return;
            }
        }
        if(weatherSelected()&&!staticWeather.showing()&&weatherStill!=null){dockScreen.set(0,0,root.getWidth(),root.getHeight());paint.setAlpha(255);canvas.drawBitmap(weatherStill,null,dockScreen,paint);if(pickerShade.getVisibility()==View.VISIBLE)pickerShade.draw(canvas);appearance.drawShade(canvas);return;}
        if(ambient.getVisibility()==View.VISIBLE||gpuShowing&&current.getDrawable()==null){ambient.draw(canvas);appearance.drawShade(canvas);return;}
        dockScreen.set(0,0,root.getWidth(),root.getHeight());paint.setAlpha(255);
        if(!sharp&&currentBlur!=null)canvas.drawBitmap(currentBlur,null,dockScreen,paint);
        else drawBackdropSource(canvas,current,paint);
        if(!sharp&&incomingBlur!=null){paint.setAlpha(Math.round(incoming.getAlpha()*255));canvas.drawBitmap(incomingBlur,null,dockScreen,paint);paint.setAlpha(255);}
        else if(incoming.getAlpha()>0f&&hasBackdropBitmap(incoming)){paint.setAlpha(Math.round(incoming.getAlpha()*255));drawBackdropSource(canvas,incoming,paint);paint.setAlpha(255);}
        if(pickerShade.getVisibility()==View.VISIBLE)pickerShade.draw(canvas);
        appearance.drawShade(canvas);
    }
    boolean hasBackdropFrame(){
        if(destroyed||!renderingGlass()||root.getWidth()<1||root.getHeight()<1)return false;
        if(topShelfBackdrop!=null&&topShelfBackdrop.getVisibility()==View.VISIBLE)return true;
        if(liveBackdropSource()&&liveBackdrop!=null&&liveBackdropKey.equals(backdropKey()))return true;
        if(staticWeather.showing()||weatherSelected()&&weatherStill!=null)return true;
        if(ambient.getVisibility()==View.VISIBLE||gpuShowing&&current.getDrawable()==null)return true;
        return currentBlur!=null||hasBackdropBitmap(current)||incomingBlur!=null||incoming.getAlpha()>0f&&hasBackdropBitmap(incoming);
    }
    boolean backdropPreblurred(){
        if(destroyed||!renderingGlass())return false;
        if(topShelfBackdrop!=null&&topShelfBackdrop.getVisibility()==View.VISIBLE)return false;
        if(liveBackdropSource())return liveBackdrop!=null&&liveBackdropKey.equals(backdropKey());
        if(staticWeather.showing())return staticWeatherBackdrop!=null&&staticWeatherKey().equals(staticBackdropKey);
        if(weatherSelected()&&weatherStill!=null)return false;
        if(ambient.getVisibility()==View.VISIBLE||gpuShowing&&current.getDrawable()==null)return true;
        return currentBlur!=null&&(incoming.getAlpha()<=0f||incomingBlur!=null||!hasBackdropBitmap(incoming));
    }
    String displayedBackdropKey(){
        if(staticWeather.showing())return "static-weather:"+staticWeatherKey();
        if(weatherSelected())return "weather:"+followWeatherDayNight()+":"+weatherPreviewKey();
        return shown+":"+shownKey;
    }
    private boolean hasBackdropBitmap(ImageView view){
        if(view==null||!(view.getDrawable() instanceof BitmapDrawable))return false;
        Bitmap source=((BitmapDrawable)view.getDrawable()).getBitmap();
        return source!=null&&!source.isRecycled();
    }
    private void drawBackdropSource(Canvas canvas,ImageView view,Paint paint){
        if(!hasBackdropBitmap(view))return;
        Bitmap source=((BitmapDrawable)view.getDrawable()).getBitmap();
        float width=dockScreen.width(),height=dockScreen.height();
        if(width<=0||height<=0||source.getWidth()<=0||source.getHeight()<=0)return;
        float scale=Math.max(width/source.getWidth(),height/source.getHeight());
        float sw=source.getWidth()*scale,sh=source.getHeight()*scale;
        int save=canvas.save();
        canvas.clipRect(dockScreen);
        canvas.drawBitmap(source,null,new RectF((width-sw)/2f,(height-sh)/2f,(width+sw)/2f,(height+sh)/2f),paint);
        canvas.restoreToCount(save);
    }
    private boolean liveBackdropSource(){return !destroyed&&renderingGlass()&&(gpuShowing&&weatherSelected()||video.visible()&&video.ready()&&current.getAlpha()<1f);}
    private boolean liveBackdropVisible(){return active&&root.isShown()&&root.hasWindowFocus()&&liveBackdropSource();}
    static String liveBackdropKey(int styleRevision,boolean weather,String weatherKey,String videoId,int videoVersion,int outputGeneration){
        return styleRevision+":"+(weather?"weather:"+(weatherKey==null?"":weatherKey):"video:"+(videoId==null?"":videoId)+":"+videoVersion+":"+outputGeneration);
    }
    private String backdropKey(){return liveBackdropKey(glassRevision(),visibleGpuWeather(),gpuWeatherKey,playingVideo,videoRequest,video.outputGeneration());}
    private void requestBackdrop(){
        if(backdropQueued||backdropBusy||!liveBackdropVisible())return;
        backdropQueued=true;
        long now=SystemClock.uptimeMillis();
        boolean weatherFrame=gpuShowing&&weatherSelected();
        boolean missing=liveBackdrop==null||!liveBackdropKey.equals(backdropKey());
        long interval=liveBackdropIntervalMs(liquidDesktop(),weatherFrame);
        long earliest=missing?interactionUntil:Math.max(backdropAt+interval,interactionUntil);
        main.postDelayed(captureBackdrop,Math.max(0,earliest-now));
    }
    private void captureBackdrop(){
        backdropQueued=false;if(!liveBackdropVisible()||root.getWidth()==0)return;backdropBusy=true;backdropAt=SystemClock.uptimeMillis();String key=backdropKey();
        boolean weatherFrame=gpuShowing&&weatherSelected();
        int maxEdge=weatherFrame?320:240;
        int width=Math.min(maxEdge,root.getWidth()),height=Math.max(1,Math.round(width*root.getHeight()/(float)root.getWidth()));String weatherKey=weatherPreviewKey();boolean raw=!progressive()||Math.round(firstBlur*(1-desktopProgress))==0;
        if(weatherFrame){
            gpu.backdropSnapshot(width,height,image->prepareBackdrop(image,key,weatherKey,raw));
        }else video.snapshot(width,height,image->prepareBackdrop(image,key,weatherKey,raw));
    }
    private void prepareBackdrop(Bitmap image,String key,String weatherKey,boolean raw){
        if(image==null||!liveBackdropVisible()||!key.equals(backdropKey())){
            if(image!=null)image.recycle();
            backdropBusy=false;
            retryBackdropIfNeeded(image==null);
            return;
        }
        boolean weatherFrame=gpuShowing&&weatherSelected();
        if((!weatherFrame||weatherFrame&&liquidDesktop())&&liquidDockEnabled()){
            backdropBusy=false;
            backdropRetries=0;
            boolean changed=!key.equals(liveBackdropKey);
            if(weatherFrame&&weatherKey.equals(gpuWeatherKey)){
                weatherStill=image;weatherStillKey=weatherKey;weatherStillRaw=raw;weatherCover.setImageBitmap(image);
            }else liquidVideoFrame=image;
            liveBackdrop=image;
            liveBackdropKey=key;
            if(dockInvalidation!=null)notifyGlassViews();
            if(changed)backdropReady();
            else notifyDynamicBackdrop();
            if(liveBackdropVisible())requestBackdrop();
            return;
        }
        if(weatherFrame&&liquidDockEnabled()){
            backdropBusy=false;
            backdropRetries=0;
            boolean changed=!key.equals(liveBackdropKey);
            if(weatherKey.equals(gpuWeatherKey)){
                weatherStill=image;weatherStillKey=weatherKey;weatherStillRaw=raw;weatherCover.setImageBitmap(image);
            }
            liveBackdrop=image;
            liveBackdropKey=key;
            if(dockInvalidation!=null)notifyGlassViews();
            if(changed)backdropReady();
            else notifyDynamicBackdrop();
            if(liveBackdropVisible())requestBackdrop();
            return;
        }
        decoder.execute(()->{
            if(!renderingGlass()||!key.equals(backdropKey())){
                main.post(()->{
                    image.recycle();backdropBusy=false;
                    retryBackdropIfNeeded(false);
                    if(renderingGlass()&&dockInvalidation!=null)notifyGlassViews();
                });return;
            }
            Bitmap blurred=null;try{blurred=prepareGlass(image,root.getWidth(),root.getHeight());}catch(RuntimeException|OutOfMemoryError error){DiagnosticLog.error("wallpaper.backdrop.filter_failed",error);}
            Bitmap ready=blurred;main.post(()->{
                backdropBusy=false;
                if(!liveBackdropVisible()||!key.equals(backdropKey())){
                    image.recycle();if(ready!=null)ready.recycle();
                    retryBackdropIfNeeded(false);
                    return;
                }
                if(weatherFrame&&weatherKey.equals(gpuWeatherKey)){weatherStill=image;weatherStillKey=weatherKey;weatherStillRaw=raw;weatherCover.setImageBitmap(image);}
                else image.recycle();
                if(ready==null){retryBackdropIfNeeded(true);return;}
                backdropRetries=0;
                boolean changed=!key.equals(liveBackdropKey);liveBackdrop=ready;liveBackdropKey=key;
                if(dockInvalidation!=null)notifyGlassViews();
                if(changed)backdropReady();
                else if(liquidDesktop())notifyDynamicBackdrop();
                if(liquidDesktop()&&liveBackdropVisible())requestBackdrop();
            });
        });
    }
    private void retryBackdropIfNeeded(boolean failedCapture){
        if(backdropQueued||backdropBusy||!liveBackdropVisible())return;
        boolean missing=liveBackdrop==null||!liveBackdropKey.equals(backdropKey());
        if(failedCapture){
            if(!missing||backdropRetries>=6)return;
            ++backdropRetries;
            backdropAt=Math.max(backdropAt,SystemClock.uptimeMillis()+200);
            backdropQueued=true;
            main.postDelayed(captureBackdrop,200);
            return;
        }
        if(missing){
            backdropRetries=0;
            requestBackdrop();
        }
    }
    private void ensureCurrentBlur(String id){
        if(destroyed||!renderingGlass()||currentBlur!=null||id==null||!id.equals(shown)||shownKey==null)return;
        String key=store.imageKey(id);
        if(!key.equals(shownKey)||!(current.getDrawable() instanceof BitmapDrawable))return;
        Bitmap source=((BitmapDrawable)current.getDrawable()).getBitmap();
        if(source==null||source.isRecycled())return;
        int styleRevision=glassRevision();
        android.util.DisplayMetrics screen=activity.getResources().getDisplayMetrics();
        int width=screen.widthPixels,height=screen.heightPixels;
        decoder.execute(()->{
            if(destroyed||!validGlass(styleRevision)||source.isRecycled())return;
            Bitmap blurred=null;
            try{blurred=prepareGlass(source,width,height);}
            catch(RuntimeException|OutOfMemoryError error){DiagnosticLog.error("wallpaper.backdrop.filter_failed",error);}
            Bitmap ready=blurred;
            main.post(()->{
                if(ready==null)return;
                if(destroyed||UiCompat.destroyed(activity)||!validGlass(styleRevision)||currentBlur!=null||!id.equals(shown)||!key.equals(shownKey)
                        ||!(current.getDrawable() instanceof BitmapDrawable)||((BitmapDrawable)current.getDrawable()).getBitmap()!=source){
                    ready.recycle();return;
                }
                currentBlur=ready;
                invalidateDock();
                backdropReady();
                cacheBackdrop(id,source,ready);
            });
        });
    }
    private ImageView image(){ImageView view=new ImageView(activity);view.setScaleType(ImageView.ScaleType.CENTER_CROP);androidx.core.view.ViewCompat.setImportantForAccessibility(view,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);return view;}
    private void cacheBackdrop(String id,Bitmap image,Bitmap blur){
        if(previewOnly||!glassStyle.rendering()||image==null||blur==null||image==restoredCover||!id.equals(store.snapshot().current))return;
        if(id.equals(shown)&&!store.imageKey(id).equals(shownKey))return;
        long now=SystemClock.uptimeMillis();
        if(store.snapshot().rotating&&now-lastBackdropSavedAt<120_000L)return;
        lastBackdropSavedAt=now;
        restoredCover=null;
        android.util.DisplayMetrics screen=activity.getResources().getDisplayMetrics();int width=screen.widthPixels,height=screen.heightPixels;
        String key=WallpaperBackdropCache.key(store,id,width,height);int styleRevision=glassStyle.revision();
        thumbnailDecoder.execute(()->{
            if(!glassStyle.valid(styleRevision)||!id.equals(store.snapshot().current)||!key.equals(WallpaperBackdropCache.key(store,id,width,height)))return;
            try{Bitmap cover=WallpaperBackdropCache.cover(image,width,height);if(glassStyle.valid(styleRevision))backdropCache.write(key,cover,blur);cover.recycle();}
            catch(RuntimeException|OutOfMemoryError e){DiagnosticLog.info("wallpaper.backdrop.save_failed","cover preparation");}
        });
    }
    private void display(String id,boolean animate){display(id,animate,null);}
    private void display(String id,boolean animate,Runnable prepared){
        display(id,animate,prepared,0);
    }
    private void display(String id,boolean animate,Runnable prepared,int rotationMillis){
        if(destroyed||leaving)return;
        if(staticWeather.showing()){
            if(prepared==null&&refreshStaticWeather())return;
            leaveStaticWeather();
        }
        WallpaperCatalog state=store.snapshot();
        WallpaperCatalog.Entry selected=state.find(id);
        if(selected!=null&&selected.custom())DiagnosticLog.info("media.evidence.use","wallpaper="+selected.id+" transfer="+selected.diagnosticTransfer+" fingerprint="+selected.diagnosticFingerprint+" fingerprintStage=imported_source_bytes actualFileContent=not_rehashed preview="+(picker!=null));
        if(selected!=null&&selected.video()&&id.equals(playingVideo)&&(prepared==null||video.requested(id))){
            cancelPendingPreviewImage();
            if(prepared!=null)prepared.run();
            return;
        }
        if(WallpaperCatalog.DAILY.equals(id)&&!store.cached(state.dailyImages.get(state.dailySource))){
            display(state.dailyFallback(),animate,prepared);return;
        }
        String key=store.imageKey(id);
        boolean previewImage=previewOnly&&selected!=null&&!selected.video()&&!WallpaperCatalog.DEFAULT.equals(id);
        if(previewImage&&(!active||pendingPreviewImage!=null&&pendingPreviewImage.version==request
                &&pendingPreviewImage.key.equals(key)&&prepared==null&&pendingPreviewImage.prepared==null))return;
        // Only the current decode can satisfy a repeat request. Do not invalidate it even briefly.
        if(!previewImage&&prepared==null&&pendingStaticImage!=null&&pendingStaticImage.version==request
                &&pendingStaticImage.entry.id.equals(id)&&pendingStaticImage.key.equals(key))return;
        pendingPreviewImage=null;
        pendingStaticImage=null;
        final int version=++request;
        if(transition!=null){transition.end();transition=null;}
        rotatingTo=rotationMillis>0?id:null;
        if(WallpaperCatalog.DEFAULT.equals(id)){
            boolean changed=!id.equals(shown);current.setImageDrawable(null);incoming.setImageDrawable(null);currentBlur=null;incomingBlur=null;ambient.setVisibility(View.VISIBLE);ambient.setColor(themeColor);shown=id;shownKey=id;wallpaperBlur.sourceChanged();invalidateDock();revealDesktop(changed&&animate);if(changed)backdropReady();stopVideo(prepared);return;
        }
        if(selected!=null&&selected.video()){
            if(id.equals(shown)&&key.equals(shownKey)&&current.getDrawable() instanceof BitmapDrawable){if(DiagnosticProbe.allow("wallpaper.cache",1000))DiagnosticProbe.observed("wallpaper.cache","request="+version+" outcome=poster_cache_hit revision="+DiagnosticLog.anonymous("cache",key));showPoster(id,((BitmapDrawable)current.getDrawable()).getBitmap(),currentBlur,key,prepared);return;}
            if(DiagnosticProbe.allow("wallpaper.cache",1000))DiagnosticProbe.observed("wallpaper.cache","request="+version+" outcome=poster_cache_miss revision="+DiagnosticLog.anonymous("cache",key)+" previousRevision="+DiagnosticLog.anonymous("cache",String.valueOf(shownKey)));
            WallpaperCatalog.Entry posterEntry=!selected.custom()||store.poster(id).isFile()?selected:state.find(state.staticBeforeVideo);
            // Keep the last valid background while the new cover is decoded.
            decoder.execute(()->{try{
                if(version!=request)return;
                Bitmap image=null,blurred=null;
                if(posterEntry!=null&&!WallpaperCatalog.DEFAULT.equals(posterEntry.id))try{image=WallpaperImages.decode(activity,store,posterEntry,960,540);}catch(IOException ignored){}
                if(version!=request)return;
                if(image!=null){android.util.DisplayMetrics screen=activity.getResources().getDisplayMetrics();blurred=prepareGlass(image,screen.widthPixels,screen.heightPixels);}
                Bitmap ready=image,blur=blurred;
                main.post(()->{if(version!=request||destroyed||UiCompat.destroyed(activity))return;showPoster(id,ready,blur,key,prepared);});
            }catch(OutOfMemoryError e){main.post(()->{if(version==request&&!destroyed)showPoster(id,null,null,key,prepared);});}});return;
        }
        boolean imageReady=id.equals(shown)&&key.equals(shownKey)&&current.getDrawable()!=null&&(!renderingGlass()||currentBlur!=null);
        if(previewImage){
            if(DiagnosticProbe.allow("wallpaper.cache",1000))DiagnosticProbe.observed("wallpaper.cache","scope=desktop_preview request="+version
                    +" outcome="+(imageReady?"image_cache_hit":"image_cache_miss")+" revision="+DiagnosticLog.anonymous("cache",key));
            if(imageReady){
                backdropReady();ambient.setVisibility(View.INVISIBLE);invalidateDock();revealDesktop(false);stopVideo(prepared);
            }else{
                pendingPreviewImage=new ImageLoad(selected,key,version,animate,prepared);
                decodePreviewImage();
            }
            return;
        }
        boolean fixedStatic=temporaryMedia==null&&!WallpaperCatalog.DAILY.equals(id)&&!state.weather&&!state.rotating&&id.equals(state.current);
        android.util.DisplayMetrics screen=activity.getResources().getDisplayMetrics();
        String preparedKey=WallpaperBackdropCache.key(store,id,screen.widthPixels,screen.heightPixels);
        if(imageReady){if(fixedStatic&&current.getDrawable() instanceof BitmapDrawable)store.prepareBackdrop(preparedKey,((BitmapDrawable)current.getDrawable()).getBitmap(),currentBlur,true);if(DiagnosticProbe.allow("wallpaper.cache",1000))DiagnosticProbe.observed("wallpaper.cache","request="+version+" outcome=image_cache_hit revision="+DiagnosticLog.anonymous("cache",key));backdropReady();ambient.setVisibility(View.INVISIBLE);invalidateDock();revealDesktop(false);stopVideo(prepared);return;}
        if(DiagnosticProbe.allow("wallpaper.cache",1000))DiagnosticProbe.observed("wallpaper.cache","request="+version+" outcome=image_cache_miss revision="+DiagnosticLog.anonymous("cache",key));
        WallpaperCatalog.Entry wallpaper=selected;if(wallpaper==null){display(WallpaperCatalog.DEFAULT,false,prepared);return;}
        WallpaperBackdropCache.Picture cached=fixedStatic?WallpaperBackdropCache.prepared(preparedKey):null;
        if(cached!=null){presentStatic(id,key,cached.image,cached.blur,cached.fullResolution,prepared);if(cached.fullResolution&&(!renderingGlass()||cached.blur!=null)){return;}}
        if(version!=request)return;
        ImageLoad load=new ImageLoad(wallpaper,key,version,animate,prepared);
        pendingStaticImage=load;
        decoder.execute(()->{
            long window=DiagnosticProbe.memoryTraceWindow();
            try{
                if(version!=request){if(DiagnosticProbe.allow("wallpaper.image_discard",1000))DiagnosticProbe.observed("wallpaper.image.discard","request="+version+" stage=before_decode reason=generation_changed");return;}
                boolean ownsBitmap=cached==null||!cached.fullResolution;
                if(ownsBitmap)traceImageDecode(window,version,"start",screen.widthPixels,screen.heightPixels,key);
                Bitmap bitmap=ownsBitmap?WallpaperImages.decode(activity,store,wallpaper,screen.widthPixels,screen.heightPixels):cached.image;
                if(ownsBitmap)traceImageDecode(window,version,"decoded",bitmap.getWidth(),bitmap.getHeight());
                if(version!=request||!key.equals(store.imageKey(id))){
                    if(ownsBitmap){bitmap.recycle();traceImageDecode(window,version,"recycled_after_decode",0,0);}
                    if(DiagnosticProbe.allow("wallpaper.image_discard",1000))DiagnosticProbe.observed("wallpaper.image.discard","request="+version+" stage=after_decode reason=source_changed");
                    return;
                }
                if(fixedStatic){
                    main.post(()->{
                        if(!canPresentImage(version,id,key))return;
                        store.prepareBackdrop(preparedKey,bitmap,null,true);
                        if(ownsBitmap)traceImageDecode(window,version,"submit",0,0);
                        presentStatic(id,key,bitmap,null,true,prepared);
                    });
                }
                Bitmap blurred=prepareGlass(bitmap,screen.widthPixels,screen.heightPixels);
                if(fixedStatic){
                    main.post(()->{
                        if(!canPresentImage(version,id,key)){
                            if(blurred!=null)blurred.recycle();
                            return;
                        }
                        store.prepareBackdrop(preparedKey,bitmap,blurred,true);
                        currentBlur=renderingGlass()?blurred:null;
                        if(currentBlur==null)ensureCurrentBlur(id);
                        wallpaperBlur.sourceChanged();
                        invalidateDock();
                        backdropReady();
                        cacheBackdrop(id,bitmap,blurred);
                    });
                    return;
                }
                main.post(()->{
                    if(!canPresentImage(version,id,key)){
                        if(ownsBitmap){bitmap.recycle();traceImageDecode(window,version,"recycled_before_submit",0,0);}
                        if(blurred!=null)blurred.recycle();
                        if(DiagnosticProbe.allow("wallpaper.image_discard",1000))DiagnosticProbe.observed("wallpaper.image.discard","request="+version+" stage=before_submit reason="+(destroyed?"destroyed":"source_or_activity_changed"));
                        return;
                    }
                    if(ownsBitmap)traceImageDecode(window,version,"submit",0,0);
                    showDecodedImage(id,key,bitmap,blurred,animate,prepared,rotationMillis);
                });
            }catch(IOException|OutOfMemoryError e){
                traceImageDecode(window,version,"failed",0,0);
                DiagnosticLog.error("wallpaper.decode.failed",e);
                main.post(()->{if(version==request&&!destroyed)imageDecodeFailed(wallpaper,e,prepared);});
            }finally{
                main.post(()->{if(pendingStaticImage==load)pendingStaticImage=null;});
            }
        });
    }
    private static final class ImageLoad {
        final WallpaperCatalog.Entry entry;
        final String key;
        final int version;
        final boolean animate;
        final Runnable prepared;
        ImageLoad(WallpaperCatalog.Entry entry,String key,int version,boolean animate,Runnable prepared){
            this.entry=entry;
            this.key=key;
            this.version=version;
            this.animate=animate;
            this.prepared=prepared;
        }
    }
    private void cancelPendingPreviewImage(){
        if(pendingPreviewImage==null)return;
        pendingPreviewImage=null;
        ++request;
    }
    private void decodePreviewImage(){
        ImageLoad load=pendingPreviewImage;
        if(previewImageDecoding||load==null||!active||destroyed)return;
        previewImageDecoding=true;
        decoder.execute(()->{
            long window=DiagnosticProbe.memoryTraceWindow();
            Bitmap image=null,blur=null;
            Throwable failure=null;
            try{
                if(load.version==request){
                    traceImageDecode(window,load.version,"start",HomePreviewView.SCENE_WIDTH,HomePreviewView.SCENE_HEIGHT,load.key);
                    image=WallpaperImages.decode(activity,store,load.entry,HomePreviewView.SCENE_WIDTH,HomePreviewView.SCENE_HEIGHT);
                    DiagnosticLog.info("wallpaper.preview_decode","request="+load.version+" width="+image.getWidth()+" height="+image.getHeight());
                    traceImageDecode(window,load.version,"decoded",image.getWidth(),image.getHeight());
                    if(load.version==request)blur=prepareGlass(image,HomePreviewView.SCENE_WIDTH,HomePreviewView.SCENE_HEIGHT);
                }
            }catch(IOException|RuntimeException|OutOfMemoryError error){failure=error;}
            if(failure!=null)traceImageDecode(window,load.version,"failed",0,0);
            if(failure!=null||load.version!=request){
                boolean decoded=image!=null;
                recyclePreviewImage(image,blur);
                if(decoded)traceImageDecode(window,load.version,"recycled_after_decode",0,0);
                image=blur=null;
            }
            Bitmap ready=image,filtered=blur;
            Throwable error=failure;
            // Destruction clears the controller Handler. Deliver through the Activity so stale bitmaps can still be recycled.
            activity.runOnUiThread(()->finishPreviewImage(load,ready,filtered,error,window));
        });
    }
    private void finishPreviewImage(ImageLoad load,Bitmap image,Bitmap blur,Throwable error,long window){
        previewImageDecoding=false;
        boolean latest=pendingPreviewImage==load;
        if(latest)pendingPreviewImage=null;
        if(!latest||!active||!canPresentImage(load.version,load.entry.id,load.key)){
            recyclePreviewImage(image,blur);
            if(image!=null)traceImageDecode(window,load.version,"recycled_before_submit",0,0);
        }else if(error!=null){
            DiagnosticLog.error("wallpaper.decode.failed",error);
            imageDecodeFailed(load.entry,error,load.prepared);
        }else if(image!=null){
            traceImageDecode(window,load.version,"submit",0,0);
            showDecodedImage(load.entry.id,load.key,image,blur,load.animate,load.prepared,0);
        }
        decodePreviewImage();
    }
    private void traceImageDecode(long window,int version,String stage,int width,int height){
        traceImageDecode(window,version,stage,width,height,null);
    }
    private void traceImageDecode(long window,int version,String stage,int width,int height,String key){
        if(window<0||DiagnosticProbe.memoryTraceWindow()!=window)return;
        DiagnosticLog.info("wallpaper.static_decode","window="+window+" scope="+(previewOnly?"desktop_preview":"home")
            +" controller="+Integer.toHexString(System.identityHashCode(this))+" request="+version+" stage="+stage
            +(width>0?" width="+width+" height="+height:"")+(key==null?"":" revision="+DiagnosticLog.anonymous("cache",key)));
    }
    private static void recyclePreviewImage(Bitmap image,Bitmap blur){
        if(image!=null)image.recycle();
        if(blur!=null)blur.recycle();
    }
    private void showDecodedImage(String id,String key,Bitmap image,Bitmap blur,boolean animate,Runnable prepared,int rotationMillis){
        boolean dissolve=rotationMillis>0&&hasBackdropBitmap(current);
        int duration=dissolve?rotationMillis:fadeDuration(900);
        if(!dissolve)wallpaperBlur.sourceChanged();
        ambient.setVisibility(View.INVISIBLE);
        if(!animate||shown==null||WallpaperCatalog.DEFAULT.equals(shown)||duration==0){
            rotatingTo=null;
            current.setImageBitmap(image);currentBlur=renderingGlass()?blur:null;incomingBlur=null;shown=id;shownKey=key;
            if(currentBlur==null)ensureCurrentBlur(id);
            invalidateDock();revealDesktop(animate);backdropReady();
        }else{
            incoming.setImageBitmap(image);incomingBlur=renderingGlass()?blur:null;incoming.setAlpha(0f);
            transition=ValueAnimator.ofFloat(0,1);transition.setDuration(duration);
            if(dissolve){
                transition.setInterpolator(WallpaperRotation::dissolveProgress);
                wallpaperBlur.beginDissolve(incoming);
                updateGpuBackground();
            }
            lastDissolveGlassAt=0;
            // Keep the outgoing image opaque so the background never shows through.
            transition.addUpdateListener(a->{
                if(a!=transition)return;
                float fraction=(float)a.getAnimatedValue();
                incoming.setAlpha(fraction);
                if(dissolve){
                    wallpaperBlur.dissolve(fraction);
                    if(gpu!=null&&(gpuRequested||fraction==1f))gpu.dissolve(fraction);
                }
                if(fraction<1f){
                    if(!dissolve)invalidateDock();
                    else if(dockInvalidation!=null){
                        long now=SystemClock.uptimeMillis();
                        if(shouldNotifyDissolveGlass(now,lastDissolveGlassAt)){
                            lastDissolveGlassAt=now;
                            notifyGlassViews();
                            if(liquidDesktop())notifyDynamicBackdrop();
                        }
                    }
                    return;
                }
                transition=null;rotatingTo=null;
                current.setImageBitmap(image);currentBlur=renderingGlass()?blur:null;
                incomingBlur=null;incoming.setImageDrawable(null);incoming.setAlpha(0f);
                shown=id;shownKey=key;invalidateDock();backdropReady();
                if(currentBlur==null)ensureCurrentBlur(id);
            });
            transition.start();
        }
        cacheBackdrop(id,image,blur);
        stopVideo(prepared);
    }
    private void imageDecodeFailed(WallpaperCatalog.Entry wallpaper,Throwable error,Runnable prepared){
        String id=wallpaper.id;
        if(previewOnly)previewFailed(tr("无法读取这张壁纸","Unable to read this wallpaper"));
        if(temporaryRotation!=null&&id.equals(temporaryMedia)){temporaryRotation.finished(id,true);return;}
        if(temporaryMedia!=null){display(WallpaperCatalog.DEFAULT,false,prepared);return;}
        WallpaperCatalog state=store.snapshot();
        if(!previewOnly&&picker==null&&state.subset()&&id.equals(state.current)){
            failedMedia.add(id);
            try{
                store.failedMedia(id,failedMedia);
                present(store.currentId(),prepared);schedule();
                return;
            }catch(IOException ignored){}
        }
        if(WallpaperCatalog.DAILY.equals(id)){
            daily.cacheUnreadable();
            if(prepared!=null||current.getDrawable()==null)display(store.snapshot().dailyFallback(),false,prepared);
            return;
        }
        notice(tr("无法读取这张壁纸","Unable to read this wallpaper"));
        boolean missingCustom=wallpaper.custom()&&!(error instanceof OutOfMemoryError)&&!store.file(id).isFile();
        if(!previewOnly&&missingCustom&&id.equals(store.snapshot().current))try{store.select(WallpaperCatalog.DEFAULT);}catch(IOException ignored){}
        if(!missingCustom&&id.equals(shown)&&current.getDrawable()!=null){stopVideo(prepared);return;}
        display(WallpaperCatalog.DEFAULT,false,prepared);
    }
    private boolean canPresentImage(int version,String id,String key){
        return version==request&&!destroyed&&!UiCompat.destroyed(activity)&&key.equals(store.imageKey(id));
    }
    private void presentStatic(String id,String key,Bitmap image,Bitmap blur,boolean fullResolution,Runnable prepared){
        wallpaperBlur.sourceChanged();ambient.setVisibility(View.INVISIBLE);
        current.setImageBitmap(image);current.setAlpha(1f);currentBlur=renderingGlass()?blur:null;incomingBlur=null;incoming.setImageDrawable(null);incoming.setAlpha(0f);
        shown=id;shownKey=fullResolution?key:null;invalidateDock();revealDesktop(false);backdropReady();stopVideo(prepared);
    }
    private void showPoster(String id,Bitmap image,Bitmap blur,String key,Runnable prepared){
        // Keep the old video moving during poster decode. Freeze only as we replace the source.
        if(prepared!=null&&id.equals(playingVideo))holdVideoFrame();
        boolean changed=currentBlur!=blur||!id.equals(shown)||!key.equals(shownKey);
        if(image!=null){current.setImageBitmap(image);currentBlur=renderingGlass()?blur:null;ambient.setVisibility(View.INVISIBLE);}
        else if(current.getDrawable()==null&&!hasVideoTransition()){ambient.setVisibility(View.VISIBLE);ambient.setColor(themeColor);}
        incoming.setImageDrawable(null);incoming.setAlpha(0f);incomingBlur=null;shown=id;shownKey=key;
        if(image!=null&&currentBlur==null)ensureCurrentBlur(id);
        if(!hasVideoTransition())wallpaperBlur.sourceChanged();
        invalidateDock();
        revealDesktop(false);if(changed)backdropReady();
        cacheBackdrop(id,image,blur);if(prepared!=null)prepared.run();else stopVideo();
    }
    private void withCover(Runnable action){withCover(action,true);}
    private void withCover(Runnable action,boolean awaitFrame){
        cancelCover();cancelVideoFade();current.setAlpha(1f);
        if(current.getDrawable()==null&&!hasVideoTransition()&&ambient.getVisibility()!=View.VISIBLE){ambient.setVisibility(View.VISIBLE);ambient.setColor(themeColor);}
        // A native Surface is independent of the cover. Submit the opaque cover before changing it.
        // Covered/paused windows may not draw; they must never hold up navigation or decoder release.
        boolean previewVisible=picker!=null&&picker.isShowing();
        if(!awaitFrame||!active||!video.displayReady()||!root.isShown()||(!root.hasWindowFocus()&&!previewVisible)||root.getWindowVisibility()!=View.VISIBLE){action.run();return;}
        final int version=videoRequest;
        pendingCover=()->{cancelCover();if(version==videoRequest&&!destroyed)action.run();};
        DiagnosticLog.info("wallpaper.video.cover","transition="+version+" phase=awaiting_frame alpha=1");
        Runnable pending=pendingCover;coverTree=root.getViewTreeObserver();
        if(Build.VERSION.SDK_INT>=29&&root.isHardwareAccelerated()){
            coverCommit=()->main.post(()->{if(pendingCover==pending){DiagnosticLog.info("wallpaper.video.cover","transition="+version+" phase=frame_submitted evidence=frame_commit_callback");pending.run();}});
            coverTree.registerFrameCommitCallback(coverCommit);
        }else{
            coverDraw=UiCompat.onDraw(root,()->androidx.core.view.ViewCompat.postOnAnimation(root,()->{if(pendingCover==pending){DiagnosticLog.info("wallpaper.video.cover","transition="+version+" phase=draw_callback evidence=draw_then_animation_not_presentation");pending.run();}}));
        }
        root.invalidate();
    }
    private void cancelCover(){
        pendingCover=null;
        if(coverTree!=null&&coverTree.isAlive()){
            if(coverDraw!=null)coverDraw.run();
            if(Build.VERSION.SDK_INT>=29&&coverCommit!=null)coverTree.unregisterFrameCommitCallback(coverCommit);
        }
        coverTree=null;coverDraw=null;coverCommit=null;
    }
    private void recordVideoState(String phase){
        if(!video.visible())return;
        video.diagnosticState(phase);
        DiagnosticLog.info("wallpaper.video.layers","transition="+videoRequest+" outputGeneration="+video.outputGeneration()+" phase="+phase
            +" active="+active+" temporary="+(temporaryMedia!=null)+" picker="+(picker!=null)+" coverPending="+(pendingCover!=null)
            +" coverVisible="+(current.getVisibility()==View.VISIBLE)+" coverAlpha="+current.getAlpha()+" poster="+(current.getDrawable()!=null)
            +" incomingAlpha="+incoming.getAlpha()+" ambientVisible="+(ambient.getVisibility()==View.VISIBLE)+" pickerShadeVisible="+(pickerShade.getVisibility()==View.VISIBLE)
            +" "+wallpaperBlur.diagnostics()+" "+appearance.diagnostics()+" evidence=layer_state_not_presentation");
    }
    void windowFocusChanged(boolean focused){
        if(!focused&&pendingCover!=null&&(picker==null||!picker.isShowing())){DiagnosticLog.info("wallpaper.video.cover","transition="+videoRequest+" phase=window_obscured evidence=state_only");pendingCover.run();}
        if(focused&&active&&restoreDesktopPending){restoreDesktopPending=false;restoreSelected();}
        if(focused&&pendingVideoStart!=null){Runnable start=pendingVideoStart;pendingVideoStart=null;start.run();}
        if(focused&&active&&video.ready()&&videoFade==null&&(current.getAlpha()>0f||hasVideoTransition()))revealVideo(videoRequest);
        if(focused&&liveBackdropVisible()){backdropRetries=0;requestBackdrop();if(dockInvalidation!=null)notifyGlassViews();}
        recordVideoState(focused?"focus_gain":"focus_loss");
    }
    private boolean hasVideoTransition(){return videoTransition.getVisibility()==View.VISIBLE;}
    private void holdVideoFrame(){
        cancelVideoFade();
        if(!video.visible()||!video.ready()||current.getAlpha()>=1f)return;
        Bitmap frame=video.captureCurrentFrame(960,540);
        if(hasVideoTransition()){
            // A short clip can finish mid-dissolve. Continue from the visible mix.
            if(frame!=null){
                try{
                    Bitmap mix=WallpaperBlur.snapshot(960,540,frame,videoTransition);
                    frame.recycle();
                    frame=mix;
                }catch(RuntimeException|OutOfMemoryError unavailable){/* Keep the latest frame. */}
            }else{videoTransition.setAlpha(1f);return;}
        }
        if(frame==null&&!hasBackdropBitmap(current))return;
        Bitmap old=ownedVideoFrame;
        ownedVideoFrame=frame;
        // The previous poster is shared with the cache. Only captured frames belong to us.
        videoTransition.setImageBitmap(frame!=null?frame:((BitmapDrawable)current.getDrawable()).getBitmap());
        videoTransition.setAlpha(1f);
        videoTransition.setVisibility(View.VISIBLE);
        if(old!=null)old.recycle();
    }
    private void clearVideoTransition(){
        videoTransition.setVisibility(View.GONE);
        videoTransition.setImageDrawable(null);
        videoTransition.setAlpha(0f);
        if(ownedVideoFrame!=null){ownedVideoFrame.recycle();ownedVideoFrame=null;}
    }
    private void cancelVideoFade(){if(videoFade!=null){videoFade.cancel();videoFade.removeAllUpdateListeners();videoFade=null;}}
    private void revealVideo(int version){
        if(version!=videoRequest||!video.ready()||!active||destroyed||!root.isShown()||(!root.hasWindowFocus()&&(picker==null||!picker.isShowing())))return;
        DiagnosticLog.info("wallpaper.video.cover","transition="+version+" phase=reveal_requested evidence=ready_callbacks_only");
        cancelVideoFade();
        boolean useTransition=hasVideoTransition();
        boolean dissolve=useTransition&&!previewOnly&&picker==null;
        int duration=dissolve?VIDEO_DISSOLVE_MS:fadeDuration(200);
        // The new texture stays opaque. Only fade the outgoing frame above it.
        View cover=useTransition?videoTransition:current;
        if(useTransition)current.setAlpha(0f);
        if(duration==0){
            if(pendingCover!=null)return;
            if(useTransition)clearVideoTransition();else current.setAlpha(0f);
            wallpaperBlur.invalidate();invalidateDock();recordVideoState("reveal_complete");return;
        }
        videoFade=ValueAnimator.ofFloat(cover.getAlpha(),0f);
        videoFade.setDuration(duration);
        if(dissolve)videoFade.setInterpolator(WallpaperRotation::dissolveProgress);
        videoFade.addUpdateListener(a->{
            if(a!=videoFade||version!=videoRequest||!active||destroyed)return;
            float alpha=(float)a.getAnimatedValue();
            cover.setAlpha(alpha);
            if(useTransition)wallpaperBlur.invalidate();
            if(alpha==0f){
                videoFade=null;
                if(useTransition)clearVideoTransition();
                wallpaperBlur.invalidate();backdropRetries=0;requestBackdrop();invalidateDock();recordVideoState("reveal_complete");
            }
        });
        videoFade.start();
    }
    void beforeLeave(Runnable launch){
        if(destroyed||leaving)return;
        wallpaperBlur.suspended(true);
        Runnable next=()->{try{launch.run();}finally{wallpaperBlur.interaction();wallpaperBlur.suspended(false);}};
        if(!video.visible()){next.run();return;}
        leaving=true;++request;
        // The existing poster/cache is already drawable. Navigation never waits for PixelCopy.
        finishLeave(next);
    }
    private void finishLeave(Runnable launch){leaving=false;if(active&&!destroyed)launch.run();}
    private void leaveStaticWeather(){
        boolean shownStatic=staticWeather.showing();
        if(shownStatic)shownKey=null;
        staticWeather.stop();staticWeatherBackdrop=null;staticBackdropKey="";
        staticHeaderLuminance=-1f;
        if(shownStatic){updateDesktopEffects();backdropReady();}
    }
    private void restoreSelected(){
        if(refreshStaticWeather()&&active)return;
        leaveStaticWeather();
        String id=selectedId();WallpaperCatalog.Entry selected=store.entry(id);
        if(selected!=null&&selected.video()&&!id.equals(failedVideo))startVideo(id,false);else display(id,false);
    }
    private void schedule(){
        main.removeCallbacks(rotate);
        scheduledRotationVersion=store.manualVersion();
        WallpaperCatalog state=store.snapshot();
        if(!active||previewOnly||temporaryMedia!=null||!state.rotating||picker!=null)return;
        if(state.dynamic()&&(!state.current.equals(playingVideo)||!video.ready()))return;
        if(state.playToEnd())return;
        main.postDelayed(rotate,state.rotationSeconds*1000L);
    }
    private void refreshManualSelection(){long revision=store.manualVersion();if(revision!=manualVersion){manualVersion=revision;failedMedia.clear();failedVideo="";}}
    void settingsChanged(){
        if(destroyed)return;
        refreshManualSelection();updateGpuBackground();updateVideoVolume();
        if(temporaryMedia!=null)return;
        if(active){restoreSelected();if(picker!=null)details();daily.resume();schedule();}else display(selectedId(),false);
    }
    void resume(){
        refreshManualSelection();
        // Transient playback failures are not permanent defects of the selected video.
        // Retry on the next foreground session, without looping while HOME stays active.
        if(!active&&!failedVideo.isEmpty()&&!persistentVideoFailure(videoFailure)){
            DiagnosticLog.info("wallpaper.video.recover","wallpaper="+VideoDiagnostics.wallpaper(failedVideo)+" reason="+videoFailure.name().toLowerCase(Locale.ROOT)+"_on_resume");failedVideo="";failedMedia.clear();
        }
        staticPackKey=ComponentRepository.get(activity).readyKey(WEATHER_STATIC);
        if(!active&&!desktopRevealed&&!previewOnly)fadePending=true;active=true;wallpaperBlur.suspended(false);wallpaperBlur.interaction();wallpaperBlur.active(true);updateDesktopEffects();boolean retainStatic=canRetainStaticOnResume();restoreDesktopPending=false;updateVideoVolume();leaving=false;video.setPaused(false);
        if(retainStatic){
            ensureCurrentBlur(shown);
            if(DiagnosticProbe.allow("wallpaper.resume_retained",2000))DiagnosticProbe.observed("wallpaper.resume_retained","kind=fixed_static evidence=retained_drawable_not_panel");
        }else restoreSelected();
        main.removeCallbacks(weatherTick);weatherTick.run();if(video.ready()&&videoFade==null&&(current.getAlpha()>0f||hasVideoTransition()))revealVideo(videoRequest);if(liveBackdropVisible()){backdropRetries=0;requestBackdrop();if(dockInvalidation!=null&&(liveBackdrop==null||!liveBackdropKey.equals(backdropKey())))notifyGlassViews();}daily.resume();schedule();recordVideoState("resume");
    }
    private boolean canRetainStaticOnResume(){
        if(previewOnly||fadePending||!desktopRevealed||restoreDesktopPending||temporaryMedia!=null||picker!=null
                ||transition!=null||gpuShowing||gpuRequested||!playingVideo.isEmpty()||current.getAlpha()<1f
                ||!(current.getDrawable() instanceof BitmapDrawable))return false;
        WallpaperCatalog state=store.snapshot();
        if(state.weather||state.rotating||WallpaperCatalog.DAILY.equals(state.current)||!state.current.equals(shown))return false;
        WallpaperCatalog.Entry entry=state.find(state.current);
        return entry!=null&&!entry.video()&&store.imageKey(state.current).equals(shownKey);
    }
    void environmentChanged(){daily.environmentChanged();}
    boolean pickerShowing(){return picker!=null;}
    void showTemporaryBlank(Runnable prepared){
        leaveStaticWeather();temporaryWeather=false;temporaryDayNight=true;temporaryMedia=TEMPORARY_OPAQUE;temporaryVolume=0;
        updateDesktopEffects();main.removeCallbacks(rotate);daily.pause();video.setVolume(0);
        if(video.visible())stopVideo(prepared);
        else if(prepared!=null)prepared.run();
    }
    void showTemporary(String id,Runnable prepared){showTemporary(id,false,true,prepared);}
    void showTemporary(String id,boolean weather,boolean dayNight,Runnable prepared){showTemporary(id,weather,dayNight,0,prepared);}

    void showTemporary(String id,boolean weather,boolean dayNight,int volume,Runnable prepared){
        temporaryWeather=weather;temporaryDayNight=dayNight;temporaryMedia=id;temporaryVolume=volume;updateDesktopEffects();main.removeCallbacks(rotate);if(WallpaperCatalog.DAILY.equals(store.currentId()))daily.resume();else daily.pause();video.setVolume(0);
        present(id,()->{updateVideoVolume();if(prepared!=null)prepared.run();});
    }
    void restoreDesktop(Runnable prepared){
        setScreensaverDrift(false);cancelTemporary();restoreDesktopPending=false;fadePending=false;
        if(weatherSelected()&&weatherStill!=null)showWeatherCover();
        present(store.snapshot().current,()->{updateVideoVolume();if(prepared!=null)prepared.run();daily.resume();schedule();});
    }
    void setScreensaverDrift(boolean enable){
        if(!enable||previewOnly||SettingsFocusMotion.reduced()||video.visible()||gpuShowing||staticWeather.showing()){
            if(screensaverDrift!=null){screensaverDrift.cancel();screensaverDrift=null;}
            current.setScaleX(1f);current.setScaleY(1f);
            return;
        }
        if(screensaverDrift!=null&&screensaverDrift.isRunning())return;
        if(current.getWidth()>0){current.setPivotX(current.getWidth()/2f);current.setPivotY(current.getHeight()/2f);}
        screensaverDrift=ValueAnimator.ofFloat(1f,1.06f);
        screensaverDrift.setDuration(28000);
        screensaverDrift.setRepeatCount(ValueAnimator.INFINITE);
        screensaverDrift.setRepeatMode(ValueAnimator.REVERSE);
        screensaverDrift.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        screensaverDrift.addUpdateListener(a->{
            float s=(float)a.getAnimatedValue();
            if(current.getWidth()>0){current.setPivotX(current.getWidth()/2f);current.setPivotY(current.getHeight()/2f);}
            current.setScaleX(s);current.setScaleY(s);
        });
        screensaverDrift.start();
    }
    void temporaryVolume(int volume){temporaryVolume=volume;updateVideoVolume();}
    void cancelTemporary(){temporaryRotation=null;setScreensaverDrift(false);restoreDesktopPending|=temporaryMedia!=null;temporaryMedia=null;temporaryWeather=false;temporaryVolume=0;updateDesktopEffects();video.setVolume(0);}
    private void present(String id,Runnable prepared){
        if(refreshStaticWeather()&&active){if(prepared!=null)prepared.run();return;}
        leaveStaticWeather();
        WallpaperCatalog.Entry entry=store.snapshot().find(id);
        if(entry!=null&&entry.video())startVideo(id,false,prepared);else display(id,false,prepared);
    }
    private void dailyChanged(){
        if(temporaryMedia!=null)return;
        if(picker!=null){
            if(daily.busy()){details();return;}
            boolean cardFocused=false;for(View card:cards.values())if(card.hasFocus())cardFocused=true;
            refreshCards(preview,cardFocused);
        }else if(active)display(selectedId(),true);
    }
    void setOverlayPaused(boolean paused){
        if(destroyed)return;
        video.setOverlayPaused(paused);
    }
    void prepareExternalLaunch(){
        if(destroyed)return;
        stopVideo();
    }
    synchronized void releaseEntry(){entry=null;}
    void trimMemory(int level){
        if(destroyed)return;
        if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN||level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW){
            thumbnails.evictAll();
            releaseDesktopGlass();
            if(phoneWeatherStill!=null){phoneWeatherStill.recycle();phoneWeatherStill=null;phoneWeatherKey="";}
            if(transition==null&&incoming.getDrawable()==null)incomingBlur=null;
            WallpaperBackdropCache.clearAll();
        }
        if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN&&!active){
            ++request;
            if(transition!=null){transition.cancel();transition.removeAllUpdateListeners();transition=null;}
            current.setImageDrawable(null);incoming.setImageDrawable(null);clearVideoTransition();
            weatherCover.setImageDrawable(null);weatherCover.setVisibility(View.GONE);weatherStill=null;weatherStillKey="";
            currentBlur=null;incomingBlur=null;liveBackdrop=null;liveBackdropKey="";liquidVideoFrame=null;restoredCover=null;
            shown=null;shownKey=null;
            releaseEntry();
        }
    }
    // HOME can pause a still-visible Activity; hidden() stops playback when it actually leaves.
    void pause(){if(glassSurface!=null)glassSurface.suspend();setScreensaverDrift(false);video.setSound(false);video.setPaused(true);cancelPreview();recordVideoState("before_pause");active=false;pendingPreviewImage=null;pendingStaticImage=null;if(pendingFocusVideo!=null){main.removeCallbacks(pendingFocusVideo);pendingFocusVideo=null;}main.removeCallbacks(captureBackdrop);backdropQueued=false;if(gpu!=null)gpu.active(false);main.removeCallbacks(weatherTick);staticWeather.pause();fadePending=false;wallpaperBlur.active(false);appearance.finish();leaving=false;++request;cancelCover();pendingVideoStart=null;cancelVideoFade();clearVideoTransition();daily.pause();cancelCardPress();main.removeCallbacks(rotate);uploads.close();if(confirmation!=null)confirmation.dismiss();if(picker!=null)picker.dismiss();if(transition!=null)transition.end();}
    void hidden(){if(gpuShowing&&"weather".equals(gpuKind))showWeatherCover();hideGpu();stopVideo();}
    void destroy(){staticWeather.close();setScreensaverDrift(false);home.quiet.components.ComponentRepository.get(activity).remove(componentsChanged);glassStyle.forget(this);releaseDesktopGlass();cancelPreview();destroyed=true;pendingPreviewImage=null;pendingStaticImage=null;if(pendingFocusVideo!=null){main.removeCallbacks(pendingFocusVideo);pendingFocusVideo=null;}if(gpu!=null)gpu.destroy();appearance.finish();wallpaperBlur.destroy();finishStartupCover();++request;pendingVideoStart=null;cancelCover();cancelVideoFade();clearVideoTransition();video.destroy();restoredCover=null;daily.destroy();uploads.destroy();decoder.shutdownNow();thumbnailDecoder.shutdownNow();glassWorker.shutdownNow();main.removeCallbacksAndMessages(null);if(transition!=null){transition.cancel();transition.removeAllUpdateListeners();}current.setImageDrawable(null);incoming.setImageDrawable(null);weatherCover.setImageDrawable(null);weatherStill=null;if(phoneWeatherStill!=null){phoneWeatherStill.recycle();phoneWeatherStill=null;}currentBlur=null;incomingBlur=null;dockInvalidation=null;backdropInvalidation=null;posterSaved=null;liveBackdrop=null;thumbnails.evictAll();}

    synchronized Bitmap entryBanner(){
        if(entry==null)entry=HomeEntryArtwork.render(activity,tr("更换壁纸","Wallpaper Settings"),HomeAppCatalog.WALLPAPER);
        return entry;
    }
    private TextView label(String value,int size){return ui.text(value,size);}
    private GradientDrawable border(boolean focus,boolean primary){
        GradientDrawable border=ui.surface(primary?0xe6ffffff:0xe6000000,0,focus?Color.WHITE:0x30ffffff,CARD_STROKE);
        // GradientDrawable insets its stroke path by half the stroke width.
        border.setCornerRadius(px(CARD_RADIUS)-px(CARD_STROKE)/2f);return border;
    }
    private TextView button(String value,boolean primary,Runnable action){return ui.button(value,primary,action);}
    private void gap(LinearLayout parent,int n){parent.addView(new View(activity),new LinearLayout.LayoutParams(px(n),1));}
    private Drawable toggleDrawable(boolean checked){
        Drawable drawable=new Drawable(){
            private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(Canvas canvas){Rect b=getBounds();float radius=b.height()/2f;paint.setColor(checked?UiPalette.SWITCH_ON:0x26ffffff);canvas.drawRoundRect(new RectF(b),radius,radius,paint);paint.setColor(Color.WHITE);float inset=px(2);canvas.drawCircle(checked?b.right-radius:b.left+radius,b.centerY(),radius-inset,paint);}
            @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
            @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}
            @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        };drawable.setBounds(0,0,px(28),px(16));return drawable;
    }
    private LinearLayout row(){LinearLayout view=new LinearLayout(activity);view.setOrientation(LinearLayout.HORIZONTAL);view.setGravity(Gravity.CENTER_VERTICAL);return view;}
    private void runSaved(IoAction action){try{action.run();}catch(IOException e){DiagnosticLog.error("wallpaper.operation.failed",e);notice(tr("操作失败，请检查电视存储后重试","Operation failed. Check TV storage and retry."));}}
    private interface IoAction {void run()throws IOException;}
    private String rotationLabel(int seconds){return seconds==0?tr("关闭","Off"):WallpaperRotation.label(seconds,chinese);}
    private void showRotationMenu(){
        if(picker==null||rotationMenu!=null)return;
        WallpaperCatalog state=store.snapshot();List<WallpaperCatalog.Entry> pool=dynamicTab?state.videos():state.pictures();
        if(pool.size()<2){notice(OperationFeedback.Kind.INFO,tr(dynamicTab?"至少需要两个视频才能轮播":"至少需要两张图片才能轮播",dynamicTab?"Add at least two videos for rotation":"Add at least two photos for rotation"));return;}
        boolean rotating=state.rotating&&state.dynamic()==dynamicTab;
        LinearLayout menu=new KeyFeedback.Menu(activity);menu.setOrientation(LinearLayout.VERTICAL);menu.setPadding(px(6),px(6),px(6),px(6));
        SettingsSheetBackdrop backdrop=new SettingsSheetBackdrop(menu,unit,(canvas,paint)->{
            drawDockBackground(canvas,paint);
            if(content!=null)content.draw(canvas);
        },decoder).cornerRadius(14);
        menu.setBackgroundDrawable(backdrop);
        backdrop.followWindowFocus();
        KeyFeedback.Popup popup=new KeyFeedback.Popup(activity,menu,Math.max(auto.getWidth(),px(245)),-2);rotationMenu=popup;
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));popup.setOutsideTouchable(true);
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED);
        popup.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        TextView off=button(rotationLabel(0),false,()->{popup.closeQuietly();setRotation(0);});
        rotationOff=off;
        off.setBackgroundDrawable(ControlStyle.listRow(unit,10));
        off.setNextFocusUpId(off.getId());menu.addView(off,new LinearLayout.LayoutParams(-1,px(38)));
        int seconds=dynamicTab?state.videoRotationSeconds:state.imageRotationSeconds;
        rotationEditor=new WallpaperIntervalEditor(activity,unit,chinese,seconds,value->{
            popup.closeQuietly();setRotation(value);
        },()->{});
        refreshRotationMenu(seconds,rotating);
        menu.addView(rotationEditor,new LinearLayout.LayoutParams(-1,-2));
        popup.setOnDismissListener(()->{
            if(rotationMenu==popup){rotationMenu=null;rotationEditor=null;rotationOff=null;}
            auto.post(()->{if(picker!=null&&auto.isShown())auto.requestFocusFromTouch();});
        });
        popup.showAsDropDown(auto,0,px(5));off.requestFocusFromTouch();
    }
    private void refreshRotationMenu(int seconds,boolean rotating){
        if(rotationEditor==null)return;
        rotationOff.setSelected(!rotating);
        rotationOff.setText(SettingsSelectionMark.label(rotationLabel(0),!rotating,unit));
        rotationEditor.refresh(seconds,rotating);
    }
    private void setRotation(int seconds){
        WallpaperCatalog state=store.snapshot();
        if(seconds==0){rotationCommit=0;rotationVideoVersion=-1L;commitPending=false;if(state.rotating&&state.dynamic()==dynamicTab)runSaved(()->{store.rotation(dynamicTab,0,preview);updateVideoVolume();details();});return;}
        List<WallpaperCatalog.Entry> pool=dynamicTab?state.videos():state.pictures();if(pool.size()<2)return;
        WallpaperCatalog.Entry entry=state.find(preview);String first=entry!=null&&entry.custom()&&entry.video()==dynamicTab?preview:pool.get(0).id;
        if(dynamicTab)startVideo(first,true,seconds);
        else runSaved(()->{daily.cancel();store.rotation(false,seconds,first);preview=first;display(first,true);refreshCards(first,false);});
    }

    private ScreensaverSettings saverSettings(){
        try{return screensavers.snapshot(store.snapshot());}
        catch(IOException e){DiagnosticLog.error("screensaver.load.failed",e);return null;}
    }
    private void saveSaver(ScreensaverSettings next,boolean marks){
        if(next==null)return;
        try{screensavers.save(next);if(marks)refreshCards(preview,false);else updateSaverToolbar();}
        catch(IOException e){updateSaverToolbar();notice(tr("屏保设置保存失败，请检查存储空间","Unable to save screensaver settings. Check storage."));}
    }
    private void applySaver(){
        ScreensaverSettings state=saverSettings();String id=preview;if(state==null||id==null||store.snapshot().builtinHidden(id,true))return;int version=++saverApplyVersion;
        if(WallpaperCatalog.DAILY.equals(id)&&!store.cached(store.snapshot().dailyImages.get(store.snapshot().dailySource))){
            daily.prepare((success,message)->{if(version!=saverApplyVersion||picker==null)return;if(success){ScreensaverSettings latest=saverSettings();if(latest!=null)saveSaver(latest.media(id),true);}else notice(message);});
        }else saveSaver(state.media(id),true);
    }
    private List<TextView> saverControls(){
        List<TextView> result=new ArrayList<>();result.add(applySaver);result.addAll(saverWaits.values());result.add(saverTime);result.add(saverWeather);return result;
    }
    private void addScreensaverToolbar(LinearLayout parent){
        LinearLayout bar=row();bar.setPadding(px(14),px(4),px(14),px(4));bar.setBackgroundDrawable(ui.capsule());
        applySaver=ui.compactButton(tr("设为屏保","Set saver"),this::applySaver);bar.addView(applySaver,new LinearLayout.LayoutParams(px(chinese?88:95),px(27)));gap(bar,16);
        TextView wait=label(tr("自动进入","Idle"),11);wait.setTextColor(WallpaperUi.MUTED);wait.setSingleLine(true);bar.addView(wait);gap(bar,8);
        LinearLayout choices=row();choices.setPadding(px(2),px(2),px(2),px(2));choices.setBackgroundDrawable(ui.surface(0x66000000,100,Color.TRANSPARENT,0));saverWaits.clear();
        for(int seconds:ScreensaverSettings.IDLE_SECONDS){
            String duration=ScreensaverSettings.idleLabel(seconds,chinese);
            TextView option=ui.compactButton(duration,()->{ScreensaverSettings state=saverSettings();if(state!=null)saveSaver(state.waitSeconds(seconds),false);});
            option.setContentDescription(seconds==0?tr("关闭自动进入屏保","Disable automatic screensaver"):tr(duration+"后进入屏保","Screensaver after "+duration));
            ControlStyle.choice(option,unit,100,Color.TRANSPARENT,0);saverWaits.put(seconds,option);choices.addView(option,new LinearLayout.LayoutParams(px(68),px(23)));
        }
        bar.addView(choices);gap(bar,16);
        saverTime=ui.compactButton(tr("时间","Time"),()->{ScreensaverSettings state=saverSettings();if(state!=null)saveSaver(state.time(!state.showTime),false);});
        saverWeather=ui.compactButton(tr("天气","Weather"),()->{ScreensaverSettings state=saverSettings();if(state!=null)saveSaver(state.weather(!state.showWeather),false);});
        for(TextView toggle:new TextView[]{saverTime,saverWeather}){toggle.setPadding(px(9.6f),0,px(9.6f),0);toggle.setBackgroundDrawable(ControlStyle.action(unit,100,Color.TRANSPARENT,0));bar.addView(toggle,new LinearLayout.LayoutParams(-2,px(27)));if(toggle==saverTime)gap(bar,12);}
        List<TextView> controls=saverControls();for(int n=0;n<controls.size();n++){TextView control=controls.get(n);control.setNextFocusLeftId(controls.get(Math.max(0,n-1)).getId());control.setNextFocusRightId(controls.get(Math.min(controls.size()-1,n+1)).getId());control.setNextFocusDownId(control.getId());}
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.gravity=Gravity.CENTER_HORIZONTAL;bp.topMargin=px(16);parent.addView(bar,bp);
    }
    private void updateSaverToolbar(){
        if(applySaver==null)return;ScreensaverSettings state=saverSettings();boolean enabled=state!=null;
        for(TextView control:saverControls())control.setEnabled(enabled);
        boolean selected=enabled&&state.mediaId.equals(preview);applySaver.setText(selected?tr("当前屏保","Current saver"):tr("设为屏保","Set saver"));applySaver.setEnabled(enabled&&preview!=null&&!selected);
        for(Map.Entry<Integer,TextView> option:saverWaits.entrySet()){boolean chosen=enabled&&state.idleSeconds==option.getKey();TextView view=option.getValue();view.setSelected(chosen);view.setText(SettingsSelectionMark.label(ScreensaverSettings.idleLabel(option.getKey(),chinese),chosen,unit));}
        for(TextView toggle:new TextView[]{saverTime,saverWeather}){
            boolean on=enabled&&(toggle==saverTime?state.showTime:state.showWeather);Drawable art=toggleDrawable(on);art.setBounds(0,0,px(22),px(13));toggle.setCompoundDrawables(null,null,art,null);toggle.setCompoundDrawablePadding(px(6));
            toggle.setContentDescription((toggle==saverTime?tr("屏保时间","Screensaver time"):tr("屏保天气","Screensaver weather"))+(on?tr("，开",", on"):tr("，关",", off")));
        }
    }
    private void addUsageMark(LinearLayout caption,String value){
        TextView mark=label(value,9);mark.setTextColor(UiPalette.INK);mark.setPadding(px(4),px(1),px(4),px(1));mark.setBackgroundDrawable(ui.surface(0xe6ffffff,100,Color.TRANSPARENT,0));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.leftMargin=px(3);caption.addView(mark,p);
    }

    void imported(String id){
        if(id==null||store.snapshot().find(id)==null)return;
        showPicker();preview=id;dynamicTab=store.snapshot().find(id).video();refreshCards(id,true);
    }
    void showPicker(){
        if(picker!=null||leaving)return;video.setPauseOnFocusLoss(false);stopVideo();main.removeCallbacks(rotate);preview=store.snapshot().current;dynamicTab=store.snapshot().dynamic();
        pickerVisibility.clear();for(int n=1;n<root.getChildCount();n++){View view=root.getChildAt(n);pickerVisibility.put(view,view.getVisibility());view.setVisibility(View.INVISIBLE);}
        picker=new androidx.activity.ComponentDialog(activity){@Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)focusPendingCard();else cancelCardPress();}
            @Override public boolean dispatchKeyEvent(KeyEvent key){return KeyFeedback.dispatch(getWindow().getDecorView(),key,()->super.dispatchKeyEvent(key));}};
        updateDesktopEffects();
        ((androidx.activity.ComponentDialog)picker).getOnBackPressedDispatcher().addCallback((androidx.activity.ComponentDialog)picker,new androidx.activity.OnBackPressedCallback(true){@Override public void handleOnBackPressed(){handlePickerBack();}});
        picker.requestWindowFeature(Window.FEATURE_NO_TITLE);content=new FrameLayout(activity);
        LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(px(36),px(32),px(36),px(32));content.addView(layout,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout header=row();pickerHeader=header;TextView back=button("",false,this::handlePickerBack);back.setPadding(px(9),px(9),px(9),px(9));ui.buttonIcon(back,ui.icon("arrow-left",18,WallpaperUi.INK));back.setCompoundDrawablePadding(0);back.setBackgroundDrawable(ui.focusSurface(0xa6000000,100));back.setContentDescription(tr("返回桌面","Back to home"));header.addView(back,new LinearLayout.LayoutParams(px(37),px(37)));gap(header,13);
        TextView heading=label(tr("更换壁纸","Wallpaper Settings"),28);header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout categories=row();int categoryPadding=px(WallpaperUi.CATEGORY_PADDING);categories.setPadding(categoryPadding,categoryPadding,categoryPadding,categoryPadding);categories.setBackgroundDrawable(ui.surface(0xe6000000,100,0x38ffffff,1));
        staticTab=ui.categoryTab(tr("静态壁纸","Static"),()->category(false));videoTab=ui.categoryTab(tr("动态壁纸","Video"),()->category(true));
        categories.addView(staticTab,new LinearLayout.LayoutParams(px(WallpaperUi.TOOLBAR_WIDTH),px(WallpaperUi.TOOLBAR_HEIGHT)));gap(categories,4);categories.addView(videoTab,new LinearLayout.LayoutParams(px(WallpaperUi.TOOLBAR_WIDTH),px(WallpaperUi.TOOLBAR_HEIGHT)));
        staticTab.setNextFocusLeftId(back.getId());staticTab.setNextFocusRightId(videoTab.getId());videoTab.setNextFocusLeftId(staticTab.getId());back.setNextFocusRightId(staticTab.getId());
        header.addView(categories);gap(header,8);
        auto=button("",false,this::showRotationMenu);header.addView(auto);
        dynamicToggle=button("",false,this::toggleVideo);header.addView(dynamicToggle);
        soundToggle=button("",false,()->runSaved(()->{store.sound(!store.snapshot().sound);updateVideoVolume();details();}));header.addView(soundToggle);
        volumeButton=button("",false,this::showVolume);header.addView(volumeButton);
        localFile=button(tr("本地 / U盘","Files / USB"),false,()->{picker.dismiss();activity.startActivityForResult(new android.content.Intent(activity,WallpaperFilesActivity.class),WallpaperFilesActivity.REQUEST);});header.addView(localFile);
        gap(header,8);upload=button(tr("上传壁纸","Upload"),false,()->{daily.cancel();stopVideo();uploads.show(this::drawSheetBackground,id->{if(picker==null)return;if(id!=null&&store.snapshot().find(id)!=null){preview=id;dynamicTab=store.snapshot().find(id).video();}refreshCards(preview,true);});});ui.icon(upload,"upload");header.addView(upload);
        heading.setSingleLine();heading.setEllipsize(android.text.TextUtils.TruncateAt.END);for(TextView control:new TextView[]{auto,dynamicToggle,soundToggle,volumeButton,localFile,upload})ui.toolbarSize(control);
        layout.addView(header);
        layout.addView(new View(activity),new LinearLayout.LayoutParams(1,0,1));
        actions=row();LinearLayout titles=new LinearLayout(activity);titles.setOrientation(LinearLayout.VERTICAL);title=label("",27);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);titles.addView(title,new LinearLayout.LayoutParams(-1,-2));
        subtitle=label("",12);subtitle.setTextColor(WallpaperUi.MUTED);subtitle.setSingleLine(true);subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);subtitle.setPadding(0,px(7),0,0);titles.addView(subtitle,new LinearLayout.LayoutParams(-1,-2));actions.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        // Together with the rail's top padding and focused-card lift, leave about 36px at 1080p.
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.setMargins(px(4),0,px(4),px(16));layout.addView(actions,ap);
        scroll=new HorizontalScrollView(activity);scroll.setHorizontalScrollBarEnabled(false);scroll.setClipToPadding(false);scroll.setClipChildren(false);scroll.setFillViewport(false);rail=row();rail.setClipToPadding(false);rail.setClipChildren(false);rail.setGravity(Gravity.BOTTOM);rail.setPadding(px(4),px(7),px(4),0);scroll.addView(rail);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,px(154));layout.addView(scroll,rp);
        addScreensaverToolbar(layout);
        picker.setContentView(content);picker.setOnDismissListener(d->{video.setPauseOnFocusLoss(true);if(pendingFocusVideo!=null){main.removeCallbacks(pendingFocusVideo);pendingFocusVideo=null;}++saverApplyVersion;commitPending=false;cancelCardPress();pendingCardFocus=null;++pickerVersion;uploads.close();pickerHeader=null;picker=null;pickerShade.setVisibility(View.INVISIBLE);updateDesktopEffects();if(rotationMenu!=null)rotationMenu.closeQuietly();daily.cancel();cards.clear();for(Map.Entry<View,Integer> item:pickerVisibility.entrySet())item.getKey().setVisibility(item.getValue());pickerVisibility.clear();if(active)restoreSelected();schedule();});
        Window window=picker.getWindow();if(window!=null){window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.getDecorView().setSystemUiVisibility(5894);window.setDimAmount(0);}
        pickerShade.setVisibility(View.VISIBLE);picker.show();if(window!=null)window.setLayout(-1,-1);refreshCards(preview,true);
    }
    private void stopVideo(){stopVideo(null);}
    private void stopVideo(Runnable after){
        ++videoRequest;playingVideo="";liquidVideoFrame=null;liveBackdropKey="";backdropRetries=0;commitPending=false;rotationCommit=0;rotationVideoVersion=-1L;pendingVideoStart=null;
        withCover(()->{video.stop();clearVideoTransition();if(after!=null)after.run();},video.visible());
    }
    private void startVideo(String id,boolean commit){startVideo(id,commit,0,null);}
    private void startVideo(String id,boolean commit,int seconds){startVideo(id,commit,seconds,null);}
    private void startVideo(String id,boolean commit,Runnable covered){startVideo(id,commit,0,covered);}
    private void startVideo(String id,boolean commit,int seconds,Runnable covered){startVideo(id,commit,seconds,covered,-1L);}
    private void startVideo(String id,boolean commit,int seconds,Runnable covered,long expectedVersion){
        WallpaperCatalog.Entry entry=store.snapshot().find(id);if(entry==null||!entry.video()||!active||leaving)return;
        video.reportLoop(temporaryMedia!=null?temporaryRotation!=null:!previewOnly&&picker==null&&store.snapshot().playToEnd());
        rotationCommit=seconds;rotationVideoVersion=expectedVersion;
        if(id.equals(playingVideo)&&video.requested(id)){cancelPendingPreviewImage();ensureCurrentBlur(id);commitPending|=commit;if(commitPending&&video.ready()){commitPending=false;commitVideo(id);}if(covered!=null)covered.run();return;}
        pendingVideoStart=null;failedVideo="";playingVideo=id;liquidVideoFrame=null;liveBackdropKey="";commitPending=commit;final int version=++videoRequest;
        display(id,false,()->{
            if(version!=videoRequest||!active||destroyed)return;
            if(covered!=null)covered.run();
            Runnable start=()->withCover(()->{
                if(version!=videoRequest||!active||destroyed)return;
                updateVideoVolume();
                video.play(entry,new VideoWallpaperPlayer.Listener(){
                    @Override public void cover(Runnable change){if(version==videoRequest&&active&&!destroyed){appearance.finish();withCover(change);recordVideoState("wake_cover");}}
                    @Override public void looped(){
                        if(version!=videoRequest||!active||destroyed||previewOnly||picker!=null)return;
                        if(temporaryMedia!=null){
                            if(temporaryRotation!=null&&id.equals(temporaryMedia))temporaryRotation.finished(id,false);
                        }else{
                            WallpaperCatalog current=store.snapshot();
                            if(current.playToEnd()&&current.current.equals(id))rotateWallpaper();
                        }
                    }
                    @Override public void stopped(){if(version==videoRequest){cancelVideoFade();current.setAlpha(1f);updateDesktopEffects();recordVideoState("video_stopped");}}
                    @Override public void ready(){
                        if(version!=videoRequest||!active||destroyed)return;checkPreview();if(messages!=null)messages.show("");
                        ambient.setVisibility(View.INVISIBLE);updateDesktopEffects();revealVideo(version);
                        captureVideoPoster(id,version);
                        if(commitPending){commitPending=false;commitVideo(id);}else if(picker!=null)details();else schedule();
                    }
                    @Override public void failed(VideoWallpaperPlayer.Failure reason){if(version!=videoRequest)return;videoFailed(id,reason);}
                });
            });
            // Resume may run before the window is drawable. Keep the cover until focus returns.
            if(!root.hasWindowFocus()&&picker==null)pendingVideoStart=start;else start.run();
        });
    }
    private static boolean persistentVideoFailure(VideoWallpaperPlayer.Failure reason){
        return reason==VideoWallpaperPlayer.Failure.FILE||reason==VideoWallpaperPlayer.Failure.UNSUPPORTED;
    }
    private void videoFailed(String id,VideoWallpaperPlayer.Failure reason){
        WallpaperCatalog state=store.snapshot();long revision=store.manualVersion();boolean managed=active&&!previewOnly&&temporaryMedia==null&&picker==null&&(id.equals(state.current)||state.rotating&&rotationCommit>0);main.removeCallbacks(rotate);
        if(temporaryRotation!=null&&id.equals(temporaryMedia)){
            RotationEvent handler=temporaryRotation;
            stopVideo(()->{if(handler==temporaryRotation&&id.equals(temporaryMedia))handler.finished(id,true);});
            return;
        }
        failedVideo=id;videoFailure=reason;if(managed)failedMedia.add(id);
        stopVideo(()->{
            if(managed&&active&&!destroyed&&revision==store.manualVersion()){
                boolean persistent=persistentVideoFailure(reason);
                boolean hasAlternative=state.rotating&&state.nextPlayableVideo(id,failedMedia)!=null;
                if(persistent||hasAlternative||state.subset()){
                    try{boolean skipped=store.failedMedia(id,failedMedia);restoreSelected();schedule();notice(skipped?tr("已跳过无法播放的壁纸","Skipped an unplayable wallpaper"):tr("动态壁纸暂不可用，已恢复静态壁纸","Video wallpaper unavailable; static wallpaper restored"));}catch(IOException error){notice(tr("背景保存失败，已保留原设置","Unable to save background. Current settings kept."));}
                }else{
                    DiagnosticLog.info("wallpaper.video.keep_selection","wallpaper="+VideoDiagnostics.wallpaper(id)+" reason="+reason.name());
                    restoreSelected();
                    notice(tr("动态壁纸暂不可用，已保留设置","Video wallpaper temporarily unavailable; selection kept"));
                }
            }
            else if(active){if(picker!=null)details();notice(reason.hint(chinese));}
        });
    }
    private void captureVideoPoster(String id,int version){
        if(!id.startsWith("user-")||store.hasVideoPoster(id))return;
        video.sourceSnapshot(image->{
            if(image==null)return;
            if(version!=videoRequest||destroyed){image.recycle();return;}
            decoder.execute(()->{
                try{
                    if(WallpaperImages.mostlyBlack(image)||!store.saveVideoPoster(id,image,true)){image.recycle();return;}
                    android.util.DisplayMetrics screen=activity.getResources().getDisplayMetrics();
                    Bitmap blur=prepareGlass(image,screen.widthPixels,screen.heightPixels);
                    main.post(()->{
                        if(destroyed){image.recycle();if(blur!=null)blur.recycle();return;}
                        if(posterSaved!=null)posterSaved.run();
                        if(version!=videoRequest){image.recycle();if(blur!=null)blur.recycle();return;}
                        current.setImageBitmap(image);currentBlur=renderingGlass()?blur:null;shownKey=store.imageKey(id);wallpaperBlur.sourceChanged();invalidateDock();backdropReady();cacheBackdrop(id,image,blur);
                        // The poster and thumbnail cache own the captured bitmap after this point.
                        thumbnails.put(store.imageKey(id),image);View card=cards.get(id);
                        if(card instanceof FrameLayout)((ImageView)((FrameLayout)card).getChildAt(0)).setImageBitmap(image);
                    });
                }catch(IOException|RuntimeException|OutOfMemoryError e){
                    image.recycle();DiagnosticLog.error("wallpaper.video.poster_failed","optional=true "+VideoDiagnostics.failureDetails(e),e);
                }
            });
        });
    }
    private void commitVideo(String id){
        int seconds=rotationCommit;long expected=rotationVideoVersion;
        rotationCommit=0;rotationVideoVersion=-1L;
        try{
            if(expected>=0&&!store.advanceVideo(id,expected)){restoreSelected();schedule();return;}
            if(expected<0){
                daily.cancel();
                if(seconds>0)store.rotation(true,seconds,id);else store.select(id);
            }
            updateVideoVolume();
            if(id.equals(shown)&&current.getDrawable() instanceof BitmapDrawable)cacheBackdrop(id,((BitmapDrawable)current.getDrawable()).getBitmap(),currentBlur);
            if(picker!=null)refreshCards(id,cards.get(id)!=null&&cards.get(id).hasFocus());
            schedule();
            if(seconds==0)notice(OperationFeedback.Kind.SUCCESS,tr("已应用动态壁纸","Video wallpaper applied"));
        }catch(IOException e){stopVideo();restoreSelected();schedule();notice(tr("壁纸设置保存失败","Unable to save wallpaper settings"));}
    }
    private void applySelected(){WallpaperCatalog.Entry entry=store.snapshot().find(preview);if(entry==null)return;
        if(entry.video())startVideo(preview,true);
        else if(WallpaperCatalog.DAILY.equals(preview))daily.apply((success,message)->{if(picker!=null){refreshCards(WallpaperCatalog.DAILY,true);notice(success?OperationFeedback.Kind.SUCCESS:OperationFeedback.Kind.ERROR,success?tr("已应用每日壁纸","Daily wallpaper applied"):message);}});
        else runSaved(()->{daily.cancel();store.select(preview);display(preview,true);refreshCards(preview,true);notice(OperationFeedback.Kind.SUCCESS,tr("已应用壁纸","Wallpaper applied"));});
    }
    private void category(boolean videos){if(dynamicTab==videos){focusCard(preview);return;}stopVideo();dynamicTab=videos;refreshCards(store.snapshot().current,true);}
    private void toggleVideo(){
        WallpaperCatalog state=store.snapshot();if(state.dynamic()){stopVideo();runSaved(()->{store.stopVideo();dynamicTab=false;refreshCards(store.snapshot().current,true);daily.environmentChanged();schedule();});}
        else if(state.find(state.lastVideo)!=null){dynamicTab=true;refreshCards(state.lastVideo,false);startVideo(state.lastVideo,true);}
        else {dynamicTab=true;refreshCards(null,false);upload.requestFocus();}
    }
    private void handlePickerBack(){if(picker==null)return;commitPending=false;picker.dismiss();KeyFeedback.returned(activity);}
    private void refreshCards(String preferred,boolean focusCard){
        if(picker==null)return;cancelCardPress();pendingCardFocus=null;int version=++pickerVersion;WallpaperCatalog state=store.snapshot();
        List<WallpaperCatalog.Entry> entries=new ArrayList<>();for(WallpaperCatalog.Entry e:state.entries())if(!WallpaperCatalog.DEFAULT.equals(e.id)&&!state.builtinHidden(e.id,false)&&e.video()==dynamicTab)entries.add(e);
        boolean found=false;for(WallpaperCatalog.Entry e:entries)if(e.id.equals(preferred))found=true;
        if(!found)preferred=entries.isEmpty()?null:entries.get(0).id;
        preview=preferred;
        rail.removeAllViews();cards.clear();
        ScreensaverSettings saver=saverSettings();
        for(WallpaperCatalog.Entry wallpaper:entries){
            String id=wallpaper.id;FrameLayout card=new FrameLayout(activity);card.setId(androidx.core.view.ViewCompat.generateViewId());card.setFocusable(true);card.setContentDescription(wallpaper.label(chinese));card.setPadding(px(CARD_INSET),px(CARD_INSET),px(CARD_INSET),px(CARD_INSET));card.setBackgroundDrawable(border(false,false));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(px(184),px(147));cp.rightMargin=px(14);rail.addView(card,cp);cards.put(id,card);
            ImageView image=WallpaperUi.pickerThumbnail(activity,homeUnit);card.addView(image,new FrameLayout.LayoutParams(-1,px(95)));
            if(wallpaper.video()){image.setImageBitmap(defaultThumbnail());ImageView play=new ImageView(activity);QuickControlIcon playIcon=new QuickControlIcon("play");playIcon.color(WallpaperUi.INK);play.setImageDrawable(playIcon);play.setScaleType(ImageView.ScaleType.FIT_CENTER);androidx.core.view.ViewCompat.setImportantForAccessibility(play,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(px(18),px(18),Gravity.TOP|Gravity.CENTER_HORIZONTAL);pp.topMargin=(px(95)-px(18))/2;card.addView(play,pp);}
            if(WallpaperCatalog.DEFAULT.equals(id))image.setImageBitmap(defaultThumbnail());else{
                String thumbnailKey=store.imageKey(id);Bitmap cached=thumbnails.get(thumbnailKey);if(cached!=null)image.setImageBitmap(cached);
                else if(!WallpaperCatalog.DAILY.equals(id)||store.cached(state.dailyImages.get(state.dailySource)))thumbnailDecoder.execute(()->{try{Bitmap bitmap=WallpaperImages.decode(activity,store,wallpaper,360,203);thumbnails.put(thumbnailKey,bitmap);main.post(()->{if(picker!=null&&version==pickerVersion)image.setImageBitmap(bitmap);});}catch(IOException|OutOfMemoryError ignored){}});
            }
            if(WallpaperCatalog.DAILY.equals(id)){
                if(!store.cached(state.dailyImages.get(state.dailySource)))image.setImageBitmap(defaultThumbnail());
                ImageView calendar=new ImageView(activity);calendar.setImageDrawable(ui.calendar(18));calendar.setPadding(px(7),px(7),px(7),px(7));calendar.setBackgroundDrawable(ui.surface(0xcc000000,100,Color.TRANSPARENT,0));androidx.core.view.ViewCompat.setImportantForAccessibility(calendar,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);FrameLayout.LayoutParams dp=new FrameLayout.LayoutParams(px(32),px(32),Gravity.TOP|Gravity.RIGHT);dp.setMargins(0,px(7),px(7),0);card.addView(calendar,dp);
            }
            LinearLayout caption=row();FrameLayout.LayoutParams np=new FrameLayout.LayoutParams(-1,px(34),Gravity.BOTTOM);np.leftMargin=px(4);np.rightMargin=px(4);card.addView(caption,np);
            TextView name=label(wallpaper.label(chinese),12);name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);caption.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            if(id.equals(state.current))addUsageMark(caption,tr("壁纸","Wall"));
            if(saver!=null&&id.equals(saver.customMediaId(state)))addUsageMark(caption,tr("屏保","Saver"));
            if(WallpaperCatalog.BUILTIN.equals(id))addUsageMark(caption,tr("默认","Default"));
            card.setOnFocusChangeListener((v,focus)->{if(focus){if(!id.equals(preview))commitPending=false;preview=id;if(pendingFocusVideo!=null){main.removeCallbacks(pendingFocusVideo);pendingFocusVideo=null;}if(wallpaper.video()){display(id,false);pendingFocusVideo=()->{pendingFocusVideo=null;if(picker!=null&&id.equals(preview))startVideo(id,false);};main.postDelayed(pendingFocusVideo,250);}else display(id,true);details();scroll.requestChildFocus(rail,card);}else if(id.equals(pressedWallpaper))cancelCardPress();});
            card.setOnClickListener(v->{commitPending=false;preview=id;applySelected();KeyFeedback.confirm(activity);});
            card.setOnLongClickListener(v->{confirmDelete(id,KeyEvent.KEYCODE_UNKNOWN,0);return true;});
            card.setOnKeyListener((v,key,event)->{if(confirmKey(key))return cardKey(id,key,event);if(key!=KeyEvent.KEYCODE_DPAD_LEFT&&key!=KeyEvent.KEYCODE_DPAD_RIGHT)return false;if(event.getAction()==KeyEvent.ACTION_DOWN){cancelCardPress();List<String> ids=focusableCards();int index=ids.indexOf(id)+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);if(index>=0&&index<ids.size())cards.get(ids.get(index)).requestFocus();}return true;});
        }
        scroll.setFillViewport(entries.isEmpty());
        if(entries.isEmpty()){
            TextView empty=label(tr("上传视频作为动态壁纸","Upload a video wallpaper"),16);
            empty.setTextColor(WallpaperUi.MUTED);
            empty.setGravity(Gravity.CENTER);
            rail.addView(empty,new LinearLayout.LayoutParams(-1,-1));
            display(store.snapshot().staticBeforeVideo,false);
        }else if(state.find(preview).video())startVideo(preview,false);else display(preview,true);
        details();if(focusCard)focusCard(preview);
    }
    private List<String> focusableCards(){List<String> ids=new ArrayList<>();for(Map.Entry<String,View> item:cards.entrySet())if(item.getValue().isFocusable())ids.add(item.getKey());return ids;}
    private void focusCard(String id){
        if(picker==null)return;View card=cards.get(id);
        pendingCardFocus=card!=null&&card.isFocusable()?card:upload;
        pendingCardFocus.post(this::focusPendingCard);
    }
    private void focusPendingCard(){
        // Dialog dismissal can regain window focus after its callback has returned.
        if(picker==null||pendingCardFocus==null||!pendingCardFocus.hasWindowFocus()||!pendingCardFocus.isShown())return;
        View target=pendingCardFocus;pendingCardFocus=null;target.requestFocusFromTouch();
    }
    private static boolean confirmKey(int key){return key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER||key==KeyEvent.KEYCODE_BUTTON_A||key==KeyEvent.KEYCODE_BUTTON_SELECT;}
    private void cancelCardPress(){main.removeCallbacks(holdCard);View card=cards.get(pressedWallpaper);if(card!=null)card.setPressed(false);pressedWallpaper=null;pressedKey=KeyEvent.KEYCODE_UNKNOWN;longPressed=false;}
    private boolean cardKey(String id,int key,KeyEvent event){
        // Own the complete gesture so a long press cannot also apply on release.
        if(event.getAction()==KeyEvent.ACTION_DOWN){
            if(event.getRepeatCount()==0){cancelCardPress();pressedWallpaper=id;pressedKey=key;pressedAt=event.getDownTime();cards.get(id).setPressed(true);main.postDelayed(holdCard,ViewConfiguration.getLongPressTimeout());}
        }else if(event.getAction()==KeyEvent.ACTION_UP){
            boolean click=id.equals(pressedWallpaper)&&key==pressedKey&&!longPressed&&!event.isCanceled();cancelCardPress();if(click)cards.get(id).performClick();
        }
        return true;
    }
    private void showVolume(){
        if(picker==null||confirmation!=null&&confirmation.isShowing())return;
        AlertDialog dialog=VideoVolumeDialog.show(activity,unit,chinese,tr("壁纸音量","Wallpaper volume"),store.snapshot().volume,
                this::drawSheetBackground,decoder,level->{
                    store.volume(level);
                    updateVideoVolume();
                    details();
                    PhoneSettingsSession.get(activity).configurationChanged();
                });
        confirmation=dialog;
        dialog.setOnDismissListener(d->{if(confirmation==dialog)confirmation=null;});
    }
    private void refreshVolumeButton(WallpaperCatalog state){
        volumeButton.setVisibility(dynamicTab&&state.audible()?View.VISIBLE:View.GONE);
        volumeButton.setText(tr("音量 ","Volume ")+state.volume+"%");
        volumeButton.setContentDescription(tr("壁纸音量 ","Wallpaper volume ")+state.volume+"%");
    }
    private void details(){
        if(picker==null)return;WallpaperCatalog state=store.snapshot();WallpaperCatalog.Entry entry=state.find(preview);
        updateSaverToolbar();
        staticTab.setSelected(!dynamicTab);videoTab.setSelected(dynamicTab);
        soundToggle.setVisibility(dynamicTab?View.VISIBLE:View.GONE);soundToggle.setText(tr("声音","Sound"));soundToggle.setCompoundDrawables(toggleDrawable(state.sound),null,null,null);soundToggle.setCompoundDrawablePadding(px(7));soundToggle.setContentDescription(state.sound?tr("壁纸声音，开","Wallpaper sound, on"):tr("壁纸声音，关","Wallpaper sound, off"));
        refreshVolumeButton(state);
        dynamicToggle.setVisibility(dynamicTab?View.VISIBLE:View.GONE);dynamicToggle.setText(tr("启用动态","Enable video"));dynamicToggle.setCompoundDrawables(toggleDrawable(state.dynamic()),null,null,null);dynamicToggle.setCompoundDrawablePadding(px(7));dynamicToggle.setContentDescription(state.dynamic()?tr("启用动态，开","Enable video, on"):tr("启用动态，关","Enable video, off"));
        for(TextView toggle:new TextView[]{dynamicToggle,soundToggle}){Drawable icon=toggle.getCompoundDrawables()[0];icon.setBounds(0,0,px(22),px(13));toggle.setCompoundDrawables(icon,null,null,null);toggle.setCompoundDrawablePadding(px(4));}
        int count=dynamicTab?state.videos().size():state.pictures().size();
        boolean rotating=state.rotating&&state.dynamic()==dynamicTab;String unavailable=tr(dynamicTab?"至少需要两个视频才能轮播":"至少需要两张图片才能轮播",dynamicTab?"Add at least two videos for rotation":"Add at least two photos for rotation");
        refreshRotationMenu(dynamicTab?state.videoRotationSeconds:state.imageRotationSeconds,rotating);
        auto.setText(tr("轮播：","Rotate: ")+rotationLabel(rotating?state.rotationSeconds:0));auto.setCompoundDrawables(null,null,ui.icon("chevron-down",12,WallpaperUi.INK),null);auto.setCompoundDrawablePadding(px(4));auto.setEnabled(count>=2);auto.setAlpha(count>=2?1:.4f);auto.setContentDescription(count<2?unavailable:auto.getText());
        WallpaperUi.toolbarFocus(staticTab,videoTab,auto,dynamicToggle,soundToggle,volumeButton,localFile,upload);
        int detailsGravity=entry==null?Gravity.CENTER:Gravity.TOP|Gravity.START;
        title.setGravity(detailsGravity);
        subtitle.setGravity(detailsGravity);
        if(entry==null){title.setText(tr("还没有动态壁纸","No video wallpapers"));subtitle.setText(unavailable);subtitle.setVisibility(View.VISIBLE);for(TextView control:new TextView[]{staticTab,videoTab,dynamicToggle,soundToggle,localFile,upload})control.setNextFocusDownId(upload.getId());return;}
        title.setText(entry.label(chinese));boolean isDaily=WallpaperCatalog.DAILY.equals(preview);
        subtitle.setVisibility(isDaily||entry.custom()?View.VISIBLE:View.GONE);
        if(entry.custom()){
            String description=entry.width+" × "+entry.height;
            if(entry.video())description+="  "+Math.round(entry.fps)+" FPS  "+Math.round(entry.durationMs/1000f)+tr(" 秒"," s");
            description+="  "+Formatter.formatShortFileSize(activity,entry.bytes);
            subtitle.setText(entry.video()&&preview.equals(failedVideo)?videoFailure.hint(chinese):description);
        }
        if(isDaily){
            WallpaperCatalog.DailyImage image=state.dailyImages.get(state.dailySource);
            String description=WallpaperCatalog.sourceLabel(state.dailySource,chinese)+"  "+tr("每天自动更新","Updates daily");
            if(store.cached(image)){
                description=image.width+" × "+image.height+"  "+Formatter.formatShortFileSize(activity,store.dailyFile(image.source,image.slot).length())+"  "+description;
                if(!image.title.isEmpty())description+="  "+image.title;
            }
            subtitle.setText(daily.busy()?daily.status(state.dailySource):description);
        }
        if(count<2){subtitle.setText((subtitle.getVisibility()==View.VISIBLE?subtitle.getText()+"  ":"")+unavailable);subtitle.setVisibility(View.VISIBLE);}
        View card=cards.get(preview);if(card==null)return;
        for(Map.Entry<String,View> item:cards.entrySet()){boolean selected=item.getKey().equals(preview);item.getValue().setBackgroundDrawable(border(selected,false));item.getValue().setPadding(px(CARD_INSET),px(CARD_INSET),px(CARD_INSET),px(CARD_INSET));item.getValue().setTranslationY(selected?-px(3):0);item.getValue().setNextFocusUpId(dynamicTab?videoTab.getId():staticTab.getId());}
        int lower=card.getId();
        for(View item:cards.values())item.setNextFocusDownId(applySaver.getId());
        for(TextView control:saverControls())control.setNextFocusUpId(lower);
        for(TextView control:new TextView[]{auto,upload,staticTab,videoTab,dynamicToggle,soundToggle,volumeButton,localFile})control.setNextFocusDownId(lower);
    }
    private void confirmDelete(String id,int initiatingKey,long downTime){
        if(picker==null||confirmation!=null&&confirmation.isShowing())return;
        WallpaperCatalog state=store.snapshot();WallpaperCatalog.Entry entry=state.find(id);if(entry==null)return;
        boolean builtin=WallpaperCatalog.BUILTIN.equals(id);if(!entry.custom()&&!builtin)return;
        stopVideo();List<String> before=focusableCards();int index=before.indexOf(id);String[] returnTo={id};
        AlertDialog dialog=new KeyFeedback.Alert(activity);ControlStyle.dialogNavigation(dialog,tr("删除「","Delete “")+entry.label(chinese)+tr("」？","”?"),tr("关闭","Close"),unit);
        dialog.setMessage(builtin?tr("只从壁纸库移除，可在桌面设置恢复。","Only removes it from wallpapers. Restore it in Desktop Settings."):tr("仅删除电视上的副本，原文件不受影响。","Delete this TV copy. The original on your phone or computer is unchanged.")+(entry.id.equals(state.current)?entry.video()?tr("\n删除后恢复之前的静态壁纸。","\nRestores your previous static wallpaper."):state.rotating?tr("\n将切换到下一张有效图片；不足两张时关闭轮播。","\nSwitch to the next available photo; stop slideshow below two images."):tr("\n删除后将切换到内置壁纸。","\nThis wallpaper is in use. Deleting it switches to the built-in wallpaper."):""));
        dialog.setButton(AlertDialog.BUTTON_NEGATIVE,tr("取消","Cancel"),(android.content.DialogInterface.OnClickListener)null);
        dialog.setButton(AlertDialog.BUTTON_POSITIVE,tr("删除","Delete"),(android.content.DialogInterface.OnClickListener)null);
        // The opening hold can continue in the new window. Consume its repeats and release.
        boolean[] releasing={initiatingKey!=KeyEvent.KEYCODE_UNKNOWN};
        dialog.setOnKeyListener((d,key,event)->{if(!releasing[0]||key!=initiatingKey)return false;if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0&&event.getDownTime()>downTime){releasing[0]=false;return false;}if(event.getAction()==KeyEvent.ACTION_UP)releasing[0]=false;return true;});
        dialog.setOnDismissListener(d->{if(confirmation==dialog)confirmation=null;if(active)focusCard(returnTo[0]);});
        confirmation=dialog;dialog.show();if(initiatingKey!=KeyEvent.KEYCODE_UNKNOWN)KeySounds.play(activity,KeySoundPolicy.CONFIRM);ControlStyle.dialog(dialog,unit,this::drawSheetBackground,decoder);View cancel=dialog.getButton(AlertDialog.BUTTON_NEGATIVE);cancel.setOnClickListener(v->{dialog.dismiss();KeyFeedback.back(activity);});cancel.post(()->{if(dialog.isShowing())cancel.requestFocusFromTouch();});
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                String thumbnailKey=store.imageKey(entry.id);if(builtin){store.builtinVisible(false,false);PhoneSettingsSession.get(activity).configurationChanged();}else store.remove(entry.id);thumbnails.remove(thumbnailKey);before.remove(entry.id);returnTo[0]=before.isEmpty()?WallpaperCatalog.DEFAULT:before.get(Math.max(0,Math.min(index,before.size()-1)));
                refreshCards(returnTo[0],false);dialog.dismiss();KeyFeedback.confirm(activity);
            }catch(IOException e){notice(tr("删除失败，请检查电视存储后重试","Unable to delete. Check TV storage and retry."));}
        });
    }
    static synchronized Bitmap defaultThumbnail(){
        if(sharedDefaultThumbnail!=null&&!sharedDefaultThumbnail.isRecycled())return sharedDefaultThumbnail;
        Bitmap bitmap=Bitmap.createBitmap(360,203,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(bitmap);canvas.drawColor(Color.BLACK);Paint paint=new Paint(3);paint.setShader(new RadialGradient(116,59,232,new int[]{0xac557eac,0x40557eac,Color.TRANSPARENT},new float[]{0,.5f,1},Shader.TileMode.CLAMP));canvas.drawRect(0,0,360,203,paint);
        sharedDefaultThumbnail=bitmap;
        return bitmap;
    }
    static final class Ambient extends View {
        private final float homeUnit;
        Runnable colorChanged;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);
        Shader bloom,spill;int color=Color.TRANSPARENT,targetColor=Color.TRANSPARENT;ValueAnimator animation;
        final float[] stops={0,.12f,.26f,.42f,.58f,.74f,.88f,1};
        final float[] falloff={1,.96f,.80f,.54f,.28f,.10f,.015f,0};
        Ambient(android.content.Context context,float homeUnit){super(context);this.homeUnit=homeUnit;}
        void setColor(int value){
            float[] hsv=new float[3];Color.colorToHSV(value,hsv);
            hsv[1]=Math.min(.88f,hsv[1]);hsv[2]=.95f;value=Color.HSVToColor(hsv);
            if(value==targetColor)return;targetColor=value;
            if(animation!=null)animation.cancel();
            if(color==Color.TRANSPARENT){color=value;updateGlow();return;}
            animation=ValueAnimator.ofObject(new android.animation.ArgbEvaluator(),color,value);animation.setDuration(650);
            animation.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
            animation.addUpdateListener(a->{color=(int)a.getAnimatedValue();updateGlow();});animation.start();
        }
        private Shader glow(float x,float y,float radius,float flatten,int alpha){
            int[] colors=new int[stops.length];
            for(int n=0;n<colors.length;n++)colors[n]=(color&0xffffff)|(Math.round(alpha*falloff[n])<<24);
            RadialGradient gradient=new RadialGradient(x*homeUnit,y*homeUnit,radius*homeUnit,colors,stops,Shader.TileMode.CLAMP);
            Matrix ellipse=new Matrix();ellipse.setScale(1,flatten,x*homeUnit,y*homeUnit);gradient.setLocalMatrix(ellipse);
            return gradient;
        }
        private void updateGlow(){
            bloom=glow(310,158,620,.68f,172);
            spill=glow(100,310,480,.72f,48);
            invalidate();if(colorChanged!=null)colorChanged.run();
        }
        @Override protected void onDraw(Canvas c){
            if(bloom==null)return;
            paint.setShader(bloom);c.drawRect(0,0,getWidth(),getHeight(),paint);
            paint.setShader(spill);c.drawRect(0,0,getWidth(),getHeight(),paint);
        }
        @Override protected void onDetachedFromWindow(){if(animation!=null)animation.cancel();super.onDetachedFromWindow();}
    }

}
