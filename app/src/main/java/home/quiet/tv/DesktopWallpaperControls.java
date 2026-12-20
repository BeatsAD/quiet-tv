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
    private final DesktopSettingsStore desktop;
    private final LinearLayout group;
    private final WallpaperStore store;
    private final DesktopMediaLibrary media;
    private final DailyWallpaperController daily;
    private final Preview preview;
    private final Runnable rewired;
    private final Runnable refreshDailyState=this::refreshDaily;
    private final Runnable dailyStateChanged=this::scheduleDailyRefresh;
    private final WeatherSettingsSheet weatherEditor;
    private static final String IMAGE="image",VIDEO="video",WEATHER="weather";
    private static final String[] SOURCES={IMAGE,VIDEO,WallpaperCatalog.BING,WallpaperCatalog.MICROSOFT,WallpaperCatalog.MOVIE,WEATHER};
    private final Map<String,Button> buttons=new LinkedHashMap<>();
    private LinearLayout options;
    private DisplayAppearanceChoice qualityChoice;
    private LinearLayout soundNotice;
    private DesktopSettingsRow choose,dayNight,weatherSound,dailyDetails,city,source,sound,volume,component,staticComponent,intervalRow,rotateAll;
    private boolean componentsListening;
    private final ComponentRepository.Listener componentsChanged=this::refreshComponent;
    private WallpaperIntervalEditor intervalEditor;
    private ManagementUi.Sheet details;
    private TextView dailyStatus,dailySource,dailyTitle,dailyMetadata,dailyAttribution;
    private LinearLayout dailyPicture;
    private ImageView movieLogo;
    private Button dailyRefresh;
    private String draftId="",draftSource="",error="";
    private boolean expanded,libraryOpen,manageWeather,intervalOpen,busy,destroyed;
    private int generation;
    DesktopWallpaperControls(AppManagementActivity ui,DesktopSettingsStore desktop,LinearLayout group,DesktopMediaImportPanel importer,WeatherSettingsSheet weatherEditor,Preview preview,Runnable rewired){
        this.ui=ui;this.desktop=desktop;this.group=group;this.weatherEditor=weatherEditor;this.preview=preview;this.rewired=rewired;store=WallpaperStore.get(ui);
        daily=new DailyWallpaperController(ui,store,ui.chinese(),()->{refresh();scene();ui.refreshBackdrop();});
        media=new DesktopMediaLibrary(ui,"wallpaper",importer,new DesktopMediaLibrary.Actions(){
            public String selected(){return store.currentId();}
            public boolean select(String id){return !busy&&applyFixed(id);}
            public void imported(String id,boolean apply)throws IOException{DesktopWallpaperControls.this.imported(id,apply);}
            public void removed(){
                ui.refreshBackdrop();
                group.post(()->{if(!destroyed){refresh();scene();if(libraryOpen)media.focusSelected();}});
            }
        },this::libraryChanged);
        build();
    }
    private String tr(String zh,String en){return ui.tr(zh,en);}
    private void refreshDaily(){if(!destroyed)refresh();}
    private void scheduleDailyRefresh(){group.removeCallbacks(refreshDailyState);group.post(refreshDailyState);}
    private DesktopSettingsRow row(String title,String tag,Runnable action){DesktopSettingsRow item=new DesktopSettingsRow(ui,title,"",false);item.displayStyle();item.hideIcon();item.setTag(tag);item.setOnClickListener(v->{if(!busy)action.run();});group.addView(item,new LinearLayout.LayoutParams(-1,ui.px(42)));return item;}
    private String sourceOf(WallpaperCatalog state){
        if(state.weather&&WeatherWallpaperMode.supported(ui))return WEATHER;
        if(WallpaperCatalog.DAILY.equals(state.current))return DailyWallpaperLoader.source(state);
        return state.dynamic()?VIDEO:IMAGE;
    }
    private boolean local(String key){return IMAGE.equals(key)||VIDEO.equals(key);}
    private String sourceTitle(String key){
        if(IMAGE.equals(key))return tr("我的图片","My images");
        if(VIDEO.equals(key))return tr("我的视频","My videos");
        if(WEATHER.equals(key))return tr("天气壁纸","Weather");
        if(WallpaperCatalog.BING.equals(key))return tr("每日必应","Daily Bing");
        return WallpaperCatalog.sourceLabel(key,ui.chinese());
    }
    private void buildSources(){
        options=ui.column();
        options.setPadding(ui.px(9.6f),ui.px(5),ui.px(9.6f),ui.px(6));
        group.addView(options,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout line=null;
        for(int i=0;i<SOURCES.length;i++){
            String key=SOURCES[i];
            if(i%2==0){
                line=ui.row();
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,ui.px(36));
                if(i>0)size.topMargin=ui.px(5);
                options.addView(line,size);
            }
            Button button=ui.button(sourceTitle(key),()->{if(!busy)selectSource(key);});
            button.setTag("wall-source-"+key);
            button.setContentDescription(sourceTitle(key));
            button.setFocusableInTouchMode(true);
            button.setSingleLine(true);
            button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,11.52f*ui.unit);
            button.setPadding(ui.px(4),0,ui.px(4),0);
            button.setBackgroundDrawable(ui.settingsControl(12,UiPalette.CONTROL,UiPalette.EDGE,false));
            button.setTextColor(SettingsFocusDrawable.textColors(UiPalette.TEXT));
            if(WEATHER.equals(key))button.setEnabled(WeatherWallpaperMode.supported(ui));
            LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-1,1);
            if(i%2==1)cell.leftMargin=ui.px(6);
            line.addView(button,cell);
            buttons.put(key,button);
        }
    }
    private void build(){
        choose=row(tr("桌面壁纸","Desktop wallpaper"),"wall-picker",this::confirm);
        choose.setOnKeyListener((view,key,event)->{
            if(key!=KeyEvent.KEYCODE_DPAD_LEFT&&key!=KeyEvent.KEYCODE_DPAD_RIGHT)return false;
            if(!busy&&event.getAction()==KeyEvent.ACTION_DOWN)step(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
            return true;
        });
        choose.setOnFocusChangeListener((view,focused)->{
            if(!focused&&drafting()){clearDraft();refresh();scene();}
        });
        buildSources();
        if(WallpaperGpuSupport.available(ui)){
            component=row(OptionalComponentsUi.title(ui,"weather"),"wall-weather-component",()->ui.componentSettings("weather"));
            component.tail("arrow");
        }
        if(ComponentRepository.get(ui).reason(WEATHER_STATIC).isEmpty()){
            staticComponent=row(OptionalComponentsUi.title(ui,WEATHER_STATIC),"wall-static-weather-component",()->ui.componentSettings(WEATHER_STATIC));
            staticComponent.tail("arrow");
        }
        qualityChoice=new DisplayAppearanceChoice(ui,"wall-weather-quality",tr("天气画质上限","Weather quality limit"),
                WeatherPerformance.MODES,ui.chinese()?WeatherPerformance.LABELS:new String[]{"Auto","Smooth","Standard","HD","Ultra HD"},
                new DisplayAppearanceChoice.Access(){
                    public String read(){return store.weatherQuality();}
                    public void save(String value)throws IOException{store.weatherQuality(value);scene();ui.refreshBackdrop();PhoneSettingsSession.get(ui).configurationChanged();}
                },false,new DisplayAppearanceChoice.Preview(){public void value(String key,Object value){}public void clear(String key){}},rewired)
                .solidSelection().twoColumns().errors(this::error);
        group.addView(qualityChoice);
        dayNight=row(tr("随昼夜变化","Follow day and night"),"wall-day-night",()->applyWeather(!store.snapshot().weatherDayNight));
        weatherSound=row(tr("雨声和雷声","Rain and thunder"),"wall-weather-sound",()->{
            try{
                desktop.savePhoneValue(DesktopSettingsStore.WEATHER_SOUND,!weatherSound.checked());
                changed();
            }catch(IOException failure){error(failure.getMessage());}
        });
        soundNotice=ui.column();
        soundNotice.addView(DesktopMedia.notice(ui,"ambience"),new LinearLayout.LayoutParams(-1,ui.px(34)));
        group.addView(soundNotice);
        city=row(tr("天气位置","Weather location"),"wall-weather-city",weatherEditor::showLocation);city.tail("arrow");
        source=row(tr("来源与服务","Sources and services"),"wall-weather-source",weatherEditor::showSources);source.tail("arrow");
        dailyDetails=row(tr("当前图片详情","Current image details"),"wall-daily-details",this::details);dailyDetails.tail("arrow");
        for(DesktopSettingsRow arrow:new DesktopSettingsRow[]{choose,city,source,dailyDetails})arrow.getLayoutParams().height=ui.px(44.72f);
        intervalRow=row(tr("轮换间隔","Rotation interval"),"appearance-wall-interval",()->{
            intervalOpen=!intervalOpen;
            if(intervalOpen)intervalEditor.reset(store.snapshot().rotationSeconds);
            refresh();
        });
        intervalEditor=new WallpaperIntervalEditor(ui,ui.unit,ui.chinese(),store.snapshot().rotationSeconds,seconds->{
            try{
                store.rotationInterval(seconds);
                intervalEditor.reset(seconds);changed();ui.refreshBackdrop();
            }catch(IOException failure){error(failure.getMessage());}
        },rewired);
        group.addView(intervalEditor,new LinearLayout.LayoutParams(-1,-2));
        sound=row(tr("背景声音","Background sound"),"wall-sound",()->{
            try{store.sound(!store.snapshot().sound);changed();}
            catch(IOException failure){error(failure.getMessage());}
        });
        String volumeTitle=tr("壁纸音量","Wallpaper volume");
        volume=row(volumeTitle,"wall-volume",()->VideoVolumeDialog.show(ui,ui.unit,ui.chinese(),volumeTitle,store.snapshot().volume,
                (canvas,paint)->ui.drawSheetBackdrop(canvas),ui::filterSheetBackdrop,level->{store.volume(level);changed();}));
        rotateAll=row(tr("自动轮换","Rotate"),"wall-rotate-all",this::rotateAll);
        group.addView(media.library);
        refresh();
    }
    private void clearDraft(){draftSource="";draftId="";error="";}
    private void step(int direction){
        if(expanded)collapse();
        WallpaperCatalog state=store.snapshot();
        String current=sourceOf(state);
        if(local(current)&&!state.rotating){
            List<WallpaperCatalog.Entry> items=state.dynamic()?state.videos():state.pictures();
            if(items.isEmpty())return;
            String from=draftId.isEmpty()?state.current:draftId;
            int index=0;
            while(index<items.size()&&!items.get(index).id.equals(from))index++;
            if(index==items.size()&&direction>0)index=-1;
            String next=items.get((index+direction+items.size())%items.size()).id;
            if(next.equals(from))return;
            clearDraft();
            if(!next.equals(state.current))draftId=next;
        }else{
            int index=Arrays.asList(SOURCES).indexOf(draftSource.isEmpty()?current:draftSource);
            do{index=(index+direction+SOURCES.length)%SOURCES.length;}while(!buttons.get(SOURCES[index]).isEnabled());
            clearDraft();
            if(!current.equals(SOURCES[index]))draftSource=SOURCES[index];
        }
        KeyFeedback.moved(ui);
        updateSummary(state);scene();
    }
    private void confirm(){
        if(!draftId.isEmpty()){applyFixed(draftId);return;}
        if(!draftSource.isEmpty()){selectSource(draftSource);return;}
        if(expanded){collapse();return;}
        expanded=true;error="";refresh();
        buttons.get(sourceOf(store.snapshot())).requestFocusFromTouch();
    }
    private void selectSource(String key){
        clearDraft();
        manageWeather=false;
        intervalOpen=false;
        libraryOpen=local(key);
        if(libraryOpen){
            expanded=true;
            media.showType(key);
            refresh();scene();media.focusSelected();
            return;
        }
        WallpaperCatalog state=store.snapshot();
        if(WEATHER.equals(key)){
            if(!WeatherWallpaperMode.ready(ui)){
                manageWeather=expanded;refresh();scene();OptionalComponentsUi.missing(ui);
            }else if(!state.weather)applyWeather(state.weatherDayNight);
            else{refresh();dayNight.requestFocusFromTouch();}
        }else if(key.equals(sourceOf(state))){
            refresh();dailyDetails.requestFocusFromTouch();
        }else if(!store.dailyPending().isEmpty()){
            refresh();error(tr("正在获取壁纸，请稍候","Getting wallpaper. Please wait"));
        }else switchSource(key);
    }
    private String summary(WallpaperCatalog state){
        if(!draftSource.isEmpty())return sourceTitle(draftSource);
        if(draftId.isEmpty()){
            String key=sourceOf(state);
            if(!local(key))return sourceTitle(key);
            if(state.rotating){
                if(!state.subset())return state.dynamic()?tr("轮换全部视频","All videos"):tr("轮换全部图片","All images");
                int count=state.selection.ids.size();
                return tr("轮换  "+count+" 项","Rotation  "+count+" items");
            }
        }
        WallpaperCatalog.Entry item=state.find(draftId.isEmpty()?state.current:draftId);
        return item==null?tr("素材不可用","Unavailable"):item.label(ui.chinese());
    }
    void refresh(){
        if(destroyed||choose==null)return;
        WallpaperCatalog state=store.snapshot();
        if(!draftId.isEmpty()&&(state.find(draftId)==null||state.builtinHidden(draftId,false)))clearDraft();
        String key=sourceOf(state);
        boolean settings=expanded&&!libraryOpen;
        boolean weather=settings&&WEATHER.equals(key);
        boolean rotating=settings&&state.rotating;
        updateSummary(state);
        options.setVisibility(expanded?View.VISIBLE:View.GONE);
        if(expanded)for(Map.Entry<String,Button> entry:buttons.entrySet()){
            boolean selected=key.equals(entry.getKey());
            Button button=entry.getValue();
            if(button.isSelected()!=selected){
                button.setSelected(selected);
                button.setText(SettingsSelectionMark.label(sourceTitle(entry.getKey()),selected,ui.unit));
            }
        }
        dailyDetails.setVisibility(settings&&WallpaperCatalog.dailyProvider(key)?View.VISIBLE:View.GONE);
        media.visible(expanded&&libraryOpen);
        allState(state);
        boolean components=settings&&(weather||manageWeather);
        String selected=weather?WeatherWallpaperMode.selected(ui):"";
        if(component!=null)component.setVisibility(components?View.VISIBLE:View.GONE);
        if(staticComponent!=null)staticComponent.setVisibility(components?View.VISIBLE:View.GONE);
        if(components)componentLabels(selected);
        weatherSound.setVisibility("weather".equals(selected)?View.VISIBLE:View.GONE);
        weatherSound.checked(desktop.weatherSound());
        soundNotice.setVisibility("weather".equals(selected)&&desktop.weatherSound()?View.VISIBLE:View.GONE);
        qualityChoice.refreshConfirmed();qualityChoice.available(!busy);
        for(View v:new View[]{dayNight,city,source})v.setVisibility(weather?View.VISIBLE:View.GONE);
        qualityChoice.setVisibility("weather".equals(selected)?View.VISIBLE:View.GONE);
        if(weather){
            dayNight.checked(state.weatherDayNight);
            WeatherStore weatherStore=new WeatherStore(ui);
            WeatherData data=weatherStore.automatic()?weatherStore.cached(ui.chinese()):null;
            city.value(weatherStore.automatic()?(data==null?tr("自动定位","Automatic location"):data.city):weatherStore.city());
            source.value(weatherStore.provider().equals("auto")?tr("自动切换","Automatic fallback"):WeatherClient.providerName(weatherStore.provider()));
        }
        if(!rotating)intervalOpen=false;
        intervalRow.setVisibility(rotating?View.VISIBLE:View.GONE);
        boolean mixed=state.subset()&&state.imageInterval()&&state.selection.has(state,true);
        intervalRow.value((mixed?tr("图片  ","Images  "):"")+WallpaperRotation.label(state.rotationSeconds,ui.chinese()));
        intervalRow.tail(intervalOpen?"settings-up":"arrow");
        intervalEditor.setVisibility(intervalOpen?View.VISIBLE:View.GONE);
        intervalEditor.refresh(state.rotationSeconds);
        boolean video=settings&&(state.dynamic()||mixed);
        sound.setVisibility(video?View.VISIBLE:View.GONE);
        sound.available(!rotating&&!busy);
        sound.checked(state.audible());
        sound.displayDescription(rotating?tr("当前方式保持静音","This mode stays muted"):"");
        volume.setVisibility(video&&state.audible()?View.VISIBLE:View.GONE);
        volume.available(!busy);
        volume.value(state.volume+"%");
        if(expanded&&libraryOpen){media.syncCatalog();media.refreshSelection();}
        dailyStatus();rewired.run();
    }
    private void libraryChanged(){
        if(libraryOpen)allState(store.snapshot());
        rewired.run();
    }
    private void allState(WallpaperCatalog state){
        boolean video=VIDEO.equals(media.filter());
        boolean available=libraryOpen&&state.count(video)>=2;
        rotateAll.setVisibility(available?View.VISIBLE:View.GONE);
        if(available){
            rotateAll.value(video?tr("全部视频","All videos"):tr("全部图片","All images"));
            rotateAll.tail(state.rotating&&!state.subset()&&state.dynamic()==video?"settings-check":"");
        }
    }
    private void rotateAll(){
        try{
            store.rotateAll(VIDEO.equals(media.filter()));
            rotationApplied();
            PhoneSettingsSession.get(ui).configurationChanged();
            ui.success(tr("壁纸设置已保存","Wallpaper settings saved"));
        }catch(IOException failure){error(failure.getMessage());}
    }
    private void scene(){
        WallpaperCatalog state=store.snapshot();
        String id=state.current;
        boolean weather=WEATHER.equals(sourceOf(state)),muted=!state.audible();
        if(!draftId.isEmpty())id=draftId;
        String source=draftSource;
        if(expanded&&!libraryOpen&&options.hasFocus()){
            for(Map.Entry<String,Button> option:buttons.entrySet())if(option.getValue().hasFocus())source=option.getKey();
            if(source.equals(sourceOf(state)))source="";
        }
        if(local(source)){
            List<WallpaperCatalog.Entry> pool=VIDEO.equals(source)?state.videos():state.pictures();
            if(!pool.isEmpty()){
                id=pool.get(0).id;
                for(WallpaperCatalog.Entry item:pool)if(item.id.equals(state.current))id=item.id;
                weather=false;muted=true;
            }
        }else if(WEATHER.equals(source)&&WeatherWallpaperMode.ready(ui)){
            weather=true;muted=true;
        }else if(WallpaperCatalog.dailyProvider(source)&&source.equals(state.dailySource)&&store.cached(state.dailyImages.get(source))){
            id=WallpaperCatalog.DAILY;weather=false;muted=true;
        }
        if(libraryOpen){
            String card=media.focusedId();
            if(!card.isEmpty()&&state.find(card)!=null){id=card;weather=false;muted=true;}
        }
        if(weather){
            if(state.dynamic())id=state.staticBeforeVideo;
            if(WallpaperCatalog.DAILY.equals(id))id=state.dailyFallback();
        }
        preview.show(id,weather&&WeatherWallpaperMode.ready(ui),state.weatherDayNight,muted,error);
    }
    DesktopMediaLibrary library(){return media;}
    void rotationApplied(){
        collapse();ui.refreshBackdrop();choose.requestFocusFromTouch();
    }
    void showPreview(){scene();}
    boolean drafting(){return !draftId.isEmpty()||!draftSource.isEmpty();}
    boolean busy(){return busy||!store.dailyPending().isEmpty();}
    String error(){return !error.isEmpty()?error:daily.error();}
    String loadingMessage(){String source=store.dailyPending();String label=source.isEmpty()?tr("壁纸","wallpaper"):WallpaperCatalog.sourceLabel(source,ui.chinese())+(WallpaperCatalog.MICROSOFT.equals(source)?"":tr("壁纸"," wallpaper"));return tr("正在获取"+label+"  完成后自动切换","Getting "+label+"  Switches automatically when ready");}
    void firstDrawReady(){media.firstDrawReady();}
    String openFromQuick(){
        clearDraft();media.quickEntry();expanded=true;
        WallpaperCatalog state=store.snapshot();
        String key=sourceOf(state);
        libraryOpen=local(key);
        if(libraryOpen)media.showType(key);
        refresh();
        if(libraryOpen){
            media.focusSelected();
            String tag="wall-media-"+state.current;
            if(media.library.findViewWithTag(tag)!=null)return tag;
        }
        return "wall-source-"+key;
    }
    private void error(String message){error=message==null||"Unable to save wallpaper settings".equals(message)?tr("背景保存失败，原设置和预览已保留","Unable to apply background. Current settings and preview kept."):message;scene();}
    private void changed(){
        clearDraft();refresh();scene();
        PhoneSettingsSession.get(ui).configurationChanged();
    }
    private void switchSource(String key){
        busy=true;int request=++generation;
        daily.apply(key,(success,message)->{
            if(destroyed||request!=generation)return;
            busy=false;
            if(success){changed();ui.success(tr("每日壁纸已应用","Daily wallpaper applied"));}
            else{refresh();error(message);}
        });
    }
    private void applyWeather(boolean dayNight){
        try{
            store.background(WEATHER,store.currentId(),0,dayNight);
            changed();ui.refreshBackdrop();
            ui.success(tr("壁纸设置已保存","Wallpaper settings saved"));
        }catch(IOException failure){refresh();error(failure.getMessage());}
    }
    private boolean applyFixed(String id){
        try{
            store.background("fixed",id,0,store.snapshot().weatherDayNight);
            prepareSelectedImage(id);
            rotationApplied();
            PhoneSettingsSession.get(ui).configurationChanged();
            ui.success(tr("壁纸设置已保存","Wallpaper settings saved"));
            return true;
        }catch(IOException failure){error(failure.getMessage());return false;}
    }
    private void prepareSelectedImage(String candidate){
        WallpaperCatalog.Entry entry=store.entry(candidate);if(entry==null||entry.video()||WallpaperCatalog.DEFAULT.equals(candidate))return;
        View art=media.library.findViewWithTag("wall-media-art-"+candidate);if(!(art instanceof ImageView))return;
        android.graphics.drawable.Drawable drawable=((ImageView)art).getDrawable();if(!(drawable instanceof android.graphics.drawable.BitmapDrawable))return;
        android.util.DisplayMetrics screen=ui.getResources().getDisplayMetrics();
        store.prepareBackdrop(WallpaperBackdropCache.key(store,candidate,screen.widthPixels,screen.heightPixels),((android.graphics.drawable.BitmapDrawable)drawable).getBitmap(),null,false);
    }
    void imported(String id,boolean apply)throws IOException{
        WallpaperCatalog.Entry entry=store.snapshot().find(id);
        if(entry==null)throw new IOException(tr("素材不可用","Media unavailable"));
        if(apply){
            store.background("fixed",id,0,store.snapshot().weatherDayNight);
            collapse();ui.refreshBackdrop();
            PhoneSettingsSession.get(ui).configurationChanged();
            choose.post(choose::requestFocusFromTouch);
            return;
        }
        clearDraft();expanded=true;libraryOpen=true;
        media.chooseType(id);media.renderAll();refresh();scene();media.focus(id);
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
    boolean expanded(){return expanded;}
    void collapse(){
        expanded=false;libraryOpen=false;manageWeather=false;intervalOpen=false;
        qualityChoice.cancel(false);clearDraft();refresh();scene();
    }
    boolean back(){
        if(qualityChoice.back())return true;
        if(intervalOpen){intervalOpen=false;refresh();intervalRow.requestFocusFromTouch();return true;}
        if(libraryOpen){
            libraryOpen=false;
            buttons.get(media.filter()).requestFocusFromTouch();
            refresh();scene();
            return true;
        }
        if(!expanded&&!drafting()&&!busy)return false;
        cancel();choose.requestFocusFromTouch();
        return true;
    }
    void cancel(){
        if(busy){++generation;busy=false;daily.cancel();}
        collapse();
    }
    private void updateSummary(WallpaperCatalog state){
        String label=summary(state);
        choose.tail(expanded?"settings-up":"");
        choose.value(expanded?label:"‹  "+label+"  ›");
    }
    void refreshNames(){media.refreshNames();if(choose!=null)updateSummary(store.snapshot());}
    void refreshLibrary(){if(libraryOpen)media.refreshThumbnails();}
    private void refreshComponent(){
        if(!destroyed&&choose!=null&&(manageWeather||store.weatherEnabled())){refresh();scene();}
    }
    private void componentLabels(String selected){
        ComponentRepository repository=ComponentRepository.get(ui);
        if(component!=null)componentLabel(component,repository.state("weather"),"weather".equals(selected));
        if(staticComponent!=null)componentLabel(staticComponent,repository.state(WEATHER_STATIC),WEATHER_STATIC.equals(selected));
    }
    private void componentLabel(DesktopSettingsRow row,org.json.JSONObject state,boolean selected){
        boolean busy=WeatherComponentActions.busy(state)||"removing".equals(state.optString("state"));
        row.statusValue(OptionalComponentsUi.weatherLabel(ui,state,selected),busy?"loader-circle":"",
                busy?UiPalette.STATUS_PROGRESS:UiPalette.SECONDARY,busy?0xff005bb8:UiPalette.INK_SECONDARY);
    }
    void focusComponent(String id){
        clearDraft();expanded=true;manageWeather=true;libraryOpen=false;refresh();
        DesktopSettingsRow row=WEATHER_STATIC.equals(id)?staticComponent:component;
        if(row!=null&&row.isShown())row.requestFocusFromTouch();
        else choose.requestFocusFromTouch();
    }
    void resume(){if(!componentsListening){componentsListening=true;ComponentRepository.get(ui).add(componentsChanged);}store.observeDaily(dailyStateChanged);daily.resume();media.resume();refresh();}
    void pause(){media.pause();store.forgetDaily(dailyStateChanged);group.removeCallbacks(refreshDailyState);if(componentsListening){componentsListening=false;ComponentRepository.get(ui).remove(componentsChanged);}intervalOpen=false;qualityChoice.cancel(false);++generation;busy=false;daily.pause();}
    void save(Bundle state){
        state.putString("wall-draft-id",draftId);state.putString("wall-draft-source",draftSource);
        state.putBoolean("wall-expanded",expanded);state.putBoolean("wall-library",libraryOpen);
        state.putBoolean("wall-manage-weather",manageWeather);state.putBoolean("wall-interval-open",intervalOpen);
        state.putString("wall-error",error);state.putBoolean("wall-daily-details",details!=null);media.save(state);
    }
    void restore(Bundle state){
        if(state==null)return;
        draftId=state.getString("wall-draft-id","");draftSource=state.getString("wall-draft-source","");
        libraryOpen=state.getBoolean("wall-library");expanded=state.getBoolean("wall-expanded",libraryOpen);
        manageWeather=state.getBoolean("wall-manage-weather");intervalOpen=state.getBoolean("wall-interval-open");
        error=state.getString("wall-error","");media.restore(state);refresh();
        if(state.getBoolean("wall-daily-details"))details();
    }
    void destroy(){store.forgetDaily(dailyStateChanged);group.removeCallbacks(refreshDailyState);if(componentsListening){componentsListening=false;home.quiet.components.ComponentRepository.get(ui).remove(componentsChanged);}destroyed=true;++generation;if(details!=null){details.dialog.setOnDismissListener(null);details.dialog.dismiss();details=null;}daily.destroy();media.destroy();}
}
