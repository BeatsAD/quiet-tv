package home.quiet.tv;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.core.view.MarginLayoutParamsCompat;
import java.util.*;
import home.quiet.tv.data.DesktopSettingsSchema;
import home.quiet.tv.data.DesktopSettingsSchema.*;

/** Desktop controls share prototype geometry while HomeHeaderView keeps the original layout. */
final class DesktopDisplayPanel extends ManagementPanel implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final int SECTION_TAB_HINT_WIDTH=9;
    private boolean chinese,fixedGreeting;
    private DesktopSettingsStore desktopStore;
    private WeatherStore weatherStore;
    private GreetingEditorPanel greetingEditor;
    private HomeButtonEditor homeButtons;
    private HolidaySettingsPanel holidays;
    private DesktopSettingsRow homeInfoEntry,buttonsEntry,dockEntry,secondEntry,dockStyleEntry;
    private LinearLayout dockOptions,dockStyleOptions,homeEffects,secondEffects,infoOptionsGroup;
    private boolean secondScope;
    private ScreensaverDisplayControls saverControls;
    private DesktopWallpaperControls wallControls;
    private DesktopSettingsRow effectsEntry,styleEntry,openDetails;
    private final Map<DesktopSettingsRow,LinearLayout> details=new LinkedHashMap<>();
    private DisplayAppearanceChoice blurMode,homeInfo,forecastDays;
    private String[] infoOptions;
    private MediaRotationPicker rotationPicker;
    private WeatherSettingsSheet weatherEditor;
    private boolean wallScene;
    private DesktopMediaImportPanel mediaImport;
    private ScreensaverPreviewView saverPreview;
    private FrameLayout previewHost;
    private boolean previewReady;
    private boolean previewMemoryRequested;
    private ImageView previewPlaceholder;
    private Bitmap weatherCover;
    private androidx.core.view.OneShotPreDrawListener desktopNavigation;
    private TextView saverError;
    private boolean saverScene,mediaResumed;
    private DesktopSettingsRow homeButtonRow,addDockRow;
    private final ArrayList<DisplayAppearanceChoice> appearanceChoices=new ArrayList<>();
    private final Set<View> wiredFocus=Collections.newSetFromMap(new WeakHashMap<View,Boolean>());
    private final ViewTreeObserver.OnGlobalLayoutListener desktopGeometry=this::wireDesktop;
    private HomePreviewView preview;
    private TextView previewTitle;
    private PreviewFeedbackView previewFeedback;
    private String previewFocus="",saveError="";
    private boolean previewSecond;
    private enum Section {
        HOME(2,"外观与声音","Appearance & sound"), APPS(3,"应用布局","App layout"),
        MEDIA(1,"屏保和壁纸","Screensaver & wallpaper");

        // Saved IDs follow the original order, independently of the tab order.
        final int savedId;
        final String chineseTitle,englishTitle;
        Section(int savedId,String chineseTitle,String englishTitle) {
            this.savedId=savedId;
            this.chineseTitle=chineseTitle;
            this.englishTitle=englishTitle;
        }

        static Section fromSavedId(int id){
            if(id==4)return APPS; // Previous second screen tab.
            if(id==5)return MEDIA; // Previous screensaver tab.
            for(Section section:values())if(section.savedId==id)return section;
            return HOME;
        }
    }

    private final EnumMap<Section,LinearLayout> groups=new EnumMap<>(Section.class);
    private final EnumMap<Section,TextView> sectionTabs=new EnumMap<>(Section.class);
    private Section section=Section.HOME;
    private HorizontalScrollView tabScroll;
    private TextView moreLeft,moreRight;
    private ScrollView desktopScroll;
    private DesktopSettingsRow greeting;
    private SeekBar dockLimit,dockScale,dockMagnification;
    private String focusTag;
    private final Map<SeekBar,WallpaperAdjustment> adjustments=new LinkedHashMap<>();
    private WallpaperAdjustment activeAdjustment;
    private boolean cancellingBack;
    private int scrollY;
    private final Map<Toggle,DesktopSettingsRow> choices=new EnumMap<>(Toggle.class);
    private final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable refreshControlsTask=()->{if(showing)refreshControls();};
    private final Runnable changed=()->{main.removeCallbacks(refreshControlsTask);weatherEditor.syncPreview();saverControls.refresh();refreshControls();};
    private final Runnable mediaNamesChanged=()->{wallControls.refreshNames();saverControls.refreshNames();};
    DesktopDisplayPanel(AppManagementActivity activity){super(activity);}
    private String tr(String zh,String en){return activity.tr(zh,en);}
    private void scheduleRefreshControls(){main.removeCallbacks(refreshControlsTask);main.post(refreshControlsTask);}
    @Override public void onCreate(Bundle state){
        chinese=activity.chinese();fixedGreeting=activity.fixedGreeting();desktopStore=new DesktopSettingsStore(this);weatherStore=new WeatherStore(this);LegacyHomeKeyService.prepare(this);
        pageRoot=column();pageRoot.setClipChildren(false);pageRoot.setClipToPadding(false);activity.attachPanel(pageRoot);mediaImport=new DesktopMediaImportPanel(activity);weatherEditor=new WeatherSettingsSheet(activity,this::scheduleRefreshControls);makeDesktop();
        if(state!=null){
            focusTag=state.getString("focus");
            selectSection(Section.fromSavedId(state.getInt("section")));
            switchEffects(state.getBoolean("second-scope"));
            String saved=state.getString("media-details");
            if(saved==null)expandDetails(null,false);
            for(DesktopSettingsRow entry:details.keySet())if(entry.getTag().equals(saved))expandDetails(entry,false);
            if(openDetails==dockEntry&&state.getBoolean("dock-style"))expandDockStyle(true,false);
            if("desktop-section-wallpaper".equals(focusTag)||"desktop-section-saver".equals(focusTag))focusTag="desktop-section-media";
            else if("appearance-wall-mode".equals(focusTag))focusTag="wall-picker";
            else if("desktop-section-layout".equals(focusTag)||"desktop-section-feedback".equals(focusTag))focusTag="desktop-section-home";
            else if("desktop-section-second".equals(focusTag))focusTag="second-screen";
            else if("layout-classic".equals(focusTag)||"layout-gallery".equals(focusTag)||"appearance-layout".equals(focusTag))focusTag="appearance-home-layout";
            else if("key-sounds".equals(focusTag)||focusTag!=null&&focusTag.startsWith("appearance-key-sound-theme"))focusTag="appearance-key-sound-choice";
            else if("display-time".equals(focusTag))openClock();
            scrollY=state.getInt("scroll");greetingEditor.restoreState(state);homeButtons.restore(state);saverControls.restore(state);wallControls.restore(state);weatherEditor.restore(state);mediaImport.restore(state,(target,id,apply)->{if(target.equals("screensaver"))saverControls.imported(id,apply);else if(target.equals("wall"))saverControls.wallImported();else wallControls.imported(id,apply);});
        }
        else if(activity.getIntent().getBooleanExtra("desktop-background-entry",false)){
            selectSection(Section.MEDIA);
            focusTag=wallControls.openFromQuick();
        }else if(activity.getIntent().getBooleanExtra("desktop-clock-entry",false)){
            selectSection(Section.HOME);
            openClock();
        }
    }
    void openWallpaperSettings(){
        selectSection(Section.MEDIA);
        focusTag=wallControls.openFromQuick();
        focusManagementContent();
    }
    private DesktopSettingsRow setting(String name,String icon,String tag){return activity.setting(name,icon,tag);}
    private TextView desktopLabel(String text){return activity.section(text);}
    private LinearLayout group(LinearLayout controls,Section category){
        LinearLayout group=activity.listGroup();
        group.setVisibility(category==section?View.VISIBLE:View.GONE);
        groups.put(category,group);
        controls.addView(group,new LinearLayout.LayoutParams(-1,-2));
        return group;
    }

    private LinearLayout subgroup(LinearLayout parent){
        LinearLayout body=column();
        body.setClipChildren(false);
        parent.addView(body,new LinearLayout.LayoutParams(-1,-2));
        return body;
    }
    private DesktopSettingsRow detailsRow(LinearLayout parent,String title,String tag){
        DesktopSettingsRow row=setting(title,"",tag);
        row.displayStyle();row.tail("down");
        activity.addSetting(parent,row);
        LinearLayout body=subgroup(parent);
        body.setBackgroundDrawable(activity.surface(0x26071729,0x31041020,0x23ffffff,12));
        body.setVisibility(View.GONE);
        details.put(row,body);
        row.setOnClickListener(v->expandDetails(openDetails==row?null:row,true));
        return row;
    }
    private void expandDetails(DesktopSettingsRow entry,boolean focus){
        if(openDetails==entry)return;
        if(openDetails!=null){
            DesktopSettingsRow previous=openDetails;
            openDetails=null;
            if(focus&&entry==null)previous.requestFocusFromTouch();
            if(previous==homeInfoEntry)holidays.collapse();
            if(previous==dockEntry)expandDockStyle(false,false);
            previous.tail("down");
            details.get(previous).setVisibility(View.GONE);
        }
        openDetails=entry;
        if(entry!=null){
            if(section==Section.MEDIA&&wallControls.expanded())wallControls.collapse();
            LinearLayout body=details.get(entry);
            entry.tail("settings-up");
            body.setVisibility(View.VISIBLE);
            if(focus){
                // A newly visible slider needs its focus listener before the first focus event.
                updateDesktopNavigation();
                ArrayList<View[]> rows=new ArrayList<>();
                collectControls(body,rows);
                if(!rows.isEmpty())nearest(entry,rows.get(0),0).requestFocusFromTouch();
                revealGroup(body);
            }
        }
        refreshPinnedCount();
        wireDesktop();
    }
    private void revealGroup(LinearLayout body){
        body.post(()->{
            if(!body.isShown()||!body.hasFocus())return;
            int height=Math.min(body.getHeight()+px(8),desktopScroll.getHeight()-px(72));
            if(height>0)body.requestRectangleOnScreen(new Rect(0,0,body.getWidth(),height),true);
        });
    }
    private void expandDockStyle(boolean open,boolean focus){
        if(open==(dockStyleOptions.getVisibility()==View.VISIBLE))return;
        if(!open&&focus)dockStyleEntry.requestFocusFromTouch();
        dockStyleEntry.tail(open?"settings-up":"down");
        dockStyleOptions.setVisibility(open?View.VISIBLE:View.GONE);
        if(open&&focus){
            updateDesktopNavigation();
            dockScale.requestFocusFromTouch();
            revealGroup(dockStyleOptions);
        }
        wireDesktop();
    }
    private final DisplayAppearanceChoice.Preview choicePreview=new DisplayAppearanceChoice.Preview(){
        public void value(String key,Object value){if(preview!=null)preview.previewAppearance(key,value);renderPreviewFeedback();}
        public void clear(String key){if(preview!=null)preview.clearAppearancePreview(key);renderPreviewFeedback();}
    };
    private void makeMediaSettings(LinearLayout parent){
        LinearLayout wait=subgroup(parent),content=subgroup(parent);
        styleEntry=detailsRow(parent,tr("屏保样式","Screensaver style"),"saver-style");
        LinearLayout wallpaper=subgroup(parent);
        infoOptionsGroup=subgroup(parent);
        effectsEntry=detailsRow(parent,tr("桌面效果","Desktop effects"),"display-home-effects");
        wallControls=new DesktopWallpaperControls(activity,desktopStore,wallpaper,mediaImport,weatherEditor,this::showWallpaperPreview,this::mediaChanged);
        wallControls.library().onMulti(()->openRotation(false));
        saverControls=new ScreensaverDisplayControls(activity,wait,content,details.get(styleEntry),mediaImport,this::showSaverPreview,this::mediaChanged);
        if(saverControls.library()!=null)saverControls.library().onMulti(()->openRotation(true));

        LinearLayout effects=details.get(effectsEntry);
        DisplayAppearanceChoice scope=new DisplayAppearanceChoice(activity,"effect-scope",tr("调整范围","Adjust"),
            new String[]{"home","second"},chinese?new String[]{"首屏","第二屏"}:new String[]{"Home","Second screen"},
            new DisplayAppearanceChoice.Access(){
                public String read(){return secondScope?"second":"home";}
                public void save(String value){switchEffects("second".equals(value));showPreview(getCurrentFocus());}
            },false,choicePreview,this::wireDesktop).immediateSwitch().twoColumns();
        appearanceChoices.add(scope);
        effects.addView(scope);
        homeEffects=subgroup(effects);
        secondEffects=subgroup(effects);
        rangeControl(homeEffects,false,Range.BRIGHTNESS,"Brightness");
        rangeControl(homeEffects,false,Range.BLUR,"Blur");
        blurMode=new DisplayAppearanceChoice(activity,Option.BLUR.key,tr("模糊方式","Blur mode"),Option.BLUR.values,
            chinese?Option.BLUR.titles:new String[]{"Uniform blur","Progressive blur"},new DisplayAppearanceChoice.Access(){
                public String read(){return desktopStore.homeBlurMode();}
                public void save(String value)throws java.io.IOException{desktopStore.homeBlurMode(value);}
            },false,choicePreview,this::wireDesktop);
        addQuick(homeEffects,blurMode);
        rangeControl(homeEffects,false,Range.FADE,"Fade in");
        rangeControl(secondEffects,true,Range.BRIGHTNESS,"Brightness");
        rangeControl(secondEffects,true,Range.BLUR,"Blur");
        rangeControl(secondEffects,true,Range.FADE,"Fade in");
        switchEffects(false);

        forecastDays=new DisplayAppearanceChoice(activity,Option.DAYS.key,tr(Option.DAYS.title,"Forecast length"),
            Option.DAYS.values,chinese?Option.DAYS.titles:new String[]{"2 days","3 days","7 days"},new DisplayAppearanceChoice.Access(){
                public String read(){return desktopStore.forecastDays();}
                public void save(String value)throws java.io.IOException{desktopStore.savePhoneValue(DesktopSettingsStore.FORECAST_DAYS,value);}
            },false,choicePreview,this::wireDesktop);
        addQuick(infoOptionsGroup,forecastDays);
        mediaChanged();
    }
    private void switchEffects(boolean second){
        secondScope=second;
        homeEffects.setVisibility(second?View.GONE:View.VISIBLE);
        secondEffects.setVisibility(second?View.VISIBLE:View.GONE);
        updateEffectsSummary();
        wireDesktop();
    }
    private void updateEffectsSummary(){
        int brightness=desktopStore.adjustment(secondScope,Range.BRIGHTNESS);
        effectsEntry.value(tr("亮度 ","Brightness ")+brightness+"%");
    }
    private String currentInfo(){
        WallpaperStore walls=WallpaperStore.get(activity);
        return desktopStore.homeInfo(walls.dailyMovieSelected(),walls.weatherEnabled());
    }
    private void mediaChanged(){
        if(forecastDays==null)return;
        styleEntry.available(saverControls.library()!=null);
        styleEntry.value(saverControls.styleSummary());
        updateEffectsSummary();
        blurMode.setVisibility(desktopStore.adjustment(false,Range.BLUR)>0&&WallpaperGpuSupport.available(activity)?View.VISIBLE:View.GONE);
        WallpaperStore walls=WallpaperStore.get(activity);
        String[] options=desktopStore.homeInfoOptions(walls.dailyMovieSelected(),walls.weatherEnabled());
        if(!Arrays.equals(options,infoOptions)){
            infoOptions=options;
            boolean focused=homeInfo!=null&&homeInfo.hasFocus();
            if(homeInfo!=null){
                homeInfo.cancel(false);
                appearanceChoices.remove(homeInfo);
                infoOptionsGroup.removeView(homeInfo);
            }
            homeInfo=new DisplayAppearanceChoice(activity,"home-info",tr("桌面信息","Desktop info"),options,DesktopSettingsStore.homeInfoLabels(options,chinese),
                new DisplayAppearanceChoice.Access(){
                    public String read(){return currentInfo();}
                    public void save(String value)throws java.io.IOException{desktopStore.saveHomeInfo(value);}
                },false,choicePreview,this::wireDesktop).twoColumns().quickAdjust();
            appearanceChoices.add(homeInfo);
            infoOptionsGroup.addView(homeInfo,0,new LinearLayout.LayoutParams(-1,-2));
            if(focused)homeInfo.focusTrigger();
        }
        homeInfo.refreshConfirmed();
        boolean forecast="forecast".equals(currentInfo());
        if(!forecast&&forecastDays.hasFocus())homeInfo.focusTrigger();
        forecastDays.setVisibility(forecast?View.VISIBLE:View.GONE);
        wireDesktop();
    }

    private void makeDesktop(){
        LinearLayout desktop=row();
        desktop.setGravity(Gravity.TOP);
        desktop.setClipChildren(false);
        desktop.setClipToPadding(false);
        pageRoot.addView(desktop,new LinearLayout.LayoutParams(-1,-1));
        int inset=px(12.36f), top=px(11.88f), headerHeight=px(27), headerGap=px(5);
        LinearLayout left=column();
        left.setClipChildren(false);
        LinearLayout.LayoutParams leftPosition=new LinearLayout.LayoutParams(px(286),-1);
        int overflow=px(9);
        leftPosition.setMargins(-overflow,-overflow,-overflow,-overflow);
        // Preserve the column width and the preview position when moving the settings to the tab label.
        int start=px(ManagementUi.SETTINGS_TAB_LABEL_INSET)-inset;
        MarginLayoutParamsCompat.setMarginStart(leftPosition,start);
        MarginLayoutParamsCompat.setMarginEnd(leftPosition,-2*overflow-start);
        desktop.addView(left,leftPosition);
        LinearLayout.LayoutParams tabsPosition=new LinearLayout.LayoutParams(-1,headerHeight);
        tabsPosition.setMargins(inset,top,inset,0);
        left.addView(makeSectionTabs(),tabsPosition);

        desktopScroll=activity.settingsScroll();
        desktopScroll.setFocusable(false);
        desktopScroll.setVerticalScrollBarEnabled(false);
        desktopScroll.setClipToPadding(false);
        desktopScroll.setClipChildren(false);
        desktopScroll.setPadding(inset,headerGap,inset,px(14.76f));
        left.addView(desktopScroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls=column();
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        desktopScroll.addView(controls,new ScrollView.LayoutParams(-1,-2));
        makeMediaSettings(group(controls,Section.MEDIA));

        makeAppearance(group(controls,Section.HOME));
        makeApps(group(controls,Section.APPS));
        LinearLayout right=new LinearLayout(activity){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                super.onMeasure(widthSpec,heightSpec);if(previewHost==null||previewFeedback==null)return;
                int other=getPaddingTop()+getPaddingBottom();
                for(int i=0;i<getChildCount();i++){View child=getChildAt(i);if(child==previewHost||child.getVisibility()==View.GONE)continue;LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)child.getLayoutParams();other+=child.getMeasuredHeight()+p.topMargin+p.bottomMargin;}
                int available=Math.max(0,MeasureSpec.getSize(heightSpec)-other),width=Math.min(MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight(),Math.round(available*16f/9));
                previewHost.getLayoutParams().width=width;previewFeedback.getLayoutParams().width=width;super.onMeasure(widthSpec,heightSpec);
            }
        };right.setOrientation(LinearLayout.VERTICAL);right.setPadding(px(3.84f),top+leftPosition.topMargin,px(3.84f),0);right.setGravity(Gravity.TOP);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(0,-1,1);rp.leftMargin=px(8);desktop.addView(right,rp);
        previewTitle=desktopLabel(tr("桌面预览","Desktop preview"));
        previewTitle.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams titlePosition=new LinearLayout.LayoutParams(-2,headerHeight);
        titlePosition.bottomMargin=headerGap;
        right.addView(previewTitle,titlePosition);
        previewHost=new SurfaceCorners.Frame(activity){private final SettingsFocusDrawable border=new SettingsFocusDrawable(unit,11.52f,Color.TRANSPARENT,false,0x35ffffff);@Override protected void dispatchDraw(Canvas canvas){super.dispatchDraw(canvas);border.setBounds(0,0,getWidth(),getHeight());border.draw(canvas);}};previewHost.setBackgroundDrawable(surface(0xff000000,0xff000000,0,11.52f));UiCompat.clipOutline(previewHost);right.addView(previewHost,new LinearLayout.LayoutParams(-1,-2));
        showPreviewPlaceholder(desktopCover(activity.getIntent().getBooleanExtra("desktop-background-entry",false)));
        previewFeedback=new PreviewFeedbackView(activity);
        LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-1,-2);fp.topMargin=px(12);right.addView(previewFeedback,fp);
        updatePreviewInsets();
        saverError=muted("",12);saverError.setTextColor(UiPalette.TEXT);saverError.setVisibility(View.GONE);right.addView(saverError);
        desktopScroll.getViewTreeObserver().addOnGlobalLayoutListener(desktopGeometry);wireDesktop();activity.afterContentReady(()->{previewReady=true;wallControls.firstDrawReady();if(mediaResumed)showCurrentPreview();});activity.contentReady("desktop_settings",pageRoot);
    }
    private void updatePreviewInsets(){
        boolean frosted=activity.frostedSettings();
        ViewGroup.LayoutParams title=previewTitle.getLayoutParams();
        int width=frosted?ViewGroup.LayoutParams.MATCH_PARENT:ViewGroup.LayoutParams.WRAP_CONTENT;
        if(title.width!=width){title.width=width;previewTitle.setLayoutParams(title);}
        int side=frosted?0:px(8),vertical=frosted?0:px(3);
        previewTitle.setPadding(side,0,side,0);
        previewFeedback.setPadding(side,vertical,side,vertical);
    }
    private View makeSectionTabs(){
        FrameLayout bar=new FrameLayout(activity);
        bar.setBackgroundDrawable(surface(0x1affffff,0x10ffffff,UiPalette.EDGE,999));
        activity.settingsGlass(bar,999,LiquidGlassLens.Surface.SETTINGS);
        int inset=px(2),hintWidth=px(SECTION_TAB_HINT_WIDTH);
        bar.setPadding(inset,inset,inset,inset);
        tabScroll=new HorizontalScrollView(activity){
            @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
                super.onLayout(changed,l,t,r,b);
                if(changed)revealSection();
                updateTabHints();
            }
            @Override protected void onScrollChanged(int x,int y,int oldX,int oldY){
                super.onScrollChanged(x,y,oldX,oldY);
                updateTabHints();
            }
        };
        tabScroll.setFocusable(false);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setHorizontalFadingEdgeEnabled(true);
        tabScroll.setFadingEdgeLength(hintWidth);
        tabScroll.setFillViewport(true);
        bar.addView(tabScroll,new FrameLayout.LayoutParams(-1,-1));
        SettingsTabBar strip=activity.settingsTabs();
        tabScroll.addView(strip,new FrameLayout.LayoutParams(-2,-1));
        Section[] sections=Section.values();
        for(Section category:sections){
            SettingsTabBar.Tab tab=activity.settingsTab(strip,tr(category.chineseTitle,category.englishTitle),()->{
                strip.requestKeyFocus(sectionTabs.get(category),true);
                selectSection(category);
                revealSection();
            });
            tab.setTag("desktop-section-"+category.name().toLowerCase(Locale.ROOT));
            tab.setId(androidx.core.view.ViewCompat.generateViewId());
            tab.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(11));
            tab.setPadding(px(3),0,px(3),0);
            tab.setFocusableInTouchMode(true);
            tab.setSelected(category==section);
            tab.setOnFocusChangeListener((view,focused)->{if(focused){selectSection(category);revealSection();}});
            tab.setOnKeyListener((view,key,event)->{
                if(key!=KeyEvent.KEYCODE_DPAD_DOWN)return false;
                if(event.getAction()==KeyEvent.ACTION_DOWN)enterSection(view);
                return true;
            });
            strip.addView(tab,new LinearLayout.LayoutParams(-2,-1,1));
            sectionTabs.put(category,tab);
        }
        for(int i=0;i<sections.length;i++){
            TextView tab=sectionTabs.get(sections[i]);
            tab.setNextFocusUpId(managementTab().getId());
            tab.setNextFocusLeftId(sectionTabs.get(sections[Math.max(0,i-1)]).getId());
            tab.setNextFocusRightId(sectionTabs.get(sections[Math.min(sections.length-1,i+1)]).getId());
        }
        moreLeft=center("‹",12);
        moreRight=center("›",12);
        androidx.core.view.ViewCompat.setImportantForAccessibility(moreLeft,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);
        androidx.core.view.ViewCompat.setImportantForAccessibility(moreRight,androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.addView(moreLeft,new FrameLayout.LayoutParams(hintWidth,-1,Gravity.LEFT));
        bar.addView(moreRight,new FrameLayout.LayoutParams(hintWidth,-1,Gravity.RIGHT));
        return bar;
    }

    private void updateTabHints(){
        if(moreLeft==null)return;
        moreLeft.setVisibility(tabScroll.canScrollHorizontally(-1)?View.VISIBLE:View.INVISIBLE);
        moreRight.setVisibility(tabScroll.canScrollHorizontally(1)?View.VISIBLE:View.INVISIBLE);
    }

    private void revealSection(){
        View tab=sectionTabs.get(section);
        int start=tabScroll.getScrollX(), width=tabScroll.getWidth();
        if(width==0)return;
        // Keep the selected label clear of the overlay arrows without adding space at either end.
        int hintWidth=px(SECTION_TAB_HINT_WIDTH);
        int clearLeft=Math.max(0,tab.getLeft()-hintWidth);
        int clearRight=Math.min(tabScroll.getChildAt(0).getWidth(),tab.getRight()+hintWidth);
        if(clearLeft<start)tabScroll.scrollTo(clearLeft,0);
        else if(clearRight>start+width)tabScroll.scrollTo(clearRight-width,0);
        updateTabHints();
    }

    private void openClock(){
        expandDetails(homeInfoEntry,false);
        focusTag="appearance-"+Option.TIME.key;
    }

    private void selectSection(Section next){
        if(section==next)return;
        expandDetails(null,false);
        if(section==Section.MEDIA){
            saverControls.collapseGreeting();
            wallControls.collapse();
        }
        groups.get(section).setVisibility(View.GONE);
        sectionTabs.get(section).setSelected(false);
        section=next;
        holidays.home(section==Section.HOME);
        groups.get(section).setVisibility(View.VISIBLE);
        sectionTabs.get(section).setSelected(true);
        if(section==Section.APPS)expandDetails(dockEntry,false);
        scrollY=0;
        desktopScroll.scrollTo(0,0);
        wireDesktop();
        if(showing)showCurrentPreview();
    }

    private void enterSection(View from){
        ArrayList<View[]> rows=new ArrayList<>();
        collectControls(groups.get(section),rows);
        if(!rows.isEmpty())nearest(from,rows.get(0),0).requestFocus();
    }

    private void openRotation(boolean saver){
        if(rotationPicker!=null||!saver&&wallControls.busy())return;
        DesktopMediaLibrary library=saver?saverControls.library():wallControls.library();
        LinearLayout left=(LinearLayout)desktopScroll.getParent();
        saverScene=saver;wallScene=!saver;
        rotationPicker=new MediaRotationPicker(activity,library,saver,new MediaRotationPicker.Host(){
            @Override public void preview(String id){
                if(saver){
                    ScreensaverSettings current=ScreensaverStore.get(activity).current();
                    if(current!=null)showSaverPreview(current.media(id),id);
                }else showWallpaperPreview(id,false,true,true,"");
            }
            @Override public void hintsChanged(){renderPreviewFeedback();}
            @Override public void close(boolean applied){closeRotation(applied);}
        });
        LinearLayout.LayoutParams position=new LinearLayout.LayoutParams(-1,0,1);
        position.setMargins(px(12.36f),px(6),px(12.36f),px(14.76f));
        left.addView(rotationPicker,position);
        desktopScroll.setVisibility(View.GONE);
        rotationPicker.begin();
    }
    private void closeRotation(boolean applied){
        MediaRotationPicker editor=rotationPicker;
        rotationPicker=null;
        editor.release();
        ((ViewGroup)editor.getParent()).removeView(editor);
        desktopScroll.setVisibility(View.VISIBLE);
        if(applied){
            if(editor.saver)saverControls.rotationApplied();else wallControls.rotationApplied();
        }else{
            (editor.saver?saverControls.library():wallControls.library()).focusMulti();
            if(editor.saver)saverControls.showPreview();else wallControls.showPreview();
        }
        wireDesktop();renderPreviewFeedback();
    }
    private void showCurrentPreview(){
        if(rotationPicker!=null){rotationPicker.restorePreview();return;}
        if(desktopScroll.hasFocus()){
            showPreview(getCurrentFocus());
            return;
        }
        previewFocus="";
        View target;
        switch(section){
            case MEDIA: target=pageRoot.findViewWithTag("wall-picker");break;
            default: target=null;
        }
        showPreview(target);
    }

    private Bitmap desktopCover(boolean fromQuick){
        // HOME may still be paused on the fixed wallpaper from before weather was applied here.
        if(WallpaperStore.get(activity).weatherEnabled()
                &&home.quiet.components.ComponentManifest.WEATHER_STATIC.equals(WeatherWallpaperMode.selected(activity))){
            if(weatherCover!=null)return weatherCover;
            if(HomeActivity.staticWeatherPreviewKey().isEmpty())return null;
        }
        return fromQuick?activity.entryBackdrop():HomeActivity.previewSnapshot();
    }
    private void showPreviewPlaceholder(Bitmap image){
        previewPlaceholder=new ImageView(activity){
            @Override protected void onMeasure(int w,int h){
                int width=MeasureSpec.getSize(w);
                setMeasuredDimension(width,Math.round(width*9f/16));
            }
        };
        previewPlaceholder.setScaleType(ImageView.ScaleType.FIT_XY);
        previewPlaceholder.setImageBitmap(image);
        previewHost.addView(previewPlaceholder,new FrameLayout.LayoutParams(-1,-2));
    }
    private void clearPreviewPlaceholder(){
        if(previewPlaceholder==null)return;
        previewPlaceholder.setImageDrawable(null);
        previewHost.removeView(previewPlaceholder);
        previewPlaceholder=null;
    }
    private void ensureDesktopPreview(){
        if(preview!=null||!previewReady)return;
        if(previewPlaceholder==null)showPreviewPlaceholder(desktopCover(false));
        weatherCover=null;
        HomePreviewView created=new HomePreviewView(activity,chinese,fixedGreeting);
        preview=created;
        holidays.desktop(created);
        created.showSecondScreen(previewSecond);
        created.showDockSlots(dockLimit.hasFocus()||addDockRow.hasFocus());
        created.observeDockLayout(()->{adjustments.get(dockScale).maximum(created.maximumDockScale());refreshPinnedCount();renderPreviewFeedback();});
        previewHost.addView(created,0,new FrameLayout.LayoutParams(-1,-2));
        created.sync.observe(this::renderPreviewFeedback);
        created.observeMessages(text->{if(preview==created&&!saverScene)previewNotice(text);});
        created.observePoster(()->{if(preview==created&&wallControls!=null)wallControls.refreshLibrary();});
        created.firstFrameReady(()->{if(preview==created)clearPreviewPlaceholder();});
    }
    private void resumeMediaPreview(){
        if(!mediaResumed||!previewReady)return;
        if(saverScene){
            if(saverPreview!=null)saverPreview.resume();
        }else{
            ensureDesktopPreview();
            preview.resume();
        }
    }
    private void ensureSaverPreview(){if(saverPreview!=null)return;saverPreview=new ScreensaverPreviewView(activity,this::previewNotice,()->saverControls.refreshLibrary());saverPreview.sync.observe(this::renderPreviewFeedback);saverPreview.setVisibility(View.GONE);previewHost.addView(saverPreview,new FrameLayout.LayoutParams(-1,-2));}
    private void releaseDesktopPreview(){
        clearPreviewPlaceholder();
        HomePreviewView previous=preview;
        if(previous==null)return;
        if(saverScene&&mediaResumed)weatherCover=previous.staticWeatherCover();
        holidays.desktop(null);
        preview=null;
        previous.destroy();
        previewHost.removeView(previous);
    }
    private void releaseSaverPreview(){
        ScreensaverPreviewView previous=saverPreview;
        if(previous==null)return;
        saverPreview=null;
        previous.destroy();
        previewHost.removeView(previous);
    }
    private final Runnable releaseStoppedPreviews=()->{
        if(mediaResumed)return;
        weatherCover=null;
        releaseDesktopPreview();
        releaseSaverPreview();
    };
    private static String rangeText(Range range,int value){
        if(range.isAppCount())return Integer.toString(value);
        return range==Range.FADE?String.format(java.util.Locale.ROOT,"%.1fs",value/1000f):value+"%";
    }
    private SeekBar rangeControl(LinearLayout parent,boolean second,Range range,String english){
        String property=range.key,caption=tr(range==Range.DOCK_LIMIT?"应用数量":range==Range.SCALE?"应用栏大小":range.title,english);
        boolean fade=range==Range.FADE,appearance=!range.isWallpaperEffect();
        int minimum=range.min,maximum=range.max,step=range.step,scale=fade?step:1,increment=step/scale;
        LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);line.setClipChildren(false);line.setClipToPadding(false);line.setPadding(px(9.6f),0,px(9.6f),0);parent.addView(line,new LinearLayout.LayoutParams(-1,px(42)));
        LinearLayout captionBox=column();captionBox.setGravity(Gravity.CENTER_VERTICAL);TextView name=label(caption,13);name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,12.48f*unit);name.setSingleLine(true);captionBox.addView(name,new LinearLayout.LayoutParams(-1,-2));line.addView(captionBox,new LinearLayout.LayoutParams(0,-1,1));
        // Extra space lets the lens swell past either endpoint. Native SeekBar input and
        // the non-glass thumb keep their original centres and travel.
        int inset=px(9),padding=QuickControlSliderGlass.paddingForThumb(inset),extra=padding-inset;
        SeekBar slider=new SeekBar(activity){
            final QuickControlSliderGlass glass=new QuickControlSliderGlass(inset/14f);
            @Override public boolean dispatchKeyEvent(KeyEvent event){
                glass.key(this,event);
                return super.dispatchKeyEvent(event);
            }
            @Override public boolean onTouchEvent(MotionEvent event){
                glass.touch(this,event);
                return super.onTouchEvent(event);
            }
            @Override protected void onDetachedFromWindow(){glass.reset();super.onDetachedFromWindow();}
            @Override protected void onFocusChanged(boolean focused,int direction,Rect previous){
                super.onFocusChanged(focused,direction,previous);
                if(!focused&&glass!=null)glass.reset();
            }
            @Override protected synchronized void onDraw(Canvas canvas){
                if(!GlassStyle.liquidActive()){super.onDraw(canvas);return;}
                int save=canvas.save();
                if(android.os.Build.VERSION.SDK_INT>=17&&getLayoutDirection()==View.LAYOUT_DIRECTION_RTL){canvas.translate(getWidth(),0);canvas.scale(-1,1);}
                glass.draw(canvas,getWidth(),getHeight(),getMax()==0?0:getProgress()/(float)getMax(),
                        hasFocus()&&hasWindowFocus()?Color.BLACK:Color.WHITE,isEnabled());
                canvas.restoreToCount(save);
            }
            @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(!focused)glass.reset();WallpaperAdjustment adjustment=adjustments.get(this);if(adjustment!=null){SettingsFocusMotion.row(adjustment.line,focused&&hasFocus());adjustment.style();}}};slider.setId(androidx.core.view.ViewCompat.generateViewId());slider.setTag(appearance?"appearance-"+property:(second?"second":"home")+"-wallpaper-"+property);slider.setMax((maximum-minimum)/scale);slider.setKeyProgressIncrement(increment);slider.setFocusable(true);slider.setFocusableInTouchMode(true);
        slider.setContentDescription((second?tr("第二屏应用","Second-screen apps"):tr("首页应用","Home apps"))+"  "+caption);slider.setBackgroundDrawable(ControlStyle.action(unit,9,Color.TRANSPARENT,0));
        GradientDrawable track=new GradientDrawable();track.setColor(0x33ffffff);track.setCornerRadius(px(2));track.setSize(px(1),px(4));
        GradientDrawable progress=new GradientDrawable();progress.setColor(UiPalette.SLIDER_PROGRESS);progress.setCornerRadius(px(2));progress.setSize(px(1),px(4));
        LayerDrawable rail=new LayerDrawable(new Drawable[]{track,new ClipDrawable(progress,Gravity.START,ClipDrawable.HORIZONTAL)}){
            @Override protected void onBoundsChange(Rect bounds){int top=bounds.centerY()-px(2);super.onBoundsChange(new Rect(bounds.left,top,bounds.right,top+px(4)));}
        };rail.setId(0,android.R.id.background);rail.setId(1,android.R.id.progress);slider.setProgressDrawable(rail);
        GradientDrawable thumb=new GradientDrawable();thumb.setColor(Color.WHITE);thumb.setCornerRadius(px(9));thumb.setSize(px(18),px(18));slider.setThumb(thumb);slider.setThumbOffset(inset);slider.setPadding(padding,0,padding,0);if(android.os.Build.VERSION.SDK_INT>=21)slider.setSplitTrack(false);
        LinearLayout.LayoutParams sliderSize=new LinearLayout.LayoutParams(px(86.4f)+2*extra,-1);
        sliderSize.leftMargin=sliderSize.rightMargin=-extra;
        line.addView(slider,sliderSize);TextView value=muted(rangeText(range,minimum),13);value.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,10.08f*unit);value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams vp=new LinearLayout.LayoutParams(px(30.72f),-1);vp.leftMargin=px(6.24f);line.addView(value,vp);
        line.setBackgroundDrawable(new SettingsFocusDrawable(unit,12,Color.TRANSPARENT,true));slider.setBackgroundColor(Color.TRANSPARENT);
        WallpaperAdjustment adjustment=new WallpaperAdjustment(slider,line,name,value,track,progress,thumb,second,range,caption,scale,appearance);
        adjustments.put(slider,adjustment);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int amount,boolean fromUser){int actual=minimum+amount*scale;if(fromUser){adjustment.begin();adjustment.preview(minimum+Math.round((actual-minimum)/(float)step)*step);}else adjustment.describe(actual);}
            public void onStartTrackingTouch(SeekBar bar){bar.requestFocus();showPreview(bar);adjustment.begin();}
            public void onStopTrackingTouch(SeekBar bar){adjustment.commit();}
        });
        slider.setOnTouchListener((v,event)->{if(event.getAction()==MotionEvent.ACTION_CANCEL)adjustment.cancel();return false;});
        slider.setOnKeyListener((v,key,event)->{
            boolean confirm=key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER;
            if(confirm){if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0){if(adjustment.draft.editing())adjustment.commit();else adjustment.begin();}if(event.getAction()==KeyEvent.ACTION_UP)KeyFeedback.confirm(activity);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){
                if(event.getAction()==KeyEvent.ACTION_DOWN){adjustment.begin();int before=adjustment.draft.value();adjustment.draft.move(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1,!range.isAppCount()&&event.getRepeatCount()>0?event.getEventTime()-event.getDownTime():0);if(before!=adjustment.draft.value()){adjustment.preview(adjustment.draft.value());KeyFeedback.moved(activity);}}return true;
            }
            if(adjustment.draft.editing()&&(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN)){if(event.getAction()==KeyEvent.ACTION_DOWN)return !adjustment.commit();return true;}return false;
        });return slider;
    }
    private final class WallpaperAdjustment {
        final SeekBar slider;final LinearLayout line;final TextView name,value;final GradientDrawable track,progress,thumb;
        final boolean second,appearance;final Range range;final String property,caption;final int minimum,scale;final SettingsRangeDraft draft;
        int maximum;
        WallpaperAdjustment(SeekBar slider,LinearLayout line,TextView name,TextView value,GradientDrawable track,GradientDrawable progress,GradientDrawable thumb,boolean second,Range range,String caption,int scale,boolean appearance){
            this.slider=slider;this.line=line;this.name=name;this.value=value;this.track=track;this.progress=progress;this.thumb=thumb;this.second=second;this.appearance=appearance;this.range=range;this.property=range.key;this.caption=caption;this.minimum=range.min;this.maximum=range.max;this.scale=scale;draft=new SettingsRangeDraft(minimum,maximum,range.step);
        }
        int committed(){return desktopStore.adjustment(second,range);}
        boolean saving;
        void begin(){if(saving||activeAdjustment==this&&draft.editing())return;cancelAdjustment();showPreview(slider);draft.begin(committed());activeAdjustment=this;saveError="";render(draft.value());renderPreviewFeedback();}
        void preview(int candidate){draft.preview(candidate);render(draft.value());if(preview!=null){if(appearance)preview.previewAppearance(property,draft.value());else preview.previewEffect(second,property,draft.value());}renderPreviewFeedback();}
        void maximum(int limit){if(maximum==limit)return;maximum=limit;int before=draft.value();draft.maximum(limit);slider.setMax((limit-minimum)/scale);render(draft.editing()?draft.value():committed());if(draft.editing()&&before!=draft.value()&&preview!=null)preview.previewAppearance(property,draft.value());}
        void render(int current){current=Math.max(minimum,Math.min(maximum,current));slider.setProgress((current-minimum)/scale);describe(current);style();}
        void describe(int current){String text=rangeText(range,current);value.setText(text);slider.setContentDescription((appearance?"":(second?tr("第二屏背景","Second-screen background"):tr("首页背景","Home background"))+"  ")+caption+"  "+text+"  "+(draft.editing()?tr("左右调整  确定保存  上下保存并切换  返回取消","Left/right to adjust, OK to save, up/down to save and move, Back to cancel"):tr("左右调整","Left/right to adjust")));}
        boolean commit(){
            if(activeAdjustment!=this||!draft.editing())return true;int candidate=draft.value(),original=draft.original(),expected=draft.base();
            draft.commit();activeAdjustment=null;saveError="";
            if(candidate==original){finishSave(committed());return true;}
            saving=true;activity.saveSetting(()->desktopStore.saveAdjustment(second,range,candidate,expected),error->{saving=false;if(error.isEmpty()){finishSave(candidate);if(range!=Range.DOCK_LIMIT)success(tr("外观设置已保存","Appearance saved"));}else{if(activeAdjustment==null&&preview!=null){if(appearance)preview.clearAppearancePreview(property);else preview.clearEffectPreview();}render(committed());previewSaveFailed(error);}});
            render(candidate);renderPreviewFeedback();return true;
        }
        private void finishSave(int candidate){if(activeAdjustment==null&&preview!=null){if(appearance)preview.clearAppearancePreview(property);else preview.clearEffectPreview();if("fade".equals(property))preview.fadeIn(candidate);}render(candidate);renderPreviewFeedback();}

        void cancel(){if(activeAdjustment!=this||!draft.editing())return;draft.cancel();activeAdjustment=null;saveError="";if(preview!=null){if(appearance)preview.clearAppearancePreview(property);else preview.clearEffectPreview();}render(committed());renderPreviewFeedback();}
        void focus(boolean focused){if(!focused)cancel();line.setActivated(focused);SettingsFocusMotion.row(line,focused);style();}
        void style(){boolean focused=slider.hasFocus()&&slider.hasWindowFocus(),editing=focused&&draft.editing();name.setTextColor(focused?UiPalette.INK:UiPalette.TEXT);value.setTextColor(focused?UiPalette.INK_SECONDARY:UiPalette.SECONDARY);track.setColor(focused?0x26000000:0x33ffffff);progress.setColor(focused?UiPalette.SLIDER_PROGRESS_FOCUSED:UiPalette.SLIDER_PROGRESS);thumb.setColor(Color.WHITE);thumb.setStroke(px(editing?1.5f:.5f),editing?0x40007aff:focused?0x26000000:0x14000000);}
    }
    private void cancelAdjustment(){if(activeAdjustment!=null)activeAdjustment.cancel();}
    private void addQuick(LinearLayout parent,DisplayAppearanceChoice choice){
        appearanceChoices.add(choice);
        parent.addView(choice.quickAdjust().twoColumns(),new LinearLayout.LayoutParams(-1,-2));
    }
    private void quick(LinearLayout parent,Option option,String zh,String en,String... english){
        addQuick(parent,new DisplayAppearanceChoice(activity,desktopStore,option.key,tr(zh,en),option.values,
                chinese?option.titles:english,choicePreview,this::wireDesktop));
    }
    private void makeAppearance(LinearLayout first){
        addQuick(first,new DisplayAppearanceChoice(activity,Option.LAYOUT.key,tr("桌面布局","Desktop layout"),
            Option.LAYOUT.values,chinese?Option.LAYOUT.titles:new String[]{"Classic","Gallery"},
            new DisplayAppearanceChoice.Access(){
                public String read(){return desktopStore.layout();}
                public void save(String value){desktopStore.layout(value);}
            },false,choicePreview,this::wireDesktop));
        addQuick(first,new DisplayAppearanceChoice(activity,desktopStore,GlassStyle.KEY,tr("玻璃效果","Glass effect"),
            GlassStyle.IDS,chinese?DesktopSettingsSchema.GLASS_TITLES:new String[]{"Translucent","Frosted glass","Liquid glass"},
            choicePreview,this::wireDesktop));
        quick(first,Option.SHAPE,"图标外形","Icon shape","Rectangle","Square","Circle");
        quick(first,Option.FOCUS,"焦点样式","Focus style","Default","Outline");
        addQuick(first,new DisplayAppearanceChoice(activity,"key-sound-choice",tr("按键音","Key sounds"),
            KeySoundTheme.choiceIds(),KeySoundTheme.choiceTitles(chinese),new DisplayAppearanceChoice.Access(){
                public String read(){return desktopStore.keySoundChoice();}
                public void save(String value)throws java.io.IOException{desktopStore.keySoundChoice(value);}
            },false,new DisplayAppearanceChoice.Preview(){
                public void value(String key,Object value){
                    if(KeyFeedback.isDirectionPress()||!value.equals(desktopStore.keySoundChoice()))
                        KeySounds.preview(activity,(String)value);
                    renderPreviewFeedback();
                }
                public void clear(String key){KeySounds.cancelPreview();renderPreviewFeedback();}
            },this::wireDesktop).saveAsync());

        homeInfoEntry=detailsRow(first,tr("首屏信息","Home info"),"home-info-group");
        LinearLayout info=details.get(homeInfoEntry);
        greeting=setting(tr("问候语与头像","Greeting and avatar"),"desktop","greeting");
        greeting.displayStyle();greeting.tail("arrow");
        greetingEditor=new GreetingEditorPanel(activity,desktopStore,fixedGreeting?tr("欢迎回家","Welcome home"):"",this::refreshControls);
        greeting.setOnClickListener(v->greetingEditor.show());activity.addSetting(info,greeting);
        quick(info,Option.TIME,"时间","Time","Off","HH:mm","HH:mm:ss");
        quick(info,Option.DATE,"日期","Date","Off","Solar","Solar + lunar");
        choice(info,Toggle.WEATHER,"天气","Weather");
        holidays=new HolidaySettingsPanel(activity,info,chinese,fixedGreeting,()->{wireDesktop();renderPreviewFeedback();});

        buttonsEntry=detailsRow(first,tr("顶部按钮","Top buttons"),"top-buttons");
        LinearLayout buttons=details.get(buttonsEntry);
        homeButtonRow=setting(tr("首页按钮","Home buttons"),"","home-button-config");
        homeButtonRow.displayStyle();homeButtonRow.tail("arrow");activity.addSetting(buttons,homeButtonRow);
        homeButtons=new HomeButtonEditor(activity,this::refreshControls,()->homeButtonRow.requestFocusFromTouch());
        homeButtonRow.setOnClickListener(v->homeButtons.show(null));
        quick(buttons,Option.CONTROL,"快捷控制按钮","Quick controls","Always visible","On focus");
    }
    private void makeApps(LinearLayout apps){
        dockEntry=detailsRow(apps,tr("首屏应用栏","Home app bar"),"home-apps");
        LinearLayout dock=details.get(dockEntry);
        choice(dock,Toggle.APPS,"显示应用栏","Show app bar");
        dockOptions=subgroup(dock);
        dockLimit=rangeControl(dockOptions,false,Range.DOCK_LIMIT,"App count");
        addDockRow=setting(tr("管理首屏应用","Manage Dock apps"),"","dock-add");
        addDockRow.displayStyle();addDockRow.tail("arrow");addDockRow.setOnClickListener(v->manageDock());
        activity.addSetting(dockOptions,addDockRow);
        quick(dockOptions,Option.TITLES,"应用名称","App names","Hidden","Below","Top left");
        dockStyleEntry=setting(tr("应用栏样式","App bar style"),"","dock-style");
        dockStyleEntry.displayStyle();dockStyleEntry.tail("down");activity.addSetting(dockOptions,dockStyleEntry);
        dockStyleOptions=subgroup(dockOptions);
        dockStyleOptions.setVisibility(View.GONE);
        dockStyleOptions.setBackgroundDrawable(activity.surface(0x26071729,0x31041020,0x23ffffff,12));
        dockStyleEntry.setOnClickListener(v->expandDockStyle(dockStyleOptions.getVisibility()!=View.VISIBLE,true));
        dockScale=rangeControl(dockStyleOptions,false,Range.SCALE,"Size");
        choice(dockStyleOptions,Toggle.BACKGROUND,"应用栏背景","Background");
        choice(dockStyleOptions,Toggle.MAGNIFY,"聚焦放大","Focus zoom");
        dockMagnification=rangeControl(dockStyleOptions,false,Range.MAGNIFICATION,"Magnification");
        choice(dockOptions,Toggle.SHELF,"顶部内容预览","Top Shelf");

        secondEntry=detailsRow(apps,tr("第二屏","Second screen"),"second-screen");
        LinearLayout second=details.get(secondEntry);
        rangeControl(second,true,Range.COLUMNS,"Apps per row");
        choice(second,Toggle.NAMES,"显示应用名称","Show app names");
        choice(second,Toggle.HIDE_HOME,"不重复显示首屏应用","Hide Home apps");
        addQuick(second,new DisplayAppearanceChoice(activity,Toggle.RECENT.key,tr("排列顺序","Sort order"),
            new String[]{"manual","recent"},chinese?new String[]{"手动","最近使用"}:new String[]{"Manual","Recent"},
            new DisplayAppearanceChoice.Access(){
                public String read(){return desktopStore.recentApps()?"recent":"manual";}
                public void save(String value)throws java.io.IOException{
                    desktopStore.saveToggle(Toggle.RECENT,"recent".equals(value));
                    PhoneSettingsSession.get(activity).configurationChanged();
                }
            },false,choicePreview,this::wireDesktop));
    }
    private void choice(LinearLayout parent,Toggle toggle,String zh,String english){
        String key=toggle.key.startsWith("show-")?toggle.key.substring(5):toggle.key;
        DesktopSettingsRow row=setting(tr(zh,english),"","display-"+key);
        row.displayStyle();
        row.checked(false);
        row.setOnClickListener(v->{
            showPreview(v);
            saveError="";
            boolean value=!row.checked();
            try{
                if(toggle==Toggle.WEATHER){weatherStore.enabled(value);activity.weatherSettingsChanged();}
                else desktopStore.saveToggle(toggle,value);
                if(toggle==Toggle.HIDE_HOME)PhoneSettingsSession.get(activity).configurationChanged();
            }catch(java.io.IOException error){previewSaveFailed(error.getMessage());}
            refreshControls();
        });
        choices.put(toggle,row);
        activity.addSetting(parent,row);
    }
    private void collectControls(View view,List<View[]> rows){
        if(view.getVisibility()!=View.VISIBLE)return;
        if(view instanceof DisplayAppearanceChoice){
            rows.addAll(((DisplayAppearanceChoice)view).navigation());
            return;
        }
        if(view.isFocusable()&&view.isEnabled()){
            rows.add(new View[]{view});
            return;
        }
        if(view instanceof LinearLayout&&((LinearLayout)view).getOrientation()==LinearLayout.HORIZONTAL){
            ArrayList<View> segment=new ArrayList<>();
            LinearLayout line=(LinearLayout)view;
            for(int i=0;i<line.getChildCount();i++)collectHorizontalControl(line.getChildAt(i),segment);
            if(segment.size()>1){
                rows.add(segment.toArray(new View[0]));
                return;
            }
        }
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)collectControls(group.getChildAt(i),rows);
        }
    }
    private void collectHorizontalControl(View view,List<View> segment){
        if(view.getVisibility()!=View.VISIBLE)return;
        if(view.isFocusable()&&view.isEnabled()){
            segment.add(view);
        }else if(view instanceof SettingsTabBar){
            // The capsule groups the tabs visually while their focus stays in the parent row.
            SettingsTabBar tabs=(SettingsTabBar)view;
            for(int i=0;i<tabs.getChildCount();i++)collectHorizontalControl(tabs.getChildAt(i),segment);
        }
    }
    private void wireDesktop(){
        if(desktopScroll==null||desktopNavigation!=null)return;
        desktopNavigation=androidx.core.view.OneShotPreDrawListener.add(desktopScroll,()->{desktopNavigation=null;updateDesktopNavigation();});
    }
    private void updateDesktopNavigation(){
        ArrayList<View[]> rows=new ArrayList<>();collectControls(groups.get(section),rows);
        for(View[] row:rows)for(View view:row)if(view.getId()==View.NO_ID)view.setId(androidx.core.view.ViewCompat.generateViewId());
        for(int r=0;r<rows.size();r++)for(int c=0;c<rows.get(r).length;c++){
            View v=rows.get(r)[c];
            if(wiredFocus.add(v)){
                View.OnFocusChangeListener original=v.getOnFocusChangeListener();
                v.setOnFocusChangeListener((view,focused)->{
                    if(original!=null)original.onFocusChange(view,focused);
                    WallpaperAdjustment adjustment=adjustments.get(view);
                    if(adjustment!=null)adjustment.focus(focused);
                    if(focused)showPreview(view);
                    else if(view==choices.get(Toggle.SHELF))renderPreviewFeedback();
                    if(preview!=null&&view==dockMagnification)preview.demoDock(focused);
                    if(view==dockLimit||view==addDockRow){
                        if(preview!=null)preview.showDockSlots(focused);
                        renderPreviewFeedback();
                    }
                });
            }
            v.setNextFocusLeftId(rows.get(r)[Math.max(0,c-1)].getId());
            v.setNextFocusRightId(rows.get(r)[Math.min(rows.get(r).length-1,c+1)].getId());
            v.setNextFocusUpId(r==0?sectionTabs.get(section).getId():nearest(v,rows.get(r-1),c).getId());
            v.setNextFocusDownId(r==rows.size()-1?v.getId():nearest(v,rows.get(r+1),c).getId());
        }
        renderPreviewFeedback();
    }
    private View nearest(View from,View[] row,int fallback){
        // Enter a choice row at its saved value so vertical navigation does not preview a different one.
        for(View option:row){
            Object tag=option.getTag();
            if(!option.isSelected()||!(tag instanceof String))continue;
            String name=(String)tag;
            if(name.startsWith("appearance-")||name.contains("-library-type-"))return option;
        }
        if(from.getWidth()==0)return row[Math.min(fallback,row.length-1)];int[] location=new int[2];from.getLocationOnScreen(location);float x=location[0]+from.getWidth()/2f,best=Float.MAX_VALUE;View target=row[Math.min(fallback,row.length-1)];for(View option:row){if(option.getWidth()==0)continue;option.getLocationOnScreen(location);float distance=Math.abs(location[0]+option.getWidth()/2f-x);if(distance<best){best=distance;target=option;}}return target;
    }
    private void showPreview(View control){
        if(control!=null&&control.getTag() instanceof String)previewFocus=(String)control.getTag();
        if(control!=null&&saverControls!=null&&saverControls.greetingOpen()&&!saverControls.inGreeting(control))
            saverControls.collapseGreeting();
        if(section==Section.MEDIA&&control!=null&&desktopScroll.hasFocus()){
            if(openDetails!=null&&control!=openDetails&&!details.get(openDetails).hasFocus())expandDetails(null,false);
            if(wallControls.expanded()&&!wallControls.contains(control))wallControls.collapse();
        }
        if(wallControls!=null&&wallControls.contains(control)){if(preview!=null)preview.topShelfDemo(false);wallScene=true;saverScene=false;wallControls.showPreview();return;}
        if(wallScene){wallScene=false;if(preview!=null)preview.clearBackgroundPreview();}
        if(saverControls!=null&&(control==styleEntry||saverControls.contains(control))){saverScene=true;saverControls.showPreview();renderPreviewFeedback();return;}
        weatherEditor.wallpaperPreview(WallpaperStore.get(activity).snapshot().weather);saverScene=false;releaseSaverPreview();saverError.setVisibility(View.GONE);resumeMediaPreview();
        boolean second=section==Section.APPS&&(control==secondEntry||details.get(secondEntry).hasFocus())
            ||section==Section.MEDIA&&secondScope&&(control==effectsEntry||details.get(effectsEntry).hasFocus())
            ||section==Section.HOME&&!desktopStore.showHomeApps()&&(previewFocus.startsWith("appearance-"+Option.SHAPE.key)
                ||previewFocus.startsWith("appearance-"+Option.FOCUS.key));
        previewSecond=second;
        if(preview==null)return;
        preview.topShelfDemo(control==choices.get(Toggle.SHELF));
        previewTitle.setText(second?tr("第二屏预览","Second-screen preview"):tr("桌面预览","Desktop preview"));
        preview.showSecondScreen(second);renderPreviewFeedback();
    }
    private void showWallpaperPreview(String id,boolean weather,boolean dayNight,boolean muted,String error){
        if(!wallScene||!previewReady||!mediaResumed)return;View focus=getCurrentFocus();if(desktopScroll.hasFocus()&&!wallControls.contains(focus))return;
        releaseSaverPreview();previewSecond=false;ensureDesktopPreview();weatherEditor.wallpaperPreview(weather);previewTitle.setText(tr("桌面预览","Desktop preview"));preview.showSecondScreen(false);preview.previewBackground(id,weather,dayNight,muted);resumeMediaPreview();previewNotice(error);renderPreviewFeedback();
    }
    private void showSaverPreview(ScreensaverSettings settings,String candidate){
        if(!saverScene||previewHost==null)return;View focus=getCurrentFocus();if(desktopScroll.hasFocus()&&focus!=styleEntry&&!saverControls.contains(focus))return;
        ensureSaverPreview();
        if(preview!=null&&(settings.movieWall()||settings.wall())){
            // Releasing the outgoing weather texture before the wall draws leaves
            // a black background behind the previous clock and icons for one frame.
            ScreensaverPreviewView incoming=saverPreview;
            HomePreviewView outgoing=preview;
            androidx.core.view.OneShotPreDrawListener.add(incoming,()->previewHost.post(()->{
                if(saverScene&&saverPreview==incoming&&preview==outgoing)releaseDesktopPreview();
            }));
        }else releaseDesktopPreview();
        weatherEditor.wallpaperPreview(!settings.greetingMode()&&settings.showWeather||ScreensaverSettings.FOLLOW.equals(settings.mode)&&WallpaperStore.get(activity).snapshot().weather);
        previewTitle.setText(tr("屏保预览","Screensaver preview"));saverPreview.setVisibility(View.VISIBLE);saverPreview.show(settings,candidate);resumeMediaPreview();renderPreviewFeedback();
    }
    private void previewNotice(String text){if(saverError!=null){saverError.setText(text);saverError.setVisibility(View.GONE);}renderPreviewFeedback();}
    private void previewSaveFailed(String text){saveError=text;error(text);renderPreviewFeedback();}
    private void renderPreviewFeedback(){
        if(previewFeedback==null)return;
        PreviewSyncState state=saverScene?(saverPreview==null?null:saverPreview.sync):(preview==null?null:preview.sync);
        if(state==null)return;
        String error=saveError;
        if(error.isEmpty()&&wallScene&&wallControls!=null)error=wallControls.error();
        if(error.isEmpty()&&saverScene&&saverControls!=null)error=saverControls.error();
        if(error.isEmpty())for(DisplayAppearanceChoice choice:appearanceChoices)if(choice.hasFocus()&&!choice.error().isEmpty()){error=choice.error();break;}
        if(error.isEmpty())error=state.error();
        boolean busy=wallScene&&wallControls!=null&&wallControls.busy();
        boolean draft=activeAdjustment!=null||wallScene&&wallControls.drafting()||saverScene&&saverControls.drafting();
        for(DisplayAppearanceChoice choice:appearanceChoices)draft|=choice.drafting();
        boolean visual=!previewFocus.equals("wall-weather-sound")&&!previewFocus.startsWith("appearance-key-sound-choice")&&!previewFocus.startsWith("appearance-saver-wait")&&!previewFocus.equals("saver-double-ok");
        String hint=previewHint();
        if(draft&&!busy)hint=tr("未保存  确定保存  返回取消","Not saved  OK to save  Back to cancel");
        if(activeAdjustment!=null)hint=tr("未保存  左右调整  确定保存  上下保存并切换  返回取消","Not saved  Left/right to adjust  OK to save  Up/down to save and move  Back to cancel");
        if(saverScene&&saverControls!=null){
            String greetingHint=saverControls.greetingHint();
            if(!greetingHint.isEmpty())hint=greetingHint;
        }
        if(rotationPicker!=null){hint=rotationPicker.hint();draft=true;}
        if(busy)hint=wallControls.loadingMessage();
        if(!error.isEmpty())hint=error;
        PreviewSyncState.Status phase=!error.isEmpty()?PreviewSyncState.Status.FAILED:busy?PreviewSyncState.Status.SYNCING:state.status();
        previewFeedback.render(hint,phase,mediaResumed&&visual&&(!draft||busy||!error.isEmpty()),busy?tr("获取中","Loading"):null);
        String support=choices.get(Toggle.SHELF).hasFocus()
                ?tr("当前支持读取  ","Supported apps  ")+android.text.TextUtils.join(chinese?"、":", ",TopShelfContent.supportedApps(chinese)):"";
        boolean warning=false;
        if(!busy&&error.isEmpty()&&dockLimit!=null&&(dockLimit.hasFocus()||addDockRow.hasFocus())&&desktopStore.showHomeApps()){
            DockSlots slots=dockSlots();
            if(slots!=null){
                support=slots.hint(chinese,adjustments.get(dockLimit).draft.editing());
                warning=slots.folded>0&&slots.restored==0;
                addDockRow.value(slots.summary(chinese));
            }
        }
        previewFeedback.supportingText(support,warning);
    }
    private String previewHint(){
        String tag=previewFocus;
        if(dockLimit.hasFocus()||dockScale.hasFocus()||dockMagnification.hasFocus()||tag.equals("appearance-"+Range.COLUMNS.key))
            return tr("左右调整  确定或上下保存  返回取消","Left/right to adjust  OK or up/down to save  Back to cancel");
        if(addDockRow.hasFocus())return tr("确定管理首屏应用","OK to manage Home apps");
        if(homeButtonRow.hasFocus())return tr("确定编辑首页按钮","OK to edit Home buttons");
        if(choices.get(Toggle.APPS).hasFocus())return tr("关闭后保留已选应用和顺序","Hiding the app bar keeps your apps and their order");
        if(section==Section.HOME&&holidays.expanded()&&tag.startsWith("holiday-"))return holidays.hint();
        if(tag.equals("appearance-effect-scope"))return tr("左右切换预览  向下调整当前屏幕","Left/right to switch  Down to adjust this screen");
        for(DisplayAppearanceChoice choice:appearanceChoices)if(choice.quickFocused())
            return tag.equals("appearance-key-sound-choice")&&desktopStore.keySounds()
                ?tr("左右试听  确定展开选项","Left/right to listen  OK for options")
                :tr("左右切换  确定展开选项","Left/right to change  OK for options");
        if(tag.equals("wall-picker")||tag.equals("appearance-saver-wait")||tag.equals("appearance-saver-content"))
            return tr("左右切换  确定展开选项","Left/right to change  OK for options");
        if(tag.equals("wall-daily-details"))return tr("查看图片信息，也可手动刷新今日壁纸。","View image details or manually refresh today's wallpaper.");
        if(tag.startsWith("appearance-saver-wait"))return tr("无操作达到此时间后进入屏保。","Starts the screensaver after this idle time.");
        if(tag.equals("saver-double-ok"))return tr("在首页快速连按两次确认键进入屏保。","Press OK twice quickly on Home to start the screensaver.");
        if(tag.startsWith("saver-")||tag.startsWith("appearance-saver-content"))return tr("设置闲置时显示的画面。","Choose what appears while the TV is idle.");
        if(tag.contains("wallpaper-blur"))return tr("调整背景模糊程度，预览随之更新。","Adjust background blur and view the result.");
        if(tag.contains("wallpaper-brightness"))return tr("调整背景亮度，文字与应用保持清晰。","Adjust background brightness while keeping text and apps clear.");
        if(tag.contains("wallpaper-fade"))return tr("调整桌面淡入时间。","Adjust the desktop fade-in duration.");
        if(tag.contains("home-blur-mode"))return tr("选择背景的模糊方式。","Choose how the background is blurred.");
        if(tag.equals("display-"+DesktopSettingsStore.TOP_SHELF))return tr("选中支持的首页应用时，内容封面覆盖首屏壁纸。","Show content as the wallpaper when a supported home app is focused.");
        if(tag.startsWith("appearance-"+GlassStyle.KEY))return tr("应用于首屏应用栏、顶部按钮和弹窗。","Applies to the Dock, top buttons, and dialogs.");
        if(tag.startsWith("appearance-key-sound-choice"))return tr("选择按键音色，开启按键音后可试听。","Choose a sound style. Enable key sounds to hear it.");
        if(tag.equals("home-apps")||tag.equals("second-screen")||tag.equals("top-buttons")||tag.equals("home-info-group")||tag.equals("dock-style")||tag.equals("display-home-effects"))
            return tr("确定展开或收起","OK to expand or collapse");
        if(tag.startsWith("appearance-wall-")||tag.startsWith("wall-"))return tr("选择桌面背景的来源与更新方式。","Choose the desktop background and update mode.");
        if(tag.startsWith("appearance-dock")||tag.startsWith("display-dock")||tag.startsWith("dock-"))return tr("调整首屏应用栏的大小、外观与应用显示。","Adjust Dock size, appearance and displayed apps.");
        if(tag.startsWith("appearance-icon-shape"))return tr("选择应用图标的外形。","Choose the app icon shape.");
        if(tag.equals("greeting"))return tr("设置桌面问候语与头像。","Set the desktop greeting and avatar.");
        return tr("调整左侧设置，查看右侧预览效果。","Adjust the settings and view the preview.");
    }
    private void refreshControls(){
        holidays.refresh();
        updatePreviewInsets();
        for(WallpaperAdjustment adjustment:adjustments.values())if(!adjustment.draft.editing())adjustment.render(adjustment.committed());
        for(Map.Entry<Toggle,DesktopSettingsRow> entry:choices.entrySet()){
            Toggle toggle=entry.getKey();
            entry.getValue().checked(toggle==Toggle.WEATHER?weatherStore.enabled():desktopStore.enabled(toggle));
        }
        for(DisplayAppearanceChoice choice:appearanceChoices)choice.refreshConfirmed();
        ArrayList<String> labels=new ArrayList<>();
        if(desktopStore.showTime())labels.add(tr("时间","Time"));
        if(desktopStore.showDate())labels.add(tr("日期","Date"));
        if(weatherStore.enabled())labels.add(tr("天气","Weather"));
        if(labels.isEmpty()&&desktopStore.greetingEnabled())labels.add(tr("问候语","Greeting"));
        if(labels.isEmpty()&&desktopStore.avatarEnabled())labels.add(tr("头像","Avatar"));
        homeInfoEntry.value(labels.isEmpty()?tr("已隐藏","Hidden"):android.text.TextUtils.join("  ",labels));
        if(!desktopStore.showHomeApps()){
            if(dockOptions.hasFocus())choices.get(Toggle.APPS).requestFocusFromTouch();
            expandDockStyle(false,false);
        }
        dockOptions.setVisibility(desktopStore.showHomeApps()?View.VISIBLE:View.GONE);
        dockStyleEntry.value(desktopStore.appearance(Range.SCALE.key)+"%");
        if(!desktopStore.dockMagnify()&&dockMagnification.hasFocus())choices.get(Toggle.MAGNIFY).requestFocusFromTouch();
        ((View)dockMagnification.getParent()).setVisibility(desktopStore.dockMagnify()?View.VISIBLE:View.GONE);
        int columns=desktopStore.appearance(Range.COLUMNS.key);
        secondEntry.value(chinese?"每行 "+columns+" 个":columns+" per row");
        String buttonCount;
        try{buttonCount=new HomeButtonStore(this).read().ids.size()+" / 3";}
        catch(java.io.IOException error){buttonCount=tr("读取失败","Read failed");}
        homeButtonRow.value(buttonCount);buttonsEntry.value(buttonCount);
        wireDesktop();
        refreshPinnedCount();
        wallControls.refresh();
        String text=desktopStore.greetingText(fixedGreeting?tr("欢迎回家","Welcome home"):"");greeting.value(!desktopStore.greetingEnabled()?(desktopStore.avatarEnabled()?tr("仅头像","Avatar only"):tr("已关闭","Off")):text.isEmpty()?tr("跟随时间","By time"):text);
        if(showing){if(rotationPicker!=null)rotationPicker.restorePreview();else if(wallScene)wallControls.showPreview();else if(saverScene)saverControls.showPreview();else if(preview!=null)preview.refresh();}renderPreviewFeedback();
    }
    private void manageDock(){
        HomePreviewCache.Scene scene=preview==null?null:preview.dockScene();
        if(scene==null){activity.feedback(tr("预览加载中","Loading preview"));return;}
        new DockAppsSheet(activity,scene,desktopStore.appearance("dock-limit"),this::openDockPicker).show();
    }
    private void openDockPicker(String action,String id){
        Intent intent=new Intent(activity,HomeAppActionsActivity.class).putExtra("dock",true)
                .putExtra("add","add".equals(action)).putExtra("dock-action",action).putExtra("package",id);
        // The translucent picker lives in another window and cannot sample this page itself.
        Bitmap backdrop=SettingsSheetBackdrop.snapshot(activity);
        if(backdrop!=null)intent.putExtra("backdrop-key",HomePreviewCache.get(activity).keepSettingsBackdrop(backdrop));
        activity.startActivity(intent);
    }
    private DockSlots dockSlots(){
        int pinned=preview==null?-1:preview.availablePinnedCount();
        if(pinned<0)return null;
        WallpaperAdjustment adjustment=adjustments.get(dockLimit);
        int limit=adjustment.draft.editing()||adjustment.saving?adjustment.draft.value():adjustment.committed();
        return new DockSlots(pinned,limit,adjustment.draft.editing()?adjustment.draft.original():limit);
    }
    private void refreshPinnedCount(){
        DockSlots slots=dockSlots();
        addDockRow.value(slots==null?"":slots.summary(chinese));
        dockEntry.value(!desktopStore.showHomeApps()?tr("已关闭","Off"):slots==null||openDetails==dockEntry?"":slots.shown+tr(" 个应用"," apps"));
    }
    private void remember(){View focus=getCurrentFocus();if(focus!=null&&pageRoot.hasFocus()&&focus.getTag() instanceof String)focusTag=(String)focus.getTag();scrollY=desktopScroll.getScrollY();}
    void weatherComponent(String id){selectSection(Section.MEDIA);revealSection();wallControls.focusComponent(id);OptionalComponentsUi.show(activity,id);}
    @Override void resetTabEntry(){
        focusTag=null;
        expandDetails(null,false);
        selectSection(Section.HOME);
        scrollY=0;
        desktopScroll.scrollTo(0,0);
        tabScroll.scrollTo(0,0);
        updateTabHints();
    }
    @Override void focusManagementContent(){View target=focusTag==null?null:pageRoot.findViewWithTag(focusTag);if(target==null||!target.isShown()||!target.isEnabled())target=sectionTabs.get(section);target.requestFocus();}
    @Override protected void onResume(){
        super.onResume();
        if(!previewMemoryRequested&&DiagnosticLog.recording()){
            previewMemoryRequested=true;
            DiagnosticProbe.startPreviewMemory();
        }
        holidays.home(section==Section.HOME);
        mediaResumed=true;mediaImport.resume();weatherEditor.resume();wallControls.resume();PhoneSettingsSession.get(activity).observeConfiguration(changed);PhoneSettingsSession.get(activity).observeMediaNames(mediaNamesChanged);mediaNamesChanged.run();getSharedPreferences("desktop-settings",0).registerOnSharedPreferenceChangeListener(this);getSharedPreferences("weather",0).registerOnSharedPreferenceChangeListener(this);resumeMediaPreview();saverControls.refresh();showCurrentPreview();refreshControls();desktopScroll.post(()->{if(showing){desktopScroll.scrollTo(0,scrollY);View target=focusTag==null?null:pageRoot.findViewWithTag(focusTag);if(target!=null&&target.isShown()&&target.isEnabled())target.requestFocusFromTouch();}});greetingEditor.restoreFocus();
    }
    @Override protected void onPause(){holidays.pause();mediaResumed=false;if(previewFeedback!=null)previewFeedback.stop();mediaImport.pause();weatherEditor.pause();wallControls.pause();PhoneSettingsSession.get(activity).forgetConfiguration(changed);PhoneSettingsSession.get(activity).forgetMediaNames(mediaNamesChanged);if(saverPreview!=null)saverPreview.pause();saverControls.pause();cancelAdjustment();for(DisplayAppearanceChoice choice:appearanceChoices)choice.cancel(false);remember();getSharedPreferences("desktop-settings",0).unregisterOnSharedPreferenceChangeListener(this);getSharedPreferences("weather",0).unregisterOnSharedPreferenceChangeListener(this);main.removeCallbacks(changed);main.removeCallbacks(refreshControlsTask);if(preview!=null)preview.pause();greetingEditor.pause();super.onPause();}
    @Override protected void onStop(){main.post(releaseStoppedPreviews);}
    @Override protected void onDestroy(){main.removeCallbacks(releaseStoppedPreviews);main.removeCallbacks(changed);main.removeCallbacks(refreshControlsTask);desktopScroll.getViewTreeObserver().removeGlobalOnLayoutListener(desktopGeometry);if(desktopNavigation!=null){desktopNavigation.removeListener();desktopNavigation=null;}releaseDesktopPreview();releaseSaverPreview();saverControls.destroy();wallControls.destroy();weatherEditor.destroy();mediaImport.destroy();greetingEditor.destroy();homeButtons.destroy();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle state){cancelAdjustment();remember();state.putString("focus",focusTag);state.putInt("scroll",scrollY);state.putInt("section",section.savedId);state.putBoolean("second-scope",secondScope);state.putBoolean("dock-style",dockStyleOptions.getVisibility()==View.VISIBLE);if(openDetails!=null)state.putString("media-details",(String)openDetails.getTag());greetingEditor.saveState(state);homeButtons.saveState(state);saverControls.save(state);wallControls.save(state);weatherEditor.save(state);mediaImport.saveState(state);}
    @Override void activityResult(int request,int result,Intent data){super.activityResult(request,result,data);mediaImport.activityResult(request,result,data);}
    @Override void permissionResult(int request,int[] results){super.permissionResult(request,results);mediaImport.permissionResult(request);weatherEditor.permissionResult(request);}
    @Override public void handleBack(){
        if(rotationPicker!=null){closeRotation(false);return;}
        if(activeAdjustment!=null)cancelAdjustment();
        else if(desktopScroll.hasFocus()){
            if(!cancelChoice())sectionTabs.get(section).requestFocusFromTouch();
        }else if(!managementTabFocused())managementTab().requestFocus();
        else super.handleBack();
    }
    private boolean cancelChoice(){
        if(section==Section.HOME&&holidays.back())return true;
        if(wallScene&&wallControls.back())return true;
        if(saverScene&&saverControls.back())return true;
        for(DisplayAppearanceChoice choice:appearanceChoices)if(choice.back())return true;
        if(dockStyleOptions.isShown()&&(dockStyleOptions.hasFocus()||dockStyleEntry.hasFocus())){
            expandDockStyle(false,true);
            return true;
        }
        if(openDetails!=null){
            expandDetails(null,openDetails.hasFocus()||details.get(openDetails).hasFocus());
            return true;
        }
        return false;
    }
    @Override void leaveManagement(Runnable action){cancelAdjustment();wallControls.cancel();action.run();}
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        if(rotationPicker!=null)return rotationPicker.remote(event);
        int key=event.getKeyCode();
        if((key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE)&&event.getAction()==KeyEvent.ACTION_DOWN&&activeAdjustment==null&&desktopScroll.hasFocus()&&cancelChoice())cancellingBack=true;
        if((key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE)&&(activeAdjustment!=null||cancellingBack)){
            if(event.getAction()==KeyEvent.ACTION_DOWN){cancellingBack=true;cancelAdjustment();}else if(event.getAction()==KeyEvent.ACTION_UP){
                if(cancellingBack&&!event.isCanceled())KeyFeedback.returned(activity);
                cancellingBack=false;
            }
            return true;
        }
        return key==KeyEvent.KEYCODE_ESCAPE&&KeyFeedback.backKey(activity,event,true,this::handleBack);
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences prefs,String key){
        if(preview!=null&&("show-home-apps".equals(key)||"show-watch-tv".equals(key)))preview.reloadScene();
        main.removeCallbacks(changed);main.post(changed);
    }
}
