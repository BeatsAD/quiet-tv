package home.quiet.tv;

import android.content.*;
import android.graphics.*;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.*;

/** A translucent HOME surface owns focus; closing it never revokes an approved phone. */
public final class HomeToolsActivity extends ManagementUi implements HomeQuickControlView.Host {
    static final int REQUEST=7203;
    private HomeQuickControlView controls;
    private HomeButtonEditor buttons;
    private FileToolsSheet files;
    private BootToolsSheet boot;
    private PowerTimerSheet timer;
    private Sheet shutdown;
    private final ManagementAdb.Listener powerChanged=()->{if(timer!=null)timer.refresh();};
    private SourceToolsSheet sources;
    // Retain the entry pixels while glass is off so open tool sheets can restore them.
    private Bitmap backdrop;
    private boolean backdropPreblurred;
    private long backdropKey=-1;
    private String backdropWallpaperKey="";
    private volatile int toolBackdropGeneration;
    private final SettingsSheetBackdrop.SourceState backdropState=new SettingsSheetBackdrop.SourceState(){
        @Override public boolean available(){return hasBackdrop();}
        @Override public boolean preblurred(){return backdropPreblurred;}
    };
    private DesktopGuardSheet guard;
    private boolean closing;
    private String mode="control",origin="";
    private final Runnable phoneChanged=powerChanged::changed;
    private final ExecutorService worker=home.quiet.tv.core.QuietExecutors.serial("quiet-home-tools-activity",30);
    @Override boolean unifiedSettings(){return true;}
    @Override boolean loadWallpaper(){return false;}
    @Override boolean managementChrome(){return false;}
    @Override boolean chinese(){return getIntent().getBooleanExtra("chinese",true);}
    @Override public void glassChanged(boolean samplingChanged){super.glassChanged(samplingChanged);if(samplingChanged)ensureBackdrop();if(stage!=null)stage.invalidate();}
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);stage.setBackgroundColor(Color.TRANSPARENT);
        backdropKey=getIntent().getLongExtra("backdrop-key",-1);
        backdrop=entryBackdrop();
        if(hasBackdrop()){
            backdropPreblurred=HomePreviewCache.get(this).settingsBackdropPreblurred(backdropKey);
            backdropWallpaperKey=currentWallpaperBackdropKey();
        }
        mode=saved==null?getIntent().getStringExtra("mode"):saved.getString("home-tool-mode");if(mode==null)mode="control";
        origin=saved==null?getIntent().getStringExtra("home-button"):saved.getString("home-tool-origin","");if(origin==null)origin="";
        controls=new HomeQuickControlView(this,unit,chinese(),this,this::execute);stage.addView(controls,controls.position());controls.restore(saved);
        buttons=new HomeButtonEditor(this,PhoneSettingsSession.get(this)::configurationChanged,()->{if(!closing&&"buttons".equals(mode))finishButtons();});
        files=new FileToolsSheet(this,()->{if(!closing){if(returnToInline())return;if("transfer".equals(getIntent().getStringExtra("home-button"))||"usb".equals(getIntent().getStringExtra("home-button"))){setResult(RESULT_OK,new Intent().putExtra("focus-button",origin));finish();}else{mode="control";controls.setVisibility(View.VISIBLE);controls.reload(origin);controls.focus(origin);}}});
        boot=new BootToolsSheet(this,()->{if(!closing){if(returnToInline())return;if("boot".equals(getIntent().getStringExtra("home-button"))){setResult(RESULT_OK,new Intent().putExtra("focus-button","boot"));finish();}else{mode="control";controls.setVisibility(View.VISIBLE);controls.reload("boot");controls.focus("boot");}}});
        sources=new SourceToolsSheet(this,()->{if(!closing){if(returnToInline())return;String direct=getIntent().getStringExtra("home-button");if("source".equals(direct)||"watchTv".equals(direct)){setResult(RESULT_OK,"source".equals(direct)?new Intent().putExtra("focus-button","source"):new Intent());finish();}else{mode="control";controls.setVisibility(View.VISIBLE);controls.reload("source");controls.focus("source");}}});
        guard=new DesktopGuardSheet(this,this::guardClosed);
        if(QuickControlStore.LEGACY_MEMO.equals(origin)){finish();return;}
        if(saved!=null&&saved.containsKey("desktop-guard")){controls.setVisibility(View.GONE);guard.restore(saved);}
        else if(saved!=null&&saved.containsKey("source-tools")){controls.setVisibility(View.GONE);mode="source";sources.restore(saved);}
        else if(saved!=null&&saved.containsKey("boot-tools")){controls.setVisibility(View.GONE);mode="boot";boot.restore(saved);}
        else if(saved!=null&&saved.containsKey("file-tools")){controls.setVisibility(View.GONE);mode="files";files.restore(saved);}
        else if(saved!=null&&saved.getBoolean("home-button-open")){controls.setVisibility(View.GONE);buttons.restore(saved);}
        else if(QuickControlStore.POWER_TIMER.equals(mode)||QuickControlStore.SHUTDOWN.equals(mode))showPower(mode);
        else if("buttons".equals(mode)){controls.setVisibility(View.GONE);buttons.show(origin);}
        else{controls.reload();if(getIntent().getBooleanExtra("inline-quick-origin",false))controls.setVisibility(View.GONE);if(saved==null){String first=origin;controls.post(()->{if(!first.isEmpty())execute(first);else controls.focus(getIntent().getStringExtra("quick-focus"));});}}
    }
    private boolean returnToInline(){if(!getIntent().getBooleanExtra("inline-quick-origin",false))return false;finish();return true;}
    private void guardClosed(){
        if(closing)return;
        boolean inline=getIntent().getBooleanExtra("inline-quick-origin",false);
        if(inline||QuickControlStore.GUARD.equals(getIntent().getStringExtra("home-button"))){
            Intent result=new Intent().putExtra("focus-button",inline?"control":QuickControlStore.GUARD);
            if(inline)result.putExtra("quick-return",QuickControlStore.GUARD);
            setResult(RESULT_OK,result);finish();return;
        }
        controls.setVisibility(View.VISIBLE);controls.reload(QuickControlStore.GUARD);
    }
    // HOME owns the header and its focus. Standalone tools only own the panel.
    @Override public boolean quickPanelFocusAllowed(){return true;}
    @Override public void quickPanelFocused(){}
    @Override public void quickContentReady(View content){contentReady("quick_controls",content);}
    @Override public SettingsSheetBackdrop quickBackdrop(View panel){return new SettingsSheetBackdrop(this,panel).translucentFallback().sourceState(backdropState);}
    private boolean hasBackdrop(){return backdrop!=null&&!backdrop.isRecycled();}
    private Intent attachBackdrop(Intent intent){
        if(!hasBackdrop()||!GlassStyle.get(this).rendering())return intent;
        HomePreviewCache cache=HomePreviewCache.get(this);
        if(backdropKey<0||cache.settingsBackdrop(backdropKey)!=backdrop)backdropKey=cache.keepSettingsBackdrop(backdrop,backdropPreblurred);
        return intent.putExtra("backdrop-key",backdropKey);
    }
    private String currentWallpaperBackdropKey(){
        WallpaperStore store=WallpaperStore.get(this);WallpaperCatalog state=store.snapshot();
        String staticKey=HomeActivity.staticWeatherPreviewKey();
        if(state.weather&&!staticKey.isEmpty())return "static-weather:"+staticKey;
        if(state.weather&&"weather".equals(WeatherWallpaperMode.selected(this))){
            WeatherData data=new WeatherStore(this).cached(chinese());
            return "weather:"+state.weatherDayNight+":"+new WeatherStore(this).key(chinese())+":"+(data==null?0:data.fetchedAt)+":"+state.weatherDayNight+":"+(data!=null&&data.usable(System.currentTimeMillis()));
        }
        String id=state.current;
        if(WallpaperCatalog.DAILY.equals(id)&&!store.cached(state.dailyImages.get(state.dailySource)))id=state.dailyFallback();
        return id+":"+store.imageKey(id);
    }
    private void applyBackdrop(Bitmap image,boolean preblurred,String wallpaperKey){
        if(image==null||image.isRecycled())return;
        backdrop=image;backdropPreblurred=preblurred;backdropWallpaperKey=wallpaperKey;
        backdropKey=HomePreviewCache.get(this).keepSettingsBackdrop(image,preblurred);
        refreshSheetBackdrops();
    }
    private void ensureBackdrop(){
        final int generation=++toolBackdropGeneration;
        if(closing||!GlassStyle.get(this).rendering())return;
        String expected=currentWallpaperBackdropKey();
        if(hasBackdrop()&&expected.equals(backdropWallpaperKey))return;
        HomeActivity.LiveBackdrop live=HomeActivity.liveBackdrop(expected);
        if(live!=null){applyBackdrop(live.image,live.preblurred,expected);return;}
        final android.util.DisplayMetrics screen=getResources().getDisplayMetrics();
        worker.execute(()->{
            if(generation!=toolBackdropGeneration)return;
            Bitmap resolved=null;boolean preblurred=false;
            try{
                WallpaperStore store=WallpaperStore.get(this);WallpaperCatalog state=store.snapshot();
                String id=state.current;
                if(WallpaperCatalog.DAILY.equals(id)&&!store.cached(state.dailyImages.get(state.dailySource)))id=state.dailyFallback();
                String preparedKey=WallpaperBackdropCache.key(store,id,screen.widthPixels,screen.heightPixels);
                WallpaperBackdropCache.Picture prepared=WallpaperBackdropCache.prepared(preparedKey);
                if(prepared!=null){
                    if(prepared.blur!=null&&!prepared.blur.isRecycled()){resolved=prepared.blur;preblurred=true;}
                    else if(prepared.image!=null&&!prepared.image.isRecycled()){resolved=prepared.image;preblurred=false;}
                }
                if(resolved==null){
                    WallpaperBackdropCache.Picture disk=new WallpaperBackdropCache(this).read(preparedKey,true);
                    if(disk!=null){
                        if(disk.blur!=null&&!disk.blur.isRecycled()){resolved=disk.blur;preblurred=true;if(disk.image!=null&&disk.image!=disk.blur)disk.image.recycle();}
                        else if(disk.image!=null&&!disk.image.isRecycled()){resolved=disk.image;preblurred=false;}
                    }
                }
                if(resolved==null){
                    WallpaperCatalog.Entry entry=state.find(id);
                    if(entry!=null&&entry.video()&&entry.custom()&&!store.poster(id).isFile())entry=state.find(state.staticBeforeVideo);
                    if(entry!=null&&!WallpaperCatalog.DEFAULT.equals(entry.id)){
                        resolved=WallpaperImages.decode(this,store,entry,320,Math.max(1,Math.round(320f*screen.heightPixels/Math.max(1,screen.widthPixels))));
                        preblurred=false;
                    }
                }
            }catch(IOException|RuntimeException|OutOfMemoryError ignored){}
            Bitmap ready=resolved;boolean readyPreblurred=preblurred;
            runOnUiThread(()->{
                if(closing||isFinishing()||UiCompat.destroyed(this)||generation!=toolBackdropGeneration
                        ||!GlassStyle.get(this).rendering()||!expected.equals(currentWallpaperBackdropKey()))return;
                if(ready!=null)applyBackdrop(ready,readyPreblurred,expected);
                else if(!expected.equals(backdropWallpaperKey)){backdrop=null;backdropPreblurred=false;backdropKey=-1;backdropWallpaperKey=expected;refreshSheetBackdrops();}
            });
        });
    }
    @Override void drawSheetBackdrop(Canvas canvas){
        if(hasBackdrop()&&GlassStyle.get(this).rendering())canvas.drawBitmap(backdrop,null,new RectF(0,0,getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels),new Paint(3));else canvas.drawColor(0xcc202124);
    }
    private void finishButtons(){setResult(RESULT_OK,new Intent().putExtra("focus-button",buttons.focusId()));finish();}
    private void settings(int page,String selected){settings(page,selected,false);}
    private void settings(int page,String selected,boolean wallpaper){origin=wallpaper?"wallpaper":selected.isEmpty()?controls.focusId():selected;controls.cancelAdjustments();controls.setVisibility(View.GONE);startActivityForResult(attachBackdrop(new Intent(this,AppManagementActivity.class).putExtra("management-page",page).putExtra("quick-selected",selected).putExtra("desktop-background-entry",wallpaper).putExtra("desktop-clock-entry","clock".equals(origin))),7204);}
    private void execute(String id){
        if(executeControl(id))KeyFeedback.confirm(this);
    }
    private boolean executeControl(String id){
        origin=id;
        if(QuickControlStore.SETTINGS.equals(id)){controls.cancelAdjustments();controls.setVisibility(View.GONE);startActivityForResult(attachBackdrop(new Intent(this,DesktopSettingsActivity.class).putExtra("home-network-icon",getIntent().getIntExtra("home-network-icon",R.drawable.ic_wifi_off))),7204);return true;}
        if(QuickControlStore.GUARD.equals(id)){controls.cancelAdjustments();controls.setVisibility(View.GONE);guard.showShortcut();return true;}
        if(ShortcutFolder.bound(id)){setResult(RESULT_OK,new Intent().putExtra("home-action",id).putExtra("quick-origin",true));finish();return true;}
        if(QuickControlStore.range(id)){controls.beginRange(id);return false;}
        if("child".equals(id)||"apps".equals(id)||"clock".equals(id)||"weather".equals(id)){settings("child".equals(id)?SettingsPages.CHILD:"apps".equals(id)?SettingsPages.APPS:"weather".equals(id)?SettingsPages.WEATHER:SettingsPages.DESKTOP,id);return true;}
        if(QuickControlStore.POWER_TIMER.equals(id)||QuickControlStore.SHUTDOWN.equals(id)){showPower(id);return true;}
        if("transfer".equals(id)||"usb".equals(id)){
            controls.cancelAdjustments();controls.setVisibility(View.GONE);mode="files";
            if("usb".equals(id))files.showUsb(getIntent().getStringExtra("mounted-volume"));else files.show();
            return true;
        }
        if("wallpaper".equals(id)){settings(SettingsPages.DESKTOP,"",true);return true;}
        if("boot".equals(id)){controls.cancelAdjustments();controls.setVisibility(View.GONE);mode="boot";boot.show();return true;}
        if("source".equals(id)||"watchTv".equals(id)){controls.cancelAdjustments();controls.setVisibility(View.GONE);mode="source";sources.show();return true;}
        if("network".equals(id)||"bluetooth".equals(id)||"systemSettings".equals(id)){controls.cancelAdjustments();return new SystemSettingsRouter(this).open("network".equals(id)?Settings.ACTION_WIFI_SETTINGS:"bluetooth".equals(id)?Settings.ACTION_BLUETOOTH_SETTINGS:Settings.ACTION_SETTINGS);}
        if("original".equals(id)){controls.cancelAdjustments();new HomeProxy(this).original(this);return true;}
        if("keySounds".equals(id)||"mute".equals(id)){
            try{if("keySounds".equals(id)){DesktopSettingsStore store=new DesktopSettingsStore(this);store.savePhoneValue("key-sounds",!store.keySounds());}
                else new DesktopSettingsStore(this).toggleWallpaperSound();
                PhoneSettingsSession.get(this).configurationChanged();controls.refresh();
            }catch(IOException error){error(error.getMessage());return false;}
            return true;
        }
        if("screensaver".equals(id)){
            controls.cancelAdjustments();setResult(RESULT_OK,new Intent().putExtra("home-action",id).putExtra("quick-origin",true));finish();
            return true;
        }
        return false;
    }
    private void showPower(String id){
        mode=id;
        controls.cancelAdjustments();
        controls.setVisibility(View.GONE);
        if(QuickControlStore.SHUTDOWN.equals(id))shutdown=PowerTimerSheet.confirmShutdown(this,this::powerClosed);
        else{
            timer=new PowerTimerSheet(this,controls,this::powerClosed);
            ManagementAdb.get(this).addListener(powerChanged);
        }
    }
    private void powerClosed(){
        if(timer!=null)ManagementAdb.get(this).removeListener(powerChanged);
        timer=null;
        shutdown=null;
        if(closing||returnToInline())return;
        if(mode.equals(getIntent().getStringExtra("home-button"))){
            setResult(RESULT_OK,new Intent().putExtra("focus-button",mode));finish();return;
        }
        mode="control";
        controls.setVisibility(View.VISIBLE);
        controls.reload(origin);
        controls.focus(origin);
    }
    @Override public QuickControlStore.Snapshot cachedShortcuts(){return new QuickControlStore(new File(getFilesDir(),"quick-controls")).cached();}
    @Override public void readShortcuts(HomeQuickControlView.Value<QuickControlStore.Snapshot> ready,HomeQuickControlView.Value<String> failed){
        worker.execute(()->{try{QuickControlStore.Snapshot snapshot=new QuickControlStore(new File(getFilesDir(),"quick-controls")).read();runOnUiThread(()->{if(!closing)ready.accept(snapshot);});}catch(IOException error){runOnUiThread(()->{if(!closing)failed.accept(error.getMessage());});}});
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(files!=null)files.activityResult(request,result,data);if(request==7204){controls.setVisibility(View.VISIBLE);ensureBackdrop();controls.reload(origin);controls.focus(origin);}}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){super.onRequestPermissionsResult(request,permissions,results);if(files!=null)files.permissionResult(request);}
    @Override protected void onResume(){super.onResume();PhoneSettingsSession.get(this).observeConfiguration(phoneChanged);ensureBackdrop();if(controls!=null)controls.resume();if(files!=null)files.resume();if(boot!=null)boot.resume();if(sources!=null)sources.resume();if(guard!=null)guard.resume();}
    @Override protected void onPause(){PhoneSettingsSession.get(this).forgetConfiguration(phoneChanged);if(controls!=null)controls.pause();if(files!=null)files.pause();if(boot!=null)boot.pause();if(sources!=null)sources.pause();if(guard!=null)guard.pause();super.onPause();}
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putString("home-tool-mode",mode);state.putString("home-tool-origin",origin);buttons.saveState(state);controls.save(state);files.save(state);boot.save(state);sources.save(state);guard.save(state);}
    @Override public void handleBack(){if(controls!=null&&controls.cancelAdjustments())return;setResult(RESULT_OK,new Intent().putExtra("focus-button","control"));finish();}
    @Override protected void onDestroy(){closing=true;if(timer!=null)timer.dismiss();if(shutdown!=null)shutdown.dialog.dismiss();if(controls!=null)controls.destroy();if(buttons!=null)buttons.destroy();if(files!=null)files.destroy();if(boot!=null)boot.destroy();if(sources!=null)sources.destroy();if(guard!=null)guard.destroy();worker.shutdown();super.onDestroy();}
}
