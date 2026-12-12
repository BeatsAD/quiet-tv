package home.quiet.tv;

import static home.quiet.components.ComponentManifest.WEATHER_STATIC;
import home.quiet.components.ComponentRepository;

import android.os.Build;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.*;

/** Confirmed wallpaper choices apply immediately; focus previews remain temporary. */
final class DesktopWallpaperControls {
    interface Preview {void show(String id,boolean weather,boolean dayNight,boolean muted,String error);}
    private final AppManagementActivity ui;
    private final LinearLayout group;
    private final WallpaperStore store;
    private final DesktopMediaLibrary media;
    private final DailyWallpaperController daily;
    private final Preview preview;
    private final Runnable rewired;
    private final Runnable refreshDailyState=this::refreshDaily;
    private final Runnable dailyStateChanged=this::scheduleDailyRefresh;
    private final WeatherSettingsSheet weatherEditor;
    private DisplayAppearanceChoice modeChoice,sourceChoice,qualityChoice;
    private DesktopSettingsRow choose,dayNight,dailyDetails,movieInfo,homeQuote,forecast,city,source,sound,volume,component,staticComponent,intervalRow;
    private boolean componentsListening;
    private final home.quiet.components.ComponentRepository.Listener componentsChanged=this::refreshComponent;
    private TextView rotationNote,summary,summaryDetail;
    private LinearLayout weatherSummary;
    private WallpaperIntervalEditor intervalEditor;
    private ManagementUi.Sheet details;
    private TextView dailyStatus,dailySource,dailyTitle,dailyMetadata,dailyAttribution;
    private LinearLayout dailyPicture;
    private android.widget.ImageView movieLogo;
    private Button dailyRefresh;
    private String mode="",candidate="",focusedMode="",error="";
    private boolean expanded,followDayNight=true,touched,intervalOpen,busy,destroyed;
    private int generation;
    DesktopWallpaperControls(AppManagementActivity ui,LinearLayout group,DesktopMediaImportPanel importer,WeatherSettingsSheet weatherEditor,Preview preview,Runnable rewired){
        this.ui=ui;this.group=group;this.weatherEditor=weatherEditor;this.preview=preview;this.rewired=rewired;store=WallpaperStore.get(ui);
        daily=new DailyWallpaperController(ui,store,ui.chinese(),()->{refresh();dailyStatus();scene();ui.refreshBackdrop();});
        media=new DesktopMediaLibrary(ui,"wallpaper",importer,new DesktopMediaLibrary.Actions(){public String selected(){return candidate;}public boolean select(String id){if(busy)return false;candidate=id;mode="fixed";touched=true;error="";refresh();scene();return apply(true);}public void imported(String id,boolean apply)throws IOException{DesktopWallpaperControls.this.imported(id,apply);}public void removed(){reset();refresh();scene();ui.refreshBackdrop();choose.requestFocusFromTouch();}},rewired);
        reset();build();
    }
    private String tr(String zh,String en){return ui.tr(zh,en);}
    private void refreshDaily(){if(!destroyed)refresh();}
    private void scheduleDailyRefresh(){group.removeCallbacks(refreshDailyState);group.post(refreshDailyState);}
    private TextView note(String value){TextView text=ui.muted(value,11);QuickControlPreviewView.type(text,12.16f,19.456f,ui.unit,UiPalette.SECONDARY);if(Build.VERSION.SDK_INT>=28)text.setFallbackLineSpacing(false);text.setPadding(ui.px(10.56f),text.getPaddingTop()+ui.px(5.76f),ui.px(10.56f),text.getPaddingBottom()+ui.px(5.76f));return text;}
    private DesktopSettingsRow row(String title,String tag,Runnable action){DesktopSettingsRow item=new DesktopSettingsRow(ui,title,"",false);item.displayStyle();item.hideIcon();item.setTag(tag);item.setOnClickListener(v->{if(!busy)action.run();});group.addView(item,new LinearLayout.LayoutParams(-1,ui.px(42)));return item;}
    private String actualMode(WallpaperCatalog state){return state.weather&&WeatherWallpaperMode.supported(ui)?"weather":WallpaperCatalog.DAILY.equals(state.current)?"daily":state.rotating?"rotation":"fixed";}
    private void reset(){WallpaperCatalog state=store.snapshot();mode=actualMode(state);candidate=state.current;followDayNight=state.weatherDayNight;touched=false;error="";}
    private String staticFallback(WallpaperCatalog state,String id){WallpaperCatalog.Entry item=state.find(id);String next=item!=null&&item.video()?state.staticBeforeVideo:id;if(WallpaperCatalog.DAILY.equals(next))next=state.dailyFallback();return state.find(next)==null?WallpaperCatalog.DEFAULT:next;}
    private void mode(String value){
        if(busy)return;WallpaperCatalog state=store.snapshot();mode=value;focusedMode="";intervalOpen=false;touched=true;error="";
        if(value.equals("daily")){candidate=WallpaperCatalog.DAILY;expanded=false;}
        else if(value.equals("weather")){candidate=staticFallback(state,candidate);expanded=false;}
        else if(value.equals("fixed"))candidate=state.fixedCandidate(candidate);
        else if(WallpaperCatalog.DAILY.equals(candidate))candidate=staticFallback(state,candidate);
        if(value.equals("rotation")){WallpaperCatalog.Entry item=state.find(candidate);List<WallpaperCatalog.Entry> pool=item!=null&&item.video()?state.videos():state.pictures();if((WallpaperCatalog.DEFAULT.equals(candidate)||WallpaperCatalog.DAILY.equals(candidate))&&!pool.isEmpty())candidate=pool.get(0).id;}
        refresh();scene();
    }
    private void build(){
        boolean capable=WeatherWallpaperMode.supported(ui);String[] values=capable?new String[]{"fixed","rotation","daily","weather"}:new String[]{"fixed","rotation","daily"};String[] names=capable?new String[]{tr("固定一张","Fixed wallpaper"),tr("自动轮换","Automatic rotation"),tr("每日更新","Daily update"),tr("随天气变化","Follow weather")}:new String[]{tr("固定一张","Fixed wallpaper"),tr("自动轮换","Automatic rotation"),tr("每日更新","Daily update")};
        modeChoice=new DisplayAppearanceChoice(ui,"wall-mode",tr("切换方式","Switching mode"),values,names,new DisplayAppearanceChoice.Access(){public String read(){return mode;}public void save(String value)throws IOException{if(busy){++generation;busy=false;daily.cancel();}if(value.equals("weather")&&!WeatherWallpaperMode.ready(ui)){OptionalComponentsUi.missing(ui);return;}mode(value);apply();}},false,new DisplayAppearanceChoice.Preview(){public void value(String key,Object value){focusedMode=String.valueOf(value);scene();}public void clear(String key){focusedMode="";scene();}},rewired).twoColumns().errors(this::error);group.addView(modeChoice);
        if(WallpaperGpuSupport.available(ui)){
            component=row(OptionalComponentsUi.title(ui,"weather"),"wall-weather-component",()->ui.componentSettings("weather"));
            component.tail("arrow");
        }
        if(ComponentRepository.get(ui).reason(WEATHER_STATIC).isEmpty()){
            staticComponent=row(OptionalComponentsUi.title(ui,WEATHER_STATIC),"wall-static-weather-component",()->ui.componentSettings(WEATHER_STATIC));
            staticComponent.tail("arrow");
        }
        choose=row(tr("选择壁纸","Choose wallpaper"),"wall-picker",()->{expanded=!expanded;if(expanded)media.render();refresh();scene();});choose.tail("arrow");
        weatherSummary=ui.row();weatherSummary.setGravity(Gravity.CENTER_VERTICAL);weatherSummary.setPadding(ui.px(13.44f),ui.px(10.56f),ui.px(13.44f),ui.px(10.56f));ImageView weatherIcon=new ImageView(ui);weatherIcon.setImageDrawable(new QuickControlIcon("cloud-sun"));LinearLayout.LayoutParams iconPosition=new LinearLayout.LayoutParams(ui.px(18),ui.px(18));iconPosition.rightMargin=ui.px(9.6f);weatherSummary.addView(weatherIcon,iconPosition);LinearLayout weatherCopy=ui.column();summary=ui.label("",14);QuickControlPreviewView.type(summary,19.2f,26.88f,ui.unit,UiPalette.TEXT);QuickControlPreviewView.weight(summary,500);weatherCopy.addView(summary);summaryDetail=ui.muted("",10);QuickControlPreviewView.type(summaryDetail,13.056f,20.8896f,ui.unit,UiPalette.SECONDARY);LinearLayout.LayoutParams detailPosition=new LinearLayout.LayoutParams(-1,-2);detailPosition.topMargin=ui.px(2.4f);weatherCopy.addView(summaryDetail,detailPosition);weatherSummary.addView(weatherCopy,new LinearLayout.LayoutParams(0,-2,1));group.addView(weatherSummary);
        qualityChoice=new DisplayAppearanceChoice(ui,"wall-weather-quality",tr("天气画质上限","Weather quality limit"),
                WeatherPerformance.MODES,ui.chinese()?WeatherPerformance.LABELS:new String[]{"Auto","Smooth","Standard","HD","Ultra HD"},
                new DisplayAppearanceChoice.Access(){
                    public String read(){return store.weatherQuality();}
                    public void save(String value)throws IOException{store.weatherQuality(value);scene();ui.refreshBackdrop();}
                },false,new DisplayAppearanceChoice.Preview(){public void value(String key,Object value){}public void clear(String key){}},rewired)
                .solidSelection().twoColumns().errors(this::error);
        group.addView(qualityChoice);
        dayNight=row(tr("随昼夜变化","Follow day and night"),"wall-day-night",()->{followDayNight=!followDayNight;touched=true;refresh();scene();apply();});
        city=row(tr("天气位置","Weather location"),"wall-weather-city",weatherEditor::showLocation);city.tail("arrow");source=row(tr("来源与服务","Sources and services"),"wall-weather-source",weatherEditor::showSources);source.tail("arrow");
        sourceChoice=new DisplayAppearanceChoice(ui,"wall-daily-source",tr("图片来源","Image source"),new String[]{WallpaperCatalog.BING,WallpaperCatalog.MICROSOFT,WallpaperCatalog.MOVIE},new String[]{tr("必应","Bing"),tr("微软壁纸","Microsoft wallpapers"),tr("每日电影","Daily movie")},new DisplayAppearanceChoice.Access(){public String read(){return DailyWallpaperLoader.source(store.snapshot());}public void save(String source)throws IOException{if(!store.dailyPending().isEmpty())throw new IOException(tr("正在获取壁纸，请稍候","Getting wallpaper. Please wait"));if(!source.equals(read()))switchSource(source);}},false,new DisplayAppearanceChoice.Preview(){public void value(String key,Object value){}public void clear(String key){}},rewired).solidSelection().twoColumns().errors(this::error);group.addView(sourceChoice);
        dailyDetails=row(tr("当前图片详情","Current image details"),"wall-daily-details",this::details);dailyDetails.tail("arrow");
        movieInfo=row(tr("显示影片信息","Show movie information"),"wall-movie-info",()->saveHomeContent(DesktopSettingsStore.MOVIE_INFO,!movieInfo.checked()));
        forecast=row(tr("显示预报卡片","Show forecast card"),"wall-forecast",()->saveHomeContent(DesktopSettingsStore.FORECAST,!forecast.checked()));
        homeQuote=row(tr("显示每日格言","Show daily quote"),"wall-home-quote",()->saveHomeContent(DailyQuote.HOME,!homeQuote.checked()));
        for(DesktopSettingsRow arrow:new DesktopSettingsRow[]{choose,city,source,dailyDetails})arrow.getLayoutParams().height=ui.px(44.72f);
        group.addView(media.library);
        intervalRow=row(tr("轮换间隔","Rotation interval"),"appearance-wall-interval",()->{
            intervalOpen=!intervalOpen;
            if(intervalOpen)intervalEditor.reset(currentSeconds());
            refresh();
        });
        intervalEditor=new WallpaperIntervalEditor(ui,ui.unit,ui.chinese(),currentSeconds(),seconds->{
            if(store.snapshot().subset()&&!pending()){
                try{
                    store.rotationInterval(seconds);
                    intervalEditor.reset(seconds);refresh();ui.refreshBackdrop();
                    PhoneSettingsSession.get(ui).configurationChanged();
                }catch(IOException failure){error(failure.getMessage());}
            }else if(apply(false,seconds)){intervalEditor.reset(currentSeconds());PhoneSettingsSession.get(ui).configurationChanged();}
        },rewired);
        group.addView(intervalEditor,new LinearLayout.LayoutParams(-1,-2));
        rotationNote=note("");group.addView(rotationNote);sound=row(tr("背景声音","Background sound"),"wall-sound",()->{try{store.sound(!store.snapshot().sound);refresh();scene();}catch(IOException error){error(error.getMessage());}});
        String volumeTitle=tr("壁纸音量","Wallpaper volume");
        volume=row(volumeTitle,"wall-volume",()->VideoVolumeDialog.show(ui,ui.unit,ui.chinese(),volumeTitle,store.snapshot().volume,
                (canvas,paint)->ui.drawSheetBackdrop(canvas),ui::filterSheetBackdrop,level->{
                    store.volume(level);
                    refresh();
                    scene();
                    PhoneSettingsSession.get(ui).configurationChanged();
                }));
        refresh();
    }
    private boolean video(){WallpaperCatalog.Entry entry=store.snapshot().find(candidate);return entry!=null&&entry.video();}
    private int currentSeconds(){
        WallpaperCatalog state=store.snapshot();
        WallpaperCatalog.Entry entry=state.find(candidate);
        if(state.subset()&&!pending())return state.rotationSeconds;
        return entry!=null&&entry.video()?state.videoRotationSeconds:state.imageRotationSeconds;
    }
    private boolean pending(){WallpaperCatalog state=store.snapshot();return !mode.equals(actualMode(state))||!candidate.equals(state.current)||mode.equals("weather")&&followDayNight!=state.weatherDayNight;}
    void refresh(){
        if(destroyed||choose==null)return;if(!touched)reset();WallpaperCatalog state=store.snapshot();if(state.find(candidate)==null||state.builtinHidden(candidate,false))candidate=state.current;boolean picking=mode.equals("fixed")||mode.equals("rotation"),weather=mode.equals("weather"),rotating=mode.equals("rotation");
        boolean movieWallpaper=state.dailyMovieSelected();
        DesktopSettingsStore desktop=new DesktopSettingsStore(ui);
        boolean movie=desktop.showMovieInfo(movieWallpaper),quote=desktop.showHomeQuote(movieWallpaper);
        movieInfo.setVisibility(movieWallpaper?View.VISIBLE:View.GONE);
        movieInfo.checked(movie);
        movieInfo.available(!quote);
        movieInfo.value(quote?tr("请先关闭每日格言","Turn off daily quote first"):"");
        boolean forecastOn=desktop.showForecast(state.weather);
        forecast.setVisibility(weather?View.VISIBLE:View.GONE);
        forecast.checked(forecastOn);
        forecast.available(state.weather&&!desktop.galleryLayout()&&!quote);
        forecast.value(desktop.galleryLayout()?tr("仅经典布局可用","Classic layout only"):
            quote?tr("请先关闭每日格言","Turn off daily quote first"):WeatherForecast.source(new WeatherStore(ui).provider()));
        homeQuote.checked(quote);
        homeQuote.available(!movie&&!forecastOn);
        homeQuote.value(movie?tr("请先关闭影片信息","Turn off movie information first"):
            forecastOn?tr("请先关闭预报卡片","Turn off forecast card first"):"");
        choose.setVisibility(picking?View.VISIBLE:View.GONE);choose.tail(expanded?"settings-up":"arrow");WallpaperCatalog.Entry item=state.find(candidate);choose.value(rotating&&state.subset()&&!pending()?tr("已选 "+state.selection.ids.size()+" 项",state.selection.ids.size()+" selected"):item==null?tr("素材不可用","Unavailable"):item.label(ui.chinese()));dailyDetails.setVisibility(mode.equals("daily")?View.VISIBLE:View.GONE);sourceChoice.setVisibility(mode.equals("daily")?View.VISIBLE:View.GONE);dailyDetails.value("");sourceChoice.available(store.dailyPending().isEmpty());sourceChoice.refreshConfirmed();media.visible(picking&&expanded);
        String selected=state.weather?WeatherWallpaperMode.selected(ui):"";
        componentLabels(selected);
        qualityChoice.refreshConfirmed();qualityChoice.available(!busy);
        for(View v:new View[]{weatherSummary,dayNight,city,source})v.setVisibility(weather?View.VISIBLE:View.GONE);qualityChoice.setVisibility(weather&&"weather".equals(selected)?View.VISIBLE:View.GONE);dayNight.checked(followDayNight);WeatherStore weatherStore=new WeatherStore(ui);WeatherData data=weatherStore.cached(ui.chinese());city.value(weatherStore.automatic()?(data==null?tr("自动定位","Automatic location"):data.city):weatherStore.city());source.value(weatherStore.provider().equals("auto")?tr("自动切换","Automatic fallback"):WeatherClient.providerName(weatherStore.provider()));weatherSummary(data);
        if(!rotating)intervalOpen=false;
        intervalRow.setVisibility(rotating?View.VISIBLE:View.GONE);
        int seconds=currentSeconds();
        boolean mixed=state.subset()&&state.imageInterval()&&state.selection.has(state,true);
        intervalRow.value((mixed?tr("图片  ","Images  "):"")+WallpaperRotation.label(seconds,ui.chinese()));
        intervalRow.tail(intervalOpen?"settings-up":"arrow");
        intervalEditor.setVisibility(rotating&&intervalOpen?View.VISIBLE:View.GONE);
        intervalEditor.refresh(seconds);
        rotationNote.setText(video()?tr("至少需要 2 个视频才能轮换","At least 2 videos are needed for rotation"):tr("至少需要 2 张图片才能轮换","At least 2 images are needed for rotation"));rotationNote.setVisibility(rotating&&!state.subset()&&state.count(video())<2?View.VISIBLE:View.GONE);
        boolean video=video();
        sound.setVisibility(video?View.VISIBLE:View.GONE);sound.available(!rotating&&!weather&&!busy);sound.checked(state.sound&&!rotating&&!weather);sound.displayDescription(rotating||weather?tr("当前方式保持静音","This mode stays muted"):"");
        volume.setVisibility(video&&state.sound&&!rotating&&!weather?View.VISIBLE:View.GONE);
        volume.available(!busy);
        volume.value(state.volume+"%");
        modeChoice.refresh();if(picking&&expanded)media.syncCatalog();media.refreshSelection();dailyStatus();rewired.run();
    }
    private void saveHomeContent(String key,boolean enabled){
        try{
            new DesktopSettingsStore(ui).savePhoneValue(key,enabled);
            error="";
            refresh();
            scene();
        }catch(IOException failure){error(failure.getMessage());}
    }
    private String cityTitle(){String value=new WeatherStore(ui).city();return value.isEmpty()?tr("当前城市","Current city"):value;}
    private void weatherSummary(WeatherData data){
        boolean usable=data!=null&&data.usable(System.currentTimeMillis());String key=(data==null?"cloudy":WeatherWallpaperScene.key(data));WeatherIllumination light=WeatherIllumination.at(System.currentTimeMillis(),data==null?Double.NaN:data.latitude,data==null?Double.NaN:data.longitude,followDayNight);
        summary.setText((data==null?cityTitle():data.city)+"  "+WeatherWallpaperScene.name(key,ui.chinese()));android.net.ConnectivityManager manager=(android.net.ConnectivityManager)ui.getApplicationContext().getSystemService(android.content.Context.CONNECTIVITY_SERVICE);android.net.NetworkInfo network=manager==null?null:manager.getActiveNetworkInfo();String state=!usable?(WeatherWallpaperMode.staticReady(ui)?tr("暂用多云图景，等待天气更新","Using cloudy scenery until weather updates"):tr("天气可用后恢复动态背景","Weather wallpaper resumes when data is available")):network==null||!network.isConnected()?tr("天气更新暂停，沿用上次天气","Updates paused; using the previous weather"):tr("跟随当前城市天气","Follows the current city's weather");String period=!followDayNight?tr("白天效果","Daytime effect"):light.period(ui.chinese());summaryDetail.setText(state+"  "+period);
    }
    private void scene(){String shownMode=focusedMode.isEmpty()?mode:focusedMode;if(shownMode.equals("weather")&&!WeatherWallpaperMode.ready(ui))shownMode="fixed";String id=shownMode.equals("daily")?WallpaperCatalog.DAILY:shownMode.equals("weather")?staticFallback(store.snapshot(),candidate):candidate;boolean rotating=shownMode.equals("rotation");preview.show(id,shownMode.equals("weather"),followDayNight,!store.snapshot().sound||rotating||shownMode.equals("weather"),error);}
    DesktopMediaLibrary library(){return media;}
    void rotationApplied(){
        expanded=false;intervalOpen=false;focusedMode="";reset();refresh();scene();
        ui.refreshBackdrop();choose.requestFocusFromTouch();
    }
    void showPreview(){scene();}
    boolean drafting(){return touched&&pending()||modeChoice.drafting();}
    boolean busy(){return busy||!store.dailyPending().isEmpty();}
    String error(){return !error.isEmpty()?error:!modeChoice.error().isEmpty()?modeChoice.error():daily.error();}
    String loadingMessage(){String source=store.dailyPending();String label=source.isEmpty()?tr("壁纸","wallpaper"):WallpaperCatalog.sourceLabel(source,ui.chinese())+(WallpaperCatalog.MICROSOFT.equals(source)?"":tr("壁纸"," wallpaper"));return tr("正在获取"+label+"  完成后自动切换","Getting "+label+"  Switches automatically when ready");}
    void firstDrawReady(){media.firstDrawReady();}
    String openFromQuick(){media.quickEntry();expanded=mode.equals("fixed")||mode.equals("rotation");if(expanded)media.render();refresh();return expanded?"wall-picker":"appearance-wall-mode";}
    private void error(String message){error=message==null||"Unable to save wallpaper settings".equals(message)?tr("背景保存失败，原设置和预览已保留","Unable to apply background. Current settings and preview kept."):message;scene();}
    private void apply(){apply(false);}
    private boolean apply(boolean closeLibrary){return apply(closeLibrary,currentSeconds());}
    private boolean apply(boolean closeLibrary,int seconds){
        if(busy)return false;
        if(mode.equals("daily")){
            switchSource(DailyWallpaperLoader.source(store.snapshot()));
            return false;
        }
        return commit(closeLibrary,seconds);
    }
    private void switchSource(String source){busy=true;int request=++generation;error="";scene();daily.apply(source,(success,message)->{if(destroyed||request!=generation)return;busy=false;if(success){reset();refresh();scene();ui.refreshBackdrop();ui.success(tr("每日壁纸已应用","Daily wallpaper applied"));}else{reset();refresh();error(message);}});}
    private boolean commit(boolean closeLibrary,int seconds){
        try{
            View focused=ui.getCurrentFocus();
            store.background(mode,candidate,seconds,followDayNight);
            prepareSelectedImage();
            ui.refreshBackdrop();
            reset();
            if(closeLibrary)expanded=false;
            refresh();
            scene();
            ui.success(tr("壁纸设置已保存","Wallpaper settings saved"));
            if(closeLibrary)choose.requestFocusFromTouch();
            else if(focused!=null&&!focused.isShown()){
                modeChoice.focusTrigger();
            }
            return true;
        }catch(IOException failure){
            error(failure.getMessage());
            return false;
        }
    }
    private void prepareSelectedImage(){
        WallpaperCatalog.Entry entry=store.entry(candidate);if(!mode.equals("fixed")||entry==null||entry.video()||WallpaperCatalog.DEFAULT.equals(candidate))return;
        View art=media.library.findViewWithTag("wall-media-art-"+candidate);if(!(art instanceof ImageView))return;
        android.graphics.drawable.Drawable drawable=((ImageView)art).getDrawable();if(!(drawable instanceof android.graphics.drawable.BitmapDrawable))return;
        android.util.DisplayMetrics screen=ui.getResources().getDisplayMetrics();
        store.prepareBackdrop(WallpaperBackdropCache.key(store,candidate,screen.widthPixels,screen.heightPixels),((android.graphics.drawable.BitmapDrawable)drawable).getBitmap(),null,false);
    }
    void imported(String id,boolean apply)throws IOException{
        WallpaperCatalog.Entry entry=store.snapshot().find(id);
        if(entry==null)throw new IOException(tr("素材不可用","Media unavailable"));
        if(apply){
            store.background("fixed",id,0,followDayNight);
            ui.refreshBackdrop();
            reset();
            expanded=false;
            refresh();
            scene();
            choose.post(choose::requestFocusFromTouch);
            return;
        }
        expanded=true;
        media.chooseType(id);
        media.renderAll();
        refresh();
        scene();
        media.focus(id);
    }
    private void details(){
        if(details!=null)return;details=ui.new Sheet(tr("当前图片详情","Current image details"));ManagementUi.Sheet current=details;
        Button close=details.settingsLayout(tr("关闭","Close"),details.dialog::dismiss);details.contentSize(792,480);details.box.setPadding(ui.px(32),ui.px(18),ui.px(32),ui.px(18));View dim=((ViewGroup)details.box.getParent()).getChildAt(0);dim.setBackgroundColor(0xb3000000);dim.setFocusable(false);
        LinearLayout header=(LinearLayout)details.heading.getParent();header.setGravity(Gravity.CENTER_VERTICAL);header.getLayoutParams().height=ui.px(32);details.box.getChildAt(1).getLayoutParams().height=ui.px(8);
        details.heading.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,24*ui.unit);details.heading.getLayoutParams().height=-1;
        close.getLayoutParams().width=ui.px(56);close.getLayoutParams().height=ui.px(30);close.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,14*ui.unit);
        LinearLayout.LayoutParams scrollSize=(LinearLayout.LayoutParams)details.scroll.getLayoutParams();scrollSize.setMargins(0,0,0,0);details.scroll.setPadding(0,0,0,0);
        LinearLayout sourceRow=ui.row();sourceRow.setGravity(Gravity.CENTER_VERTICAL);details.body.addView(sourceRow,new LinearLayout.LayoutParams(-1,ui.px(20)));
        movieLogo=new ImageView(ui);movieLogo.setImageDrawable(new TmdbLogoDrawable());movieLogo.setContentDescription("TMDB");sourceRow.addView(movieLogo,new LinearLayout.LayoutParams(ui.px(77),ui.px(17)));
        dailySource=ui.muted("",14);sourceRow.addView(dailySource,new LinearLayout.LayoutParams(-2,-1));
        dailyTitle=ui.label("",26);dailyTitle.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));dailyTitle.setMinHeight(ui.px(34));detailContent(dailyTitle,10);
        dailyMetadata=ui.muted("",16);dailyMetadata.setMinHeight(ui.px(22));detailContent(dailyMetadata,6);
        dailyPicture=ui.column();LinearLayout.LayoutParams overviewSize=new LinearLayout.LayoutParams(-1,-2);overviewSize.topMargin=ui.px(12);details.body.addView(dailyPicture,overviewSize);
        dailyAttribution=ui.muted("This product uses the TMDB API but is not endorsed or certified by TMDB.",12);dailyAttribution.setGravity(Gravity.START);detailContent(dailyAttribution,12);
        details.actions.getLayoutParams().height=ui.px(42);((LinearLayout.LayoutParams)details.actions.getLayoutParams()).topMargin=ui.px(12);
        dailyStatus=ui.muted("",14);dailyStatus.setMaxLines(2);dailyStatus.setEllipsize(TextUtils.TruncateAt.END);details.actions.addView(dailyStatus,new LinearLayout.LayoutParams(0,-1,1));
        dailyRefresh=details.action(tr("刷新壁纸","Refresh wallpaper"),()->{dailyRefresh.setEnabled(false);daily.refresh((ok,message)->{if(details==current){dailyStatus();dailyStatus.setText(message);}});});
        dailyRefresh.setMinWidth(ui.px(114));dailyRefresh.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,16*ui.unit);dailyRefresh.setPadding(ui.px(16),0,ui.px(16),0);
        details.scroll.setId(androidx.core.view.ViewCompat.generateViewId());dailyRefresh.setId(androidx.core.view.ViewCompat.generateViewId());
        close.setNextFocusDownId(details.scroll.getId());details.scroll.setNextFocusUpId(close.getId());details.scroll.setNextFocusDownId(dailyRefresh.getId());dailyRefresh.setNextFocusUpId(details.scroll.getId());
        details.dialog.setOnDismissListener(d->{if(details==current){details=null;dailyStatus=null;dailySource=null;dailyTitle=null;dailyMetadata=null;dailyPicture=null;dailyAttribution=null;dailyRefresh=null;movieLogo=null;if(dailyDetails.isShown())dailyDetails.post(dailyDetails::requestFocusFromTouch);}});dailyStatus();details.show(dailyRefresh);
    }
    private void detailContent(TextView text,int top){LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);size.topMargin=ui.px(top);details.body.addView(text,size);}
    private String detailOverview(String value){
        if(value.length()<240||value.contains("\n"))return value;
        StringBuilder formatted=new StringBuilder();int length=0,paragraphs=0,target=(value.length()+2)/3;
        for(String sentence:value.split("(?<=[。！？])")){if(length>=target&&paragraphs<2){formatted.append("\n\n");length=0;paragraphs++;}formatted.append(sentence);length+=sentence.length();}
        return formatted.toString();
    }
    private void dailyStatus(){
        if(details==null||dailyStatus==null)return;WallpaperCatalog state=store.snapshot();WallpaperCatalog.DailyImage image=state.dailyImages.get(state.dailySource);MovieWallpaperFeed movie=image==null?null:image.movie;
        dailyStatus.setText(daily.status(state.dailySource,false));movieLogo.setVisibility(movie==null?View.GONE:View.VISIBLE);dailySource.setText(WallpaperCatalog.sourceLabel(state.dailySource,ui.chinese()));
        LinearLayout.LayoutParams sourceSize=(LinearLayout.LayoutParams)dailySource.getLayoutParams();sourceSize.leftMargin=movie==null?0:ui.px(10);dailySource.setLayoutParams(sourceSize);
        dailyTitle.setText(image==null?"":image.title);dailyTitle.setVisibility(image==null?View.GONE:View.VISIBLE);
        if(movie!=null){String score=String.format(Locale.US,"%.1f",movie.rating);SpannableString metadata=new SpannableString(movie.year+"  TMDB "+score+"  "+movie.votes+tr(" 人评分"," ratings"));int start=metadata.toString().indexOf(score);metadata.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),start,start+score.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);metadata.setSpan(new android.text.style.ForegroundColorSpan(UiPalette.TEXT),start,start+score.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);dailyMetadata.setText(metadata);}else dailyMetadata.setText(image==null?"":image.copyright);
        dailyMetadata.setVisibility(dailyMetadata.length()==0?View.GONE:View.VISIBLE);dailyPicture.removeAllViews();if(movie!=null)for(String paragraph:detailOverview(movie.overview).split("\n\n")){TextView text=ui.label(paragraph,14);text.setGravity(Gravity.TOP|Gravity.START);text.setLineSpacing(ui.px(4),1);if(Build.VERSION.SDK_INT>=28)text.setFallbackLineSpacing(false);LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(-1,-2);spacing.topMargin=dailyPicture.getChildCount()==0?0:ui.px(8);dailyPicture.addView(text,spacing);}dailyPicture.setVisibility(movie==null?View.GONE:View.VISIBLE);dailyAttribution.setVisibility(movie==null?View.GONE:View.VISIBLE);dailyRefresh.setEnabled(store.dailyPending().isEmpty());
    }
    boolean contains(View view){while(view!=null){if(view==group)return true;view=view.getParent() instanceof View?(View)view.getParent():null;}return false;}
    boolean back(){if(modeChoice.back()||qualityChoice.back()||sourceChoice.back())return true;if(intervalOpen){intervalOpen=false;refresh();intervalRow.requestFocusFromTouch();return true;}if(busy){++generation;busy=false;daily.cancel();}if(expanded){expanded=false;refresh();choose.requestFocusFromTouch();return true;}if(touched&&pending()){reset();refresh();scene();return true;}return false;}
    void cancel(){++generation;busy=false;daily.cancel();expanded=false;intervalOpen=false;reset();refresh();scene();}
    void refreshNames(){media.refreshNames();WallpaperCatalog.Entry entry=store.snapshot().find(candidate);if(choose!=null&&entry!=null&&!store.snapshot().subset())choose.value(entry.label(ui.chinese()));}
    void refreshLibrary(){if(media!=null&&expanded)media.refreshThumbnails();}
    private void refreshComponent(){
        if(destroyed)return;
        if(choose!=null&&(mode.equals("weather")||store.weatherEnabled())){refresh();scene();}
        else componentLabels("");
    }
    private void componentLabels(String selected){
        ComponentRepository repository=ComponentRepository.get(ui);
        if(component!=null)component.value(OptionalComponentsUi.weatherLabel(ui,repository.state("weather"),"weather".equals(selected)));
        if(staticComponent!=null)staticComponent.value(OptionalComponentsUi.weatherLabel(ui,repository.state(WEATHER_STATIC),WEATHER_STATIC.equals(selected)));
    }
    void focusComponent(String id){
        DesktopSettingsRow row=WEATHER_STATIC.equals(id)?staticComponent:component;
        if(row!=null)row.requestFocusFromTouch();
    }
    void resume(){if(!componentsListening){componentsListening=true;home.quiet.components.ComponentRepository.get(ui).add(componentsChanged);}store.observeDaily(dailyStateChanged);daily.resume();media.resume();refresh();}
    void pause(){media.pause();store.forgetDaily(dailyStateChanged);group.removeCallbacks(refreshDailyState);if(componentsListening){componentsListening=false;home.quiet.components.ComponentRepository.get(ui).remove(componentsChanged);}modeChoice.cancel(false);intervalOpen=false;sourceChoice.cancel(false);qualityChoice.cancel(false);focusedMode="";++generation;busy=false;daily.pause();}
    void save(Bundle state){state.putString("wall-mode",mode);state.putString("wall-candidate",candidate);state.putBoolean("wall-interval-open",intervalOpen);state.putBoolean("wall-touched",touched);state.putBoolean("wall-library",expanded);state.putBoolean("wall-day-night",followDayNight);state.putString("wall-error",error);state.putBoolean("wall-daily-details",details!=null);media.save(state);}
    void restore(Bundle state){if(state==null)return;mode=state.getString("wall-mode",mode);candidate=state.getString("wall-candidate",candidate);intervalOpen=state.getBoolean("wall-interval-open");touched=state.getBoolean("wall-touched");expanded=state.getBoolean("wall-library");followDayNight=state.getBoolean("wall-day-night",true);error=state.getString("wall-error","");media.restore(state);refresh();if(state.getBoolean("wall-daily-details"))details();}
    void destroy(){store.forgetDaily(dailyStateChanged);group.removeCallbacks(refreshDailyState);if(componentsListening){componentsListening=false;home.quiet.components.ComponentRepository.get(ui).remove(componentsChanged);}destroyed=true;++generation;if(details!=null){details.dialog.setOnDismissListener(null);details.dialog.dismiss();details=null;}daily.destroy();media.destroy();}
}
