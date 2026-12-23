package home.quiet.tv;

import home.quiet.tv.data.DesktopSettingsSchema.Range;
import android.content.*;
import home.quiet.tv.data.DesktopSettingsSchema.Option;
import home.quiet.tv.data.DesktopSettingsSchema.Toggle;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/** A local, 16:9 scene. It never launches apps, asks permissions or fetches weather. */
@android.annotation.SuppressLint("ViewConstructor") // Created only by the native desktop settings panel.
final class HomePreviewView extends FrameLayout implements SharedPreferences.OnSharedPreferenceChangeListener {
    static final int SCENE_WIDTH=960,SCENE_HEIGHT=540;
    final HomeHeaderView header;
    private final FrameLayout scene,band,grid;
    private final WallpaperController backgrounds;
    private final View startupCover;
    private String mediaPreview;
    private boolean previewWeather,previewDayNight=true,previewMuted=true;
    private final AppFocusOutline appFocusOutline=new AppFocusOutline();
    private final Map<String,Object> appearancePreview=new HashMap<>();
    private String appearanceSignature="",appliedShape="";
    private GlassStyle.Mode glassPreview;
    private boolean dockSlots,dockDemo,shelfDemo,shelfLoading;
    private TopShelfContent.Card shelfSample;
    private Runnable dockLayoutChanged;
    private final Typeface typeface;
    private final TextView title;
    private final boolean chinese,fixedGreeting;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=SerialWorker.daemon("quiet-home-preview",30);
    private final HomePreviewCache cache;
    final PreviewSyncState sync=new PreviewSyncState();
    private HomePreviewCache.Scene applied;
    private HomePreviewCache.Key pendingKey,failedKey;
    private boolean active,secondScreen,destroyed,firstFrameComplete;
    private Runnable firstFrameReady;
    private long backgroundReady=-1;
    void firstFrameReady(Runnable listener){firstFrameReady=listener;if(firstFrameComplete&&listener!=null)listener.run();}
    private String draftProperty;
    private boolean draftSecond;
    private int draftValue;
    private volatile int generation;
    private final Runnable tick=new Runnable(){public void run(){if(active){refresh();main.postDelayed(this,60000-System.currentTimeMillis()%60000);}}};
    private final Runnable dailyQuoteChanged=()->refreshQuote(false);
    private final BroadcastReceiver changes=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(Intent.ACTION_TIME_TICK.equals(i.getAction()))refreshQuote(false);else if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))header.clockActive(false);else{header.clockActive(active&&hasWindowFocus());refresh();refreshQuote(true);}}};
    private final Runnable contentChanged=this::refresh;
    private static final String[] CONTENT_PREFERENCES={"desktop-settings","dock","home-order","child-mode","boot-app"};
    HomePreviewView(ManagementUi owner,boolean chinese,boolean fixedGreeting){
        super(owner);Context context=owner;this.chinese=chinese;this.fixedGreeting=fixedGreeting;cache=HomePreviewCache.get(context);setTag("home-preview");setFocusable(false);setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);androidx.core.view.ViewCompat.setImportantForAccessibility(this,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);setClipChildren(true);
        scene=new FrameLayout(context);scene.setPivotX(0);scene.setPivotY(0);scene.setBackgroundColor(Color.BLACK);addView(scene,new FrameLayout.LayoutParams(SCENE_WIDTH,SCENE_HEIGHT));
        startupCover=new View(context);startupCover.setBackgroundColor(Color.BLACK);addView(startupCover,new FrameLayout.LayoutParams(-1,-1));
        backgrounds=new WallpaperController(owner,scene,1,chinese,true);backgrounds.observeDock(this::invalidateDock);
        typeface=!chinese?HomeHeaderView.outfitTypeface(context):Typeface.create("sans-serif",Typeface.NORMAL);
        header=new HomeHeaderView(context,1,chinese,typeface);scene.addView(header,new FrameLayout.LayoutParams(-1,-1));header.buttonBackdrop(backgrounds,scene);
        backgrounds.observeBackdrop(()->header.movie(backgrounds.displayedMovie()));
        title=new TextView(context);title.setTextColor(UiPalette.TEXT);title.setShadowLayer(3,0,1,UiPalette.INK);title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,40);title.setIncludeFontPadding(false);title.setGravity(Gravity.BOTTOM|Gravity.START);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);place(title,820,DockLayout.FEATURED_TITLE_HEIGHT,50,0);
        band=new FrameLayout(context);band.setClipChildren(false);place(band,864,114,48,386);
        grid=new FrameLayout(context);grid.setClipChildren(false);place(grid,864,540,48,0);refresh();HomeActivity.seedPreviewBackground(backgrounds);
        loadLocalScene();getViewTreeObserver().addOnPreDrawListener(firstFrame);
    }
    // Reveal the scene only after its local content and background effects have a complete first frame.
    private final ViewTreeObserver.OnPreDrawListener firstFrame=this::prepareFirstFrame;
    private boolean prepareFirstFrame(){
        if(destroyed||!isShown()){revealPreview();return true;}
        loadLocalScene();
        boolean ready=((applied!=null&&applied.key.equals(sceneKey()))||failedKey!=null)&&backgrounds.previewCoverReady();
        if(!ready){
            // Keep warm-up draws behind a local cover; a transparent window can
            // lose focus and prevent the preview's GPU surface from becoming ready.
            startupCover.setVisibility(VISIBLE);
            return true;
        }
        revealPreview();getViewTreeObserver().removeOnPreDrawListener(firstFrame);firstFrameComplete=true;Runnable complete=firstFrameReady;firstFrameReady=null;if(complete!=null)complete.run();return true;
    }
    private void revealPreview(){startupCover.setVisibility(GONE);}
    Bitmap staticWeatherCover(){
        if(!firstFrameComplete||backgrounds.staticWeatherKey().isEmpty()||scene.getWidth()<1)return null;
        try{return WallpaperBlur.snapshot(480,270,null,scene);}
        catch(RuntimeException|OutOfMemoryError unavailable){return null;}
    }
    private void place(View v,int width,int height,int x,int y){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(width,height);p.leftMargin=x;p.topMargin=y;scene.addView(v,p);}
    private void invalidateDock(){if(header!=null)header.invalidateButtonBackdrops();
        if(grid!=null)for(int i=0;i<grid.getChildCount();i++){ViewGroup tile=(ViewGroup)grid.getChildAt(i);if(tile.getChildCount()>1)tile.getChildAt(1).invalidate();}
        if(band!=null){band.invalidate();for(int i=0;i<band.getChildCount();i++)band.getChildAt(i).invalidate();}}
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(header!=null)header.clockActive(active&&focused);if(backgrounds!=null&&active){if(focused){backgrounds.resume();refresh();}else{sync.invalidate();backgrounds.pause();backgrounds.hidden();}}}
    private void refreshQuote(boolean retry){if(header!=null)header.refreshQuote(active&&!secondScreen&&isShown()&&hasWindowFocus(),retry);}
    void observeMessages(WallpaperController.Message listener){backgrounds.observeMessages(listener);}
    void observePoster(Runnable listener){backgrounds.observePoster(listener);}
    HolidayOverlay holidayLayer(){
        HolidayOverlay layer=new HolidayOverlay(getContext(),header);
        scene.addView(layer,new FrameLayout.LayoutParams(-1,-1));
        return layer;
    }
    void observeDockLayout(Runnable listener){dockLayoutChanged=listener;listener.run();}
    void showDockSlots(boolean visible){
        if(dockSlots==visible)return;
        dockSlots=visible;
        if(applied!=null)renderAppearance(applied);
    }
    HomePreviewCache.Scene dockScene(){return applied;}
    int availablePinnedCount(){return applied==null?-1:applied.ids.size();}
    int maximumDockScale(){
        DesktopSettingsStore settings=new DesktopSettingsStore(getContext());int count=applied==null?0:Math.min(applied.art.size(),number(settings,"dock-limit"));
        return DockLayout.maximumScale(count,string(settings,"icon-shape"),string(settings,"app-title-position"));
    }
    @Override protected void onMeasure(int width,int height){
        int w=MeasureSpec.getSize(width);
        int h=Math.round(w*(float)SCENE_HEIGHT/SCENE_WIDTH);
        setMeasuredDimension(w,h);
        scene.measure(MeasureSpec.makeMeasureSpec(SCENE_WIDTH,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(SCENE_HEIGHT,MeasureSpec.EXACTLY));
        startupCover.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        float scale=w/(float)SCENE_WIDTH;
        scene.setScaleX(scale);
        scene.setScaleY(scale);
    }
    void refresh(){
        DesktopSettingsStore settings=new DesktopSettingsStore(getContext());
        WallpaperCatalog media=WallpaperStore.get(getContext()).snapshot();backgrounds.previewWallpaper(mediaPreview==null?media.current:mediaPreview,mediaPreview==null?media.weather:previewWeather,mediaPreview==null?media.weatherDayNight:previewDayNight,mediaPreview==null?!media.sound||media.rotating||media.weather:previewMuted);
        Object mode=appearancePreview.get("home-blur-mode");backgrounds.previewProgressive(!secondScreen&&"progressive".equals(mode==null?settings.homeBlurMode():mode));
        int blur=effect(settings,Range.BLUR),brightness=effect(settings,Range.BRIGHTNESS),fade=effect(settings,Range.FADE);
        backgrounds.setDesktopEffects(blur,brightness,fade);
        header.setVisibility(secondScreen?GONE:VISIBLE);grid.setVisibility(secondScreen?VISIBLE:GONE);
        for(int i=0;i<grid.getChildCount();i++)((ViewGroup)grid.getChildAt(i)).getChildAt(1).setVisibility(settings.showAllAppsNames()?VISIBLE:GONE);
        band.setVisibility(!secondScreen&&settings.showHomeApps()?VISIBLE:GONE);
        updateTopShelfDemo(settings);
        if(applied!=null)renderAppearance(applied);
        header.previewWeather(mediaPreview==null?media.weather:previewWeather);
        header.previewLayout((String)appearancePreview.get(Option.LAYOUT.key));
        header.previewInfo((String)appearancePreview.get("home-info"),(String)appearancePreview.get(Option.DAYS.key));
        header.previewClock((String)appearancePreview.get(Option.TIME.key),(String)appearancePreview.get(Option.DATE.key));
        header.previewControlVisibility((String)appearancePreview.get("quick-control-visibility"));header.updateClock(fixedGreeting);WeatherStore weather=new WeatherStore(getContext());WeatherData data=weather.enabled()?weather.cached(chinese):null;header.weather(data!=null&&data.usable(System.currentTimeMillis())?data:null);header.movie(backgrounds.displayedMovie());refreshQuote(false);
        android.net.ConnectivityManager manager=(android.net.ConnectivityManager)getContext().getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);android.net.NetworkInfo network=manager==null?null:manager.getActiveNetworkInfo();
        TextView pill=null;for(int i=0;i<header.buttonIds.size();i++)if("network".equals(header.buttonIds.get(i)))pill=header.pills.get(i);if(pill!=null){boolean connected=network!=null&&network.isConnected();int icon=R.drawable.ic_wifi_off;String label=chinese?"Wi-Fi 未连接":"Wi-Fi offline";
        if(connected){if(network.getType()==ConnectivityManager.TYPE_ETHERNET){icon=R.drawable.ic_ethernet;label=chinese?"有线网络":"Ethernet";}else{icon=R.drawable.ic_wifi;label=chinese?"Wi-Fi 已连接":"Wi-Fi connected";
            try{WifiManager wifi=(WifiManager)getContext().getApplicationContext().getSystemService(Context.WIFI_SERVICE);String ssid=wifi==null?null:wifi.getConnectionInfo().getSSID();if(ssid!=null&&!"<unknown ssid>".equals(ssid))label=ssid.replace("\"","");}catch(SecurityException ignored){}
        }}pill.setContentDescription(label);header.setPillIcon(pill,icon);}
        if(active&&getWidth()>0){loadLocalScene();updateSync(settings,media,blur,brightness,fade);}
    }
    private void updateSync(DesktopSettingsStore settings,WallpaperCatalog media,int blur,int brightness,int fade){
        Map<String,Object> values=new HashMap<>(getContext().getSharedPreferences("desktop-settings",0).getAll());
        for(String key:new String[]{"icon-shape","dock-scale","dock-limit",DesktopSettingsStore.SECOND_COLUMNS,"dock-magnification","home-blur-mode","home-wallpaper-blur","home-wallpaper-brightness","home-wallpaper-fade","second-wallpaper-blur","second-wallpaper-brightness","second-wallpaper-fade","key-sounds","key-sound-theme"})values.remove(key);
        String weatherKey=backgrounds.settingsWeatherKey();
        Object key=Arrays.asList(sceneKey(),getWidth(),secondScreen,values,weatherKey,appearancePreview.get("quick-control-visibility"),string(settings,"icon-shape"),number(settings,"dock-limit"),number(settings,DesktopSettingsStore.SECOND_COLUMNS),number(settings,"dock-scale"),number(settings,"dock-magnification"),
            appearancePreview.containsKey("home-blur-mode")?appearancePreview.get("home-blur-mode"):settings.homeBlurMode(),blur,brightness,fade,mediaPreview==null?media.current:mediaPreview,mediaPreview==null?media.weather:previewWeather,mediaPreview==null?media.weatherDayNight:previewDayNight,new WeatherStore(getContext()).enabled());
        long before=sync.request(),request=sync.begin(key,PreviewSyncState.LOCAL|PreviewSyncState.BACKGROUND);
        ManagementUi owner=(ManagementUi)getContext();
        if(before!=request)backgrounds.awaitPreview(request,(operation,error)->{
            if(error.isEmpty()){
                backgroundReady=operation;
                sync.ready(operation,PreviewSyncState.BACKGROUND);
                owner.updateWeatherBackdrop(backgrounds,weatherKey);
            }else sync.failed(operation,error);
        });
        owner.updateWeatherBackdrop(backgrounds,backgroundReady==request?weatherKey:null);
        if(failedKey!=null&&failedKey.equals(sceneKey()))sync.failed(request,chinese?"桌面预览无法读取":"Unable to load desktop preview");
        else if(applied!=null&&applied.key.equals(sceneKey())){sync.ready(request,PreviewSyncState.LOCAL);}
    }
    void showSecondScreen(boolean second){
        if(secondScreen==second)return;
        secondScreen=second;backgrounds.previewFinish();refresh();
        backgrounds.interaction();
    }
    private int effect(DesktopSettingsStore settings,Range range){return secondScreen==draftSecond&&range.key.equals(draftProperty)?draftValue:settings.adjustment(secondScreen,range);}
    void previewEffect(boolean second,String property,int value){draftSecond=second;draftProperty=property;draftValue=value;refresh();if("fade".equals(property))fadeIn(value);}
    void clearEffectPreview(){draftProperty=null;backgrounds.previewFinish();refresh();}
    void reloadScene(){if(active&&getWidth()>0)loadLocalScene();}
    void resume(){PhoneSettingsSession.get(getContext()).observeConfiguration(contentChanged);if(active)return;active=true;DailyQuote.get(getContext()).observe(dailyQuoteChanged);header.clockActive(hasWindowFocus());backgrounds.resume();IntentFilter filter=new IntentFilter(Intent.ACTION_TIME_CHANGED);filter.addAction(Intent.ACTION_TIME_TICK);filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);filter.addAction(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);filter.addAction(ConnectivityManager.CONNECTIVITY_ACTION);getContext().registerReceiver(changes,filter);cache.listen(contentChanged);for(String name:CONTENT_PREFERENCES)getContext().getSharedPreferences(name,0).registerOnSharedPreferenceChangeListener(this);tick.run();}
    void pause(){revealPreview();PhoneSettingsSession.get(getContext()).forgetConfiguration(contentChanged);if(!active)return;active=false;DailyQuote.get(getContext()).forget(dailyQuoteChanged);header.clockActive(false);sync.invalidate();backgrounds.pause();backgrounds.hidden();backgrounds.previewFinish();++generation;pendingKey=null;failedKey=null;getContext().unregisterReceiver(changes);cache.unlisten(contentChanged);for(String name:CONTENT_PREFERENCES)getContext().getSharedPreferences(name,0).unregisterOnSharedPreferenceChangeListener(this);main.removeCallbacks(tick);main.removeCallbacks(contentChanged);}
    @Override public void onSharedPreferenceChanged(SharedPreferences preferences,String key){main.removeCallbacks(contentChanged);main.post(contentChanged);}
    void fadeIn(int millis){if(active)backgrounds.previewFade(millis);}
    void destroy(){destroyed=true;firstFrameReady=null;revealPreview();getViewTreeObserver().removeOnPreDrawListener(firstFrame);pause();backgrounds.destroy();++generation;worker.shutdownNow();applied=null;band.removeAllViews();grid.removeAllViews();}
    private boolean recentApps(DesktopSettingsStore settings){
        Object order=appearancePreview.get(Toggle.RECENT.key);
        return order==null?settings.recentApps():"recent".equals(order);
    }
    private HomePreviewCache.Key sceneKey(){
        HomePreviewCache.Key key=HomePreviewCache.Key.read(getContext(),chinese,cache.packages());DesktopSettingsStore settings=new DesktopSettingsStore(getContext());
        String context="";
        String shape=string(settings,"icon-shape");
        if(!shape.equals(settings.iconShape()))context+=":icon-shape:"+shape;
        int limit=number(settings,"dock-limit");
        if(limit!=settings.appearance("dock-limit"))context+=":dock-limit:"+limit;
        int columns=number(settings,DesktopSettingsStore.SECOND_COLUMNS);
        if(columns!=settings.appearance(DesktopSettingsStore.SECOND_COLUMNS))context+=":second-columns:"+columns;
        boolean recent=recentApps(settings);
        if(recent!=settings.recentApps())context+=":recent-apps:"+recent;
        return context.isEmpty()?key:new HomePreviewCache.Key(key.apps,key.wallpaper,key.configuration,context);
    }
    private void loadLocalScene(){
        final HomePreviewCache.Key key=sceneKey();final Context context=getContext().getApplicationContext();
        DesktopSettingsStore settings=new DesktopSettingsStore(context);final String shape=string(settings,"icon-shape");
        final int dockLimit=number(settings,"dock-limit"),columns=number(settings,DesktopSettingsStore.SECOND_COLUMNS);
        final boolean recent=recentApps(settings);
        // Reuse the live grid only when its sort order and visible apps match the preview.
        boolean draftGrid=recent!=settings.recentApps()
                ||settings.showHomeApps()&&settings.hideHomeAppsOnSecondScreen()&&dockLimit!=settings.appearance("dock-limit");
        if(applied!=null&&applied.key.equals(key)){if(pendingKey!=null){++generation;pendingKey=null;}return;}
        HomePreviewCache.Scene saved=cache.scene(),previous=applied!=null?applied:saved;
        HomePreviewCache.Scene local=previous!=null&&previous.key.sameApps(key)?new HomePreviewCache.Scene(key,previous.art,previous.names,previous.gridArt,previous.gridNames,previous.ids,previous.gridIds):draftGrid?null:HomeActivity.previewScene(key,columns,shape);
        if(local!=null){if(DiagnosticProbe.allow("preview.cache",2000))DiagnosticLog.info("preview.cache","hit=true");++generation;pendingKey=null;failedKey=null;cache.save(local,cache.generation());applyLocalScene(local);return;}
        if(key.equals(failedKey)||key.equals(pendingKey))return;
        final int request=++generation;final long cacheGeneration=cache.generation();pendingKey=key;failedKey=null;
        worker.execute(()->{
            try{
                if(request!=generation)return;
                ArrayList<String> packages=new DockStore(context).load();
                List<Bitmap> art=new ArrayList<>(),gridArt=new ArrayList<>();List<String> names=new ArrayList<>(),gridNames=new ArrayList<>(),ids=new ArrayList<>(),gridIds=new ArrayList<>();
                ArrayList<HomeAppCatalog.Entry> catalogApps=new HomeAppCatalog(context).desktop(packages);Map<String,Bitmap> artwork=new HashMap<>();
                for(String pkg:packages)for(HomeAppCatalog.Entry app:catalogApps)if(pkg.equals(app.id)){ids.add(pkg);names.add(app.label);Bitmap image=previewEntry(context,app,shape);art.add(image);artwork.put(pkg,image);break;}
                List<String> order=RecentApps.first(context,new HomeOrderStore(context).load(),recent);
                ArrayList<String> orderedIds=HomeOrderStore.project(order,HomeAppCatalog.gridIds(catalogApps));
                orderedIds=HomeAppCatalog.gridIds(orderedIds,packages,dockLimit,settings.showHomeApps(),settings.hideHomeAppsOnSecondScreen());
                for(String id:previewGridIds(orderedIds,columns,shape))for(HomeAppCatalog.Entry app:catalogApps)if(id.equals(app.id)){
                    gridIds.add(id);gridNames.add(app.label);Bitmap image=artwork.get(id);gridArt.add(image!=null?image:previewEntry(context,app,shape));break;
                }
                HomePreviewCache.Scene ready=new HomePreviewCache.Scene(key,art,names,gridArt,gridNames,ids,gridIds);main.post(()->{
                    if(destroyed||request!=generation){if(DiagnosticProbe.allow("preview.stale",2000))DiagnosticLog.info("preview.stale","reason=superseded");return;}
                    pendingKey=null;if(!key.equals(sceneKey())){loadLocalScene();return;}
                    cache.save(ready,cacheGeneration);applyLocalScene(ready);
                });
            }catch(RuntimeException|OutOfMemoryError failure){if(failure instanceof OutOfMemoryError)cache.clear();DiagnosticLog.error("home.preview.load_failed",failure);main.post(()->{if(request==generation&&!destroyed){pendingKey=null;failedKey=key;sync.failed(sync.request(),chinese?"桌面预览无法读取":"Unable to load desktop preview");invalidate();}});}
        });
    }
    private static Bitmap previewEntry(Context context,HomeAppCatalog.Entry entry,String shape){
        if(AppFolderStore.isFolder(entry.id)){
            Bitmap folder=AppFolderArtwork.forId(context,entry.id,AppFolderArtwork.Shape.from(shape));
            if(folder!=null)return folder;
        }
        return entry.info==null?HomeEntryArtwork.render(context,entry.label,entry.id):previewArtwork(context,entry,!"rectangle".equals(shape));
    }
    private static Bitmap previewArtwork(Context context,HomeAppCatalog.Entry app,boolean useIcon){
        Bitmap shared=HomeActivity.previewArtwork(context,app.id,useIcon);
        if(shared!=null)return shared;
        Bitmap image=AppArtwork.load(context,app.info,0L,useIcon);
        return AppArtwork.displayedAsContain(context,app.id)?AppArtwork.desktopCover(context,app.id,image):image;
    }
    static List<String> previewGridIds(List<String> ordered,int columns,String shape){
        float stride=HomeActivity.gridRowStride(HomeActivity.gridArtworkHeight(columns,shape));
        int rows=(int)Math.ceil((SCENE_HEIGHT-HomeActivity.APP_TOP)/stride);
        return ordered.subList(0,Math.min(ordered.size(),columns*rows));
    }
    private void applyLocalScene(HomePreviewCache.Scene ready){
        applied=ready;appliedShape=string(new DesktopSettingsStore(getContext()),"icon-shape");band.removeAllViews();
        title.setText(ready.names.isEmpty()?chinese?"添加常用应用":"Add favorite apps":ready.names.get(0));
        backgrounds.setThemeColor(ready.art.isEmpty()?UiPalette.FAINT:HomeActivity.sampleColor(ready.art.get(0)));
        appearanceSignature="";refresh();backgrounds.interaction();
    }
    void previewAppearance(String key,Object value){
        if(GlassStyle.KEY.equals(key)){previewGlass(GlassStyle.Mode.find(value));return;}
        appearancePreview.put(key,value);refresh();
    }
    void clearAppearancePreview(String key){
        if(GlassStyle.KEY.equals(key)){previewGlass(null);return;}
        if(appearancePreview.remove(key)!=null)refresh();
    }
    private void previewGlass(GlassStyle.Mode draft){
        if(glassPreview==draft)return;
        glassPreview=draft;
        backgrounds.previewGlass(draft);
        header.previewGlass(draft);
        for(int i=0;i<band.getChildCount();i++){
            View child=band.getChildAt(i);
            previewGlass(child,draft);
        }
        invalidateDock();
    }
    private static void previewGlass(View view,GlassStyle.Mode draft){
        if(view.getBackground() instanceof DockBackdropDrawable)((DockBackdropDrawable)view.getBackground()).previewGlass(draft);
    }
    void topShelfDemo(boolean enabled){
        if(shelfDemo==enabled)return;
        shelfDemo=enabled;
        refresh();
    }
    private void updateTopShelfDemo(DesktopSettingsStore settings){
        boolean show=active&&shelfDemo&&!secondScreen&&settings.topShelf();
        if(show&&shelfSample==null&&!shelfLoading){
            shelfLoading=true;
            Context context=getContext().getApplicationContext();
            worker.execute(()->{
                TopShelfContent.Card card=null;
                try{card=TopShelfContent.demo(context,chinese);}
                catch(java.io.IOException|RuntimeException|OutOfMemoryError error){DiagnosticLog.info("home.top_shelf.demo","unavailable");}
                TopShelfContent.Card loaded=card;
                main.post(()->{if(!destroyed){shelfSample=loaded;if(loaded!=null)refresh();}});
            });
        }
        TopShelfContent.Card card=show?shelfSample:null;
        if(header.hasTopShelf()!=(card!=null)){
            header.topShelf(card);
            backgrounds.topShelf(card==null?null:card.image);
            appearanceSignature="";
        }
    }
    void demoDock(boolean enabled){if(dockDemo!=enabled){dockDemo=enabled;refresh();}}
    private int number(DesktopSettingsStore settings,String key){Object value=appearancePreview.get(key);return value instanceof Integer?(Integer)value:settings.appearance(key);}
    private String string(DesktopSettingsStore settings,String key){Object value=appearancePreview.get(key);return value instanceof String?(String)value:"app-title-position".equals(key)?settings.appTitlePosition():settings.iconShape();}
    private void renderAppearance(HomePreviewCache.Scene ready){
        DesktopSettingsStore settings=new DesktopSettingsStore(getContext());String shape=string(settings,"icon-shape");int limit=number(settings,"dock-limit"),columns=number(settings,DesktopSettingsStore.SECOND_COLUMNS);
        // Leave the previous scene intact until its replacement artwork is ready.
        if(!shape.equals(appliedShape))return;
        String titlePosition=string(settings,"app-title-position");boolean above="top-left".equals(titlePosition)&&!ready.names.isEmpty(),below="below".equals(titlePosition);
        Object focusStyle=appearancePreview.get(DesktopSettingsStore.APP_FOCUS_STYLE);
        boolean outline=DesktopSettingsStore.FOCUS_OUTLINE.equals(focusStyle==null?settings.appFocusStyle():focusStyle);
        title.setVisibility(!secondScreen&&settings.showHomeApps()&&above&&!header.hasTopShelf()?VISIBLE:GONE);
        String key=shape+limit+":"+columns+titlePosition+number(settings,"dock-scale")+":"+number(settings,"dock-magnification")+":"+settings.dockMagnify()+settings.showDockBackground()+backgrounds.liquidDesktop()+dockDemo+dockSlots+settings.showAllAppsNames()+settings.showHomeApps()+outline+":"+secondScreen;if(key.equals(appearanceSignature))return;appearanceSignature=key;
        band.removeAllViews();
        boolean empty=ready.art.isEmpty()&&!dockSlots;
        int shown=Math.min(ready.art.size(),limit),count=dockSlots?limit:empty?1:shown;
        int active=dockDemo&&shown>0?(shown-1)/2:-1;
        DockLayout geometry=empty?DockLayout.empty(-1,number(settings,"dock-scale"),settings.dockMagnify(),number(settings,"dock-magnification")):DockLayout.create(count,active,shape,number(settings,"dock-scale"),settings.dockMagnify(),number(settings,"dock-magnification"),titlePosition);
        DockLayout reserved=empty?DockLayout.empty(0,number(settings,"dock-scale"),settings.dockMagnify(),number(settings,"dock-magnification")):DockLayout.create(count,0,shape,number(settings,"dock-scale"),settings.dockMagnify(),number(settings,"dock-magnification"),titlePosition);
        boolean panel=settings.showDockBackground();
        header.applicationAreaTop(header.hasTopShelf()?geometry.featuredTitleTop(panel):!settings.showHomeApps()?540:above?reserved.featuredTitleTop(panel):reserved.top);
        if(above){title.setText(ready.names.get(active>=0?active:0));FrameLayout.LayoutParams tp=(FrameLayout.LayoutParams)title.getLayoutParams();tp.topMargin=Math.round(geometry.featuredTitleTop(panel));title.setLayoutParams(tp);}
        int panelHeight=Math.round(geometry.height);
        int labelTop=Math.round(geometry.labelTop(panel,outline)-geometry.top);
        int labelHeight=Math.round(geometry.labelSize*1.4f);
        // Keep the name row inside the preview container, outside the glass.
        FrameLayout.LayoutParams bp=(FrameLayout.LayoutParams)band.getLayoutParams();
        bp.leftMargin=Math.round(geometry.left);bp.topMargin=Math.round(geometry.top);
        bp.width=Math.round(geometry.width);
        bp.height=below&&!empty?Math.max(panelHeight,labelTop+labelHeight):panelHeight;
        band.setLayoutParams(bp);
        if(!empty&&panel){
            View surface=new View(getContext());
            DockBackdropDrawable glass=DockBackdropDrawable.dock(backgrounds,surface,scene,1);
            glass.radiusPixels(geometry.radiusPixels(1,panelHeight));
            glass.previewGlass(glassPreview);
            surface.setBackgroundDrawable(glass);
            band.addView(surface,new FrameLayout.LayoutParams(-1,panelHeight));
        }
        for(int i=0;i<count;i++){
            boolean vacant=!empty&&i>=shown;
            FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(Math.round(geometry.cardWidth[i]),Math.round(geometry.cardHeight[i]));
            View card=empty?emptyCard():vacant?vacantCard(shape,cp.width,cp.height)
                    :artCard(ready.art.get(i),shape,ready.ids.get(i),outline&&i==Math.max(0,active));
            cp.leftMargin=Math.round(geometry.x[i]-geometry.left);cp.topMargin=Math.round(geometry.artworkTop(i,panel)-geometry.top);
            band.addView(card,cp);
            if(!empty&&below){
                TextView name=appName(vacant?(chinese?"待添加":"Add app"):ready.names.get(i),geometry.labelSize);
                FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(cp.width,labelHeight);
                lp.leftMargin=cp.leftMargin;lp.topMargin=labelTop;
                band.addView(name,lp);
            }
        }
        grid.removeAllViews();
        if(secondScreen)renderGrid(ready,columns,shape,outline,settings.showAllAppsNames());
        if(dockLayoutChanged!=null)dockLayoutChanged.run();
    }
    private void renderGrid(HomePreviewCache.Scene ready,int columns,String shape,boolean outline,boolean showNames){
        float cellWidth=HomeActivity.gridCellWidth(columns),cardWidth=HomeActivity.gridArtworkWidth(columns,shape);
        float cardHeight=HomeActivity.gridArtworkHeight(columns,shape),stride=HomeActivity.gridRowStride(cardHeight);
        float gridLabelGap=AppFocusOutline.labelGap(HomeActivity.APP_LABEL_GAP,outline);
        for(int i=0;i<ready.gridArt.size();i++){
            FrameLayout tile=new FrameLayout(getContext());
            tile.setClipChildren(false);
            ImageView card=artCard(ready.gridArt.get(i),shape,ready.gridIds.get(i),outline&&i==0);
            tile.addView(card,new FrameLayout.LayoutParams(Math.round(cardWidth),Math.round(cardHeight)));
            TextView name=appName(ready.gridNames.get(i),14);
            name.setVisibility(showNames?VISIBLE:GONE);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,(int)HomeActivity.APP_LABEL_HEIGHT);
            lp.topMargin=Math.round(cardHeight+gridLabelGap);
            tile.addView(name,lp);
            FrameLayout.LayoutParams position=new FrameLayout.LayoutParams(Math.round(cardWidth),Math.round(cardHeight+gridLabelGap+HomeActivity.APP_LABEL_HEIGHT));
            position.leftMargin=Math.round(i%columns*cellWidth+(cellWidth-cardWidth)/2);
            position.topMargin=Math.round(HomeActivity.APP_TOP+i/columns*stride);
            grid.addView(tile,position);
        }
    }
    private TextView appName(String value,float size){
        TextView label=new TextView(getContext());
        label.setText(value);
        label.setTextColor(UiPalette.TEXT);
        label.setShadowLayer(2.25f,0,1,UiPalette.INK);
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setIncludeFontPadding(false);
        return label;
    }
    private ImageView artCard(Bitmap art,String shape,String pkg,boolean outline){
        boolean circle="circle".equals(shape),folder=AppFolderStore.isFolder(pkg);
        AppFolderArtwork.Shape folderShape=folder?AppFolderArtwork.Shape.from(shape):null;
        ImageView image=outline?new ImageView(getContext()){
            private final RectF bounds=new RectF();
            @Override protected void onDraw(Canvas canvas){
                super.onDraw(canvas);
                if(folderShape!=null){
                    bounds.set(getDrawable().getBounds());
                    getImageMatrix().mapRect(bounds);
                    appFocusOutline.drawFolder(canvas,bounds,folderShape,1);
                    return;
                }
                bounds.set(0,0,getWidth(),getHeight());
                float radius=circle?Math.min(getWidth(),getHeight())/2f:SurfaceCorners.artworkRadius(getWidth(),getHeight());
                appFocusOutline.draw(canvas,bounds,radius,1);
            }
        }:new ImageView(getContext());
        if(folder){image.setImageBitmap(art);image.setScaleType(ImageView.ScaleType.FIT_CENTER);return image;}
        image.setImageDrawable(AppShapeDrawable.desktop(art,circle,AppArtwork.displayedAsContain(getContext(),pkg)));image.setScaleType(ImageView.ScaleType.FIT_XY);return image;}
    void previewBackground(String id,boolean weather,boolean dayNight,boolean muted){mediaPreview=id;previewWeather=weather;previewDayNight=dayNight;previewMuted=muted;refresh();}
    void clearBackgroundPreview(){mediaPreview=null;refresh();}
    private View vacantCard(String shape,int width,int height){
        GradientDrawable surface=SurfaceDrawable.iconSlot(shape);
        surface.setColor(0x30ffffff);surface.setStroke(2,0xd9ffffff,5,4);
        if("circle".equals(shape))surface.setShape(GradientDrawable.OVAL);
        else surface.setCornerRadius(SurfaceCorners.artworkRadius(width,height));
        TextView plus=new TextView(getContext());plus.setGravity(Gravity.CENTER);plus.setIncludeFontPadding(false);
        plus.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,height*.55f);
        plus.setText("+");plus.setTextColor(Color.WHITE);plus.setBackgroundDrawable(surface);
        plus.setContentDescription(chinese?"待添加":"Add app");
        return plus;
    }
    private View emptyCard(){ImageView card=new ImageView(getContext());card.setBackgroundDrawable(DockBackdropDrawable.emptyCard(backgrounds,card,scene,1));previewGlass(card,glassPreview);card.setImageDrawable(new AppShapeDrawable(HomeEntryArtwork.addFavorite(chinese?"添加常用应用":"Add favorite apps"),false));card.setScaleType(ImageView.ScaleType.FIT_XY);return card;}
}
