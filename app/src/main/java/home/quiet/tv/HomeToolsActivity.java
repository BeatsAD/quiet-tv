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
    private MemoPanel memos;
    private FileToolsSheet files;
    private BootToolsSheet boot;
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
    private HomeHeaderView quickHeader;
    private DesktopGuardSheet guard;
    private boolean headerFocus=true,quickNavigation;
    private int headerIndex;
    private boolean closing;
    private String mode="control",origin="";
    private final Runnable phoneChanged=this::refreshQuickHeader;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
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
        quickNavigation=saved==null?"control".equals(mode)&&origin.isEmpty():saved.getBoolean("quick-navigation");
        headerFocus=saved==null?false:saved.getBoolean("quick-header-focus",true);
        controls=new HomeQuickControlView(this,unit,chinese(),this,this::execute);stage.addView(controls,controls.position());controls.restore(saved);
        if(quickNavigation)createQuickHeader(saved);
        buttons=new HomeButtonEditor(this,PhoneSettingsSession.get(this)::configurationChanged,()->{if(!closing&&"buttons".equals(mode))finishButtons();});
        memos=new MemoPanel(this,()->controls.memoCount(memos.unfinished()),()->{if(!closing){if(returnToInline())return;mode="control";controls.setVisibility(View.VISIBLE);controls.reload();controls.focus("memoShortcut");}});
        files=new FileToolsSheet(this,()->{if(!closing){if(returnToInline())return;if("transfer".equals(getIntent().getStringExtra("home-button"))||"usb".equals(getIntent().getStringExtra("home-button"))){setResult(RESULT_OK,new Intent().putExtra("focus-button",origin));finish();}else{mode="control";controls.setVisibility(View.VISIBLE);controls.reload(origin);controls.focus(origin);}}});
        boot=new BootToolsSheet(this,()->{if(!closing){if(returnToInline())return;if("boot".equals(getIntent().getStringExtra("home-button"))){setResult(RESULT_OK,new Intent().putExtra("focus-button","boot"));finish();}else{mode="control";controls.setVisibility(View.VISIBLE);controls.reload("boot");controls.focus("boot");}}});
        sources=new SourceToolsSheet(this,()->{if(!closing){if(returnToInline())return;String direct=getIntent().getStringExtra("home-button");if("source".equals(direct)||"watchTv".equals(direct)){setResult(RESULT_OK,"source".equals(direct)?new Intent().putExtra("focus-button","source"):new Intent());finish();}else{mode="control";controls.setVisibility(View.VISIBLE);controls.reload("source");controls.focus("source");}}});
        guard=new DesktopGuardSheet(this,this::guardClosed);
        if(saved!=null&&saved.containsKey("desktop-guard")){controls.setVisibility(View.GONE);guard.restore(saved);}
        else if(saved!=null&&saved.containsKey("source-tools")){controls.setVisibility(View.GONE);mode="source";sources.restore(saved);}
        else if(saved!=null&&saved.containsKey("boot-tools")){controls.setVisibility(View.GONE);mode="boot";boot.restore(saved);}
        else if(saved!=null&&saved.containsKey("file-tools")){controls.setVisibility(View.GONE);mode="files";files.restore(saved);}
        else if(saved!=null&&saved.getBoolean("home-button-open")){controls.setVisibility(View.GONE);buttons.restore(saved);}
        else if(saved!=null&&saved.getBoolean("memos-open")){controls.setVisibility(View.GONE);memos.restoreState(saved);}
        else if("buttons".equals(mode)){controls.setVisibility(View.GONE);buttons.show(origin);}
        else{controls.reload();memos.refreshCount();if(getIntent().getBooleanExtra("inline-quick-origin",false))controls.setVisibility(View.GONE);if(saved==null){String first=origin;controls.post(()->{if(!first.isEmpty())execute(first);else if(!quickNavigation||!headerFocus)controls.focus(getIntent().getStringExtra("quick-focus"));});}}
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
    private void createQuickHeader(Bundle saved){
        quickHeader=new HomeHeaderView(this,unit,chinese(),Typeface.DEFAULT);
        quickHeader.getChildAt(0).setVisibility(View.GONE);
        quickHeader.buttonBackdrop((canvas,paint)->drawSheetBackdrop(canvas),stage);
        stage.addView(quickHeader,new FrameLayout.LayoutParams(-1,-1));
        int control=quickHeader.buttonIds.indexOf("control");if(control<0){stage.removeView(quickHeader);quickHeader=null;quickNavigation=false;return;}headerIndex=saved==null?control:saved.getInt("quick-header-index",control);
        headerIndex=Math.max(0,Math.min(headerIndex,quickHeader.buttonIds.size()-1));
        for(int i=0;i<quickHeader.pills.size();i++){final int index=i;TextView pill=quickHeader.pills.get(i);pill.setFocusable(true);pill.setFocusableInTouchMode(true);pill.setOnClickListener(v->{headerIndex=index;activateHeader();});pill.setOnFocusChangeListener((v,on)->{if(on){headerFocus=true;headerIndex=index;syncQuickHeader();}});if(i<quickHeader.buttonIds.size()&&"network".equals(quickHeader.buttonIds.get(i)))quickHeader.setPillIcon(pill,currentNetworkIcon());}
        if(headerFocus&&!"control".equals(quickHeader.buttonIds.get(headerIndex)))controls.setVisibility(View.GONE);
        HomeActivity.coverToolHeader(true);syncQuickHeader();if(headerFocus)quickHeader.post(()->focusHeader(headerIndex));
    }
    @Override public boolean quickPanelFocusAllowed(){return !quickNavigation||!headerFocus;}
    @Override public void quickContentReady(View content){contentReady("quick_controls",content);}
    @Override public SettingsSheetBackdrop quickBackdrop(View panel){return new SettingsSheetBackdrop(this,panel).translucentFallback().sourceState(backdropState);}
    private int currentNetworkIcon(){android.net.ConnectivityManager manager=(android.net.ConnectivityManager)getApplicationContext().getSystemService(CONNECTIVITY_SERVICE);android.net.NetworkInfo info=manager==null?null:manager.getActiveNetworkInfo();return info!=null&&info.isConnected()?(info.getType()==android.net.ConnectivityManager.TYPE_WIFI?R.drawable.ic_wifi:R.drawable.ic_ethernet):R.drawable.ic_wifi_off;}
    private void refreshQuickHeader(){if(quickHeader==null)return;quickHeader.refreshFolderShortcut();String previous=headerIndex<quickHeader.buttonIds.size()?quickHeader.buttonIds.get(headerIndex):"control";quickHeader.apply();quickHeader.getChildAt(0).setVisibility(View.GONE);int next=quickHeader.buttonIds.indexOf(previous);headerIndex=next>=0?next:Math.max(0,quickHeader.buttonIds.indexOf("control"));for(int i=0;i<quickHeader.buttonIds.size();i++)if("network".equals(quickHeader.buttonIds.get(i)))quickHeader.setPillIcon(quickHeader.pills.get(i),currentNetworkIcon());syncQuickHeader();if(headerFocus&&hasWindowFocus())focusHeader(headerIndex);}
    @Override public void quickPanelFocused(){if(headerFocus){headerFocus=false;syncQuickHeader();}}
    private void syncQuickHeader(){
        if(quickHeader==null)return;boolean shown="control".equals(mode)&&controls.getVisibility()==View.VISIBLE;
        for(int i=0;i<quickHeader.buttonIds.size();i++){boolean open=shown&&"control".equals(quickHeader.buttonIds.get(i));View pill=quickHeader.pills.get(i);pill.setSelected(open);pill.setActivated(headerFocus&&i==headerIndex);}
        quickHeader.controlVisibility();
    }
    private void focusHeader(int index){headerFocus=true;headerIndex=index;controls.cancelAdjustments();syncQuickHeader();quickHeader.pills.get(index).requestFocusFromTouch();}
    private void closeQuick(){setResult(RESULT_OK,new Intent().putExtra("focus-button","control"));finish();}
    private void closeToDock(){controls.cancelAdjustments();setResult(RESULT_OK,new Intent().putExtra("focus-dock",true));finish();}
    private void activateHeader(){String id=quickHeader.buttonIds.get(headerIndex);if("settings".equals(id))ManagementUi.performanceAction("header_settings");if("control".equals(id)){if(controls.getVisibility()==View.VISIBLE){closeQuick();return;}controls.setVisibility(View.VISIBLE);syncQuickHeader();}else if("settings".equals(id)){controls.cancelAdjustments();setResult(RESULT_OK,new Intent().putExtra("focus-button",id));startActivity(attachBackdrop(new Intent(this,DesktopSettingsActivity.class).putExtra("home-network-icon",getIntent().getIntExtra("home-network-icon",R.drawable.ic_wifi_off))));finish();}else{setResult(RESULT_OK,new Intent().putExtra("focus-button",id).putExtra("home-action",id));finish();}}
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        return KeyFeedback.dispatch(getWindow().getDecorView(),event,()->dispatchToolKey(event));
    }
    private boolean dispatchToolKey(KeyEvent event){
        if(quickHeader!=null&&"control".equals(mode)){
            int key=event.getKeyCode();boolean confirm=key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER;
            if(quickHeader.hasFocus()&&(confirm||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT||key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN)){
                if(confirm){
                    if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled()){
                        activateHeader();
                        KeyFeedback.confirm(this);
                    }
                    return true;
                }
                if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0){
                    if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){int next=Math.max(0,Math.min(quickHeader.buttonIds.size()-1,headerIndex+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1)));controls.setVisibility("control".equals(quickHeader.buttonIds.get(next))?View.VISIBLE:View.GONE);focusHeader(next);}
                    else if(key==KeyEvent.KEYCODE_DPAD_DOWN){if("control".equals(quickHeader.buttonIds.get(headerIndex))){headerFocus=false;controls.setVisibility(View.VISIBLE);syncQuickHeader();controls.focus(null);}else closeToDock();}
                }return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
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
        if(quickHeader!=null)quickHeader.invalidateButtonBackdrops();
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
                else if(!expected.equals(backdropWallpaperKey)){backdrop=null;backdropPreblurred=false;backdropKey=-1;backdropWallpaperKey=expected;refreshSheetBackdrops();if(quickHeader!=null)quickHeader.invalidateButtonBackdrops();}
            });
        });
    }
    @Override void drawSheetBackdrop(Canvas canvas){
        if(hasBackdrop()&&GlassStyle.get(this).rendering())canvas.drawBitmap(backdrop,null,new RectF(0,0,getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels),new Paint(3));else canvas.drawColor(0xcc202124);
    }
    private void finishButtons(){setResult(RESULT_OK,new Intent().putExtra("focus-button",buttons.focusId()));finish();}
    private void settings(int page){settings(page,"");}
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
        if("memoShortcut".equals(id)){controls.cancelAdjustments();controls.setVisibility(View.GONE);mode="memos";memos.show();return true;}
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
                else{WallpaperStore store=WallpaperStore.get(this);WallpaperCatalog state=store.snapshot();if(state.weather||state.rotating){feedback(state.weather?"天气联动保持静音":"轮换背景保持静音");return false;}store.sound(!state.sound);}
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
    @Override public QuickControlStore.Snapshot cachedShortcuts(){return new QuickControlStore(new File(getFilesDir(),"quick-controls")).cached();}
    @Override public void readShortcuts(HomeQuickControlView.Value<QuickControlStore.Snapshot> ready,HomeQuickControlView.Value<String> failed){
        worker.execute(()->{try{QuickControlStore.Snapshot snapshot=new QuickControlStore(new File(getFilesDir(),"quick-controls")).read();runOnUiThread(()->{if(!closing)ready.accept(snapshot);});}catch(IOException error){runOnUiThread(()->{if(!closing)failed.accept(error.getMessage());});}});
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(files!=null)files.activityResult(request,result,data);if(request==7204){headerFocus=false;controls.setVisibility(View.VISIBLE);syncQuickHeader();ensureBackdrop();controls.reload(origin);controls.focus(origin);}}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){super.onRequestPermissionsResult(request,permissions,results);if(files!=null)files.permissionResult(request);}
    @Override protected void onResume(){super.onResume();PhoneSettingsSession.get(this).observeConfiguration(phoneChanged);refreshQuickHeader();ensureBackdrop();if(controls!=null)controls.resume();if(files!=null)files.resume();if(boot!=null)boot.resume();if(sources!=null)sources.resume();if(guard!=null)guard.resume();}
    @Override protected void onPause(){PhoneSettingsSession.get(this).forgetConfiguration(phoneChanged);if(controls!=null)controls.pause();if(files!=null)files.pause();if(boot!=null)boot.pause();if(sources!=null)sources.pause();if(guard!=null)guard.pause();super.onPause();}
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putBoolean("quick-navigation",quickNavigation);state.putBoolean("quick-header-focus",headerFocus);state.putInt("quick-header-index",headerIndex);state.putString("home-tool-mode",mode);state.putString("home-tool-origin",origin);buttons.saveState(state);memos.saveState(state);controls.save(state);files.save(state);boot.save(state);sources.save(state);guard.save(state);}
    @Override public void handleBack(){if(controls!=null&&controls.cancelAdjustments())return;closeQuick();}
    @Override protected void onDestroy(){closing=true;if(quickNavigation)HomeActivity.coverToolHeader(false);if(controls!=null)controls.destroy();if(buttons!=null)buttons.destroy();if(memos!=null)memos.destroy();if(files!=null)files.destroy();if(boot!=null)boot.destroy();if(sources!=null)sources.destroy();if(guard!=null)guard.destroy();worker.shutdown();super.onDestroy();}
}
