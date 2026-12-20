package home.quiet.tv;

import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.IOException;

/** Confirmed screensaver media applies inside the desktop settings column. */
final class ScreensaverDisplayControls {
    private interface Edit {ScreensaverSettings apply(ScreensaverSettings current);}
    interface Preview {void show(ScreensaverSettings settings,String candidate);}
    private final ManagementUi ui;
    private final LinearLayout waitGroup,contentGroup,styleGroup;
    private final ScreensaverStore store;
    private final WallpaperStore media;
    private final Preview preview;
    private final Runnable rewired;
    private final DesktopMediaImportPanel importer;
    private ScreensaverSettings settings;
    private DisplayAppearanceChoice waiting,content,timePosition,digitalPosition,weatherPosition,analogStyle,digitalLayout;
    private DesktopSettingsRow choose,doubleOk,sound,volume,quote,analog,calendar,lunar,seconds,flipSeconds,flipSound;
    private DesktopSettingsRow greetingText,wallMedia,movieMedia,interval;
    private WallpaperIntervalEditor intervalEditor;
    private FeiniuMovieWallPanel moviePanel;
    private LinearLayout library;
    private DesktopMediaLibrary materials;
    private SaverLibrarySheet greetings;
    private SaverGreeting previewBase,previewGreeting;
    private String candidate="",draftMode="",draftTimePosition="",draftWeatherPosition="",draftAnalogStyle="",draftDigitalLayout="",error="";
    private boolean expanded;
    ScreensaverDisplayControls(ManagementUi ui,LinearLayout waitGroup,LinearLayout contentGroup,
            LinearLayout styleGroup,DesktopMediaImportPanel importer,Preview preview,Runnable rewired){
        this.ui=ui;this.waitGroup=waitGroup;this.contentGroup=contentGroup;this.styleGroup=styleGroup;
        this.importer=importer;this.preview=preview;this.rewired=rewired;store=ScreensaverStore.get(ui);media=WallpaperStore.get(ui);
        read();
    }
    private int p(float value){return ui.px(value*.75f);}
    private String tr(String zh,String en){return ui.tr(zh,en);}
    private TextView label(String text,float size){TextView view=ui.label(text,12);view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,p(size));view.setTextColor(UiPalette.SECONDARY);return view;}
    private void read(){
        waitGroup.removeAllViews();
        try{settings=media.screensaverSettings();error="";build();}
        catch(IOException failure){
            error=tr("屏保设置无法读取，原配置已保留","Unable to read screensaver settings");
            waitGroup.addView(label(error,15.36f));
            waitGroup.addView(ui.button(tr("重新读取","Read again"),this::read));
        }
    }
    private void build(){
        int[] waits=ScreensaverSettings.IDLE_SECONDS;
        String[] waitValues=new String[waits.length],waitNames=new String[waits.length];
        for(int i=0;i<waits.length;i++){
            waitValues[i]=String.valueOf(waits[i]);
            waitNames[i]=ScreensaverSettings.idleLabel(waits[i],ui.chinese());
        }
        DisplayAppearanceChoice.Preview bridge=new DisplayAppearanceChoice.Preview(){
            public void value(String key,Object value){
                String text=String.valueOf(value);
                switch(key){
                    case "saver-content":draftMode=text;break;
                    case "saver-clock-position":
                    case "saver-digital-position":draftTimePosition=text;break;
                    case "saver-weather-position":draftWeatherPosition=text;break;
                    case "saver-analog-style":draftAnalogStyle=text;break;
                    case "saver-digital-layout":draftDigitalLayout=text;break;
                }
                scene();
            }
            public void clear(String key){value(key,"");}
        };
        waiting=new DisplayAppearanceChoice(ui,"saver-wait",tr("自动屏保","Auto screensaver"),waitValues,waitNames,
            new DisplayAppearanceChoice.Access(){
                public String read(){return String.valueOf(settings.idleSeconds);}
                public void save(String value)throws IOException{saveSettings(current->current.waitSeconds(Integer.parseInt(value)));}
            },false,bridge,rewired).twoColumns().quickAdjust();
        doubleOk=toggleRow(tr("双击确认键进入屏保","Double OK for screensaver"),"saver-double-ok",current->current.doubleOk(!current.doubleOk));
        waiting.expandedHeader(doubleOk);
        waitGroup.addView(waiting);
        content=new DisplayAppearanceChoice(ui,"saver-content",tr("屏保内容","Screensaver content"),
            new String[]{ScreensaverSettings.FOLLOW,ScreensaverSettings.CLOCK,ScreensaverSettings.FLIP,
                ScreensaverSettings.WALL,ScreensaverSettings.MOVIE_WALL,ScreensaverSettings.GREETING,ScreensaverSettings.CUSTOM},
            new String[]{tr("跟随桌面","Follow desktop"),tr("时钟","Clock"),tr("翻页时钟","Flip clock"),
                tr("壁纸墙","Wallpaper wall"),tr("影视墙","Movie poster wall"),tr("节日祝福","Holiday greetings"),tr("自定义","Custom")},
            new DisplayAppearanceChoice.Access(){
                public String read(){return settings.mode;}
                public void save(String value)throws IOException{
                    if(ScreensaverSettings.GREETING.equals(value)){
                        openGreeting();
                        return;
                    }
                    writeSettings(current->current.content(value));
                    candidate="";draftMode="";expanded=false;
                    refresh();scene();
                }
            },false,bridge,rewired).twoColumns().quickAdjust().thumbnails(mode->materials.modeThumbnail(mode,settings));
        contentGroup.addView(content);
        greetingText=row(tr("祝福文字","Greeting text"),"saver-greeting-text");
        greetingText.tail("arrow");greetingText.setOnClickListener(v->editGreeting());
        styleGroup.addView(greetingText,new LinearLayout.LayoutParams(-1,ui.px(44.72f)));
        flipSeconds=toggle(tr("显示秒","Show seconds"),"saver-flip-seconds",current->current.flipSeconds(!current.flipShowSeconds));
        flipSound=toggle(tr("翻页声音","Flip sound"),"saver-flip-sound",current->current.flipSound(!current.flipSound));
        analog=toggle(tr("模拟时钟","Analog clock"),"saver-analog",current->current.clock(current.clock.analog(!current.clock.analog)));
        analogStyle=clockChoice(true,bridge);
        styleGroup.addView(analogStyle);
        digitalLayout=clockChoice(false,bridge);
        styleGroup.addView(digitalLayout);
        calendar=toggle(tr("日历","Calendar"),"saver-calendar",current->current.clock(current.clock.calendar(!current.clock.calendar)));
        lunar=toggle(tr("显示农历","Show lunar date"),"saver-lunar",current->current.clock(current.clock.lunar(!current.clock.lunar)));
        seconds=toggle(tr("显示秒","Show seconds"),"saver-seconds",current->current.clock(current.clock.seconds(!current.clock.seconds)));
        choose=row(tr("选择屏保素材","Screensaver media"),"saver-media");
        choose.tail("arrow");
        choose.setOnClickListener(v->{
            expanded=!expanded;
            if(expanded)materials.chooseType(selected());
            else candidate="";
            renderLibrary();refresh();scene();
            if(expanded)materials.focusSelected();
        });
        styleGroup.addView(choose,new LinearLayout.LayoutParams(-1,ui.px(44.72f)));
        materials=new DesktopMediaLibrary(ui,"screensaver",importer,new DesktopMediaLibrary.Actions(){public String selected(){return ScreensaverDisplayControls.this.selected();}public boolean select(String id){candidate=id;return apply();}public void imported(String id,boolean apply)throws IOException{ScreensaverDisplayControls.this.imported(id,apply);}public void removed(){candidate="";settings=store.current();refresh();scene();choose.requestFocusFromTouch();}},rewired);library=materials.library;styleGroup.addView(library);
        interval=row(tr("图片轮换间隔","Image interval"),"saver-rotation-interval");
        styleGroup.addView(interval,new LinearLayout.LayoutParams(-1,ui.px(44.72f)));
        intervalEditor=new WallpaperIntervalEditor(ui,ui.unit,ui.chinese(),settings.imageSeconds,seconds->{
            try{
                saveSettings(current->current.interval(seconds));
            }catch(IOException failure){ui.error(failure.getMessage());}
        },rewired);
        intervalEditor.setVisibility(View.GONE);
        styleGroup.addView(intervalEditor,new LinearLayout.LayoutParams(-1,-2));
        interval.setOnClickListener(v->{
            boolean open=intervalEditor.getVisibility()!=View.VISIBLE;
            if(open)intervalEditor.reset(settings.imageSeconds);
            intervalEditor.setVisibility(open?View.VISIBLE:View.GONE);
            refresh();
        });
        wallMedia=row(tr("壁纸素材","Wallpapers"),"saver-wall-media");
        wallMedia.tail("arrow");
        wallMedia.setOnClickListener(v->importer.show("wall","image",(target,id,apply)->wallImported()));
        styleGroup.addView(wallMedia,new LinearLayout.LayoutParams(-1,ui.px(44.72f)));
        moviePanel=new FeiniuMovieWallPanel(ui);
        movieMedia=row(tr("电影海报来源","Movie poster source"),"saver-movie-media");
        movieMedia.setOnClickListener(moviePanel::open);
        final Runnable updateMovies=()->{
            String value=moviePanel.summary();
            if(value.equals(movieMedia.value()))return;
            movieMedia.value(value);
            if(settings.movieWall())rewired.run();
        };
        movieMedia.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View view){FeiniuMovieWall.get(ui).addStatusListener(updateMovies);updateMovies.run();}
            public void onViewDetachedFromWindow(View view){FeiniuMovieWall.get(ui).removeStatusListener(updateMovies);}
        });
        styleGroup.addView(movieMedia,new LinearLayout.LayoutParams(-1,ui.px(44.72f)));
        timePosition=positionChoice(true,false,bridge);styleGroup.addView(timePosition);
        digitalPosition=positionChoice(true,true,bridge);styleGroup.addView(digitalPosition);
        weatherPosition=positionChoice(false,false,bridge);styleGroup.addView(weatherPosition);
        sound=row(tr("屏保声音","Screensaver sound"),"saver-sound");sound.setOnClickListener(v->{try{saveSettings(current->current.sound(!current.sound));}catch(IOException error){ui.error(error.getMessage());}});styleGroup.addView(sound,new LinearLayout.LayoutParams(-1,ui.px(44.72f)));
        String volumeTitle=tr("屏保音量","Screensaver volume");
        volume=row(volumeTitle,"saver-volume");
        volume.setOnClickListener(v->VideoVolumeDialog.show(ui,ui.unit,ui.chinese(),volumeTitle,settings.volume,
                (canvas,paint)->ui.drawSheetBackdrop(canvas),ui::filterSheetBackdrop,level->{
                    saveSettings(current->current.volume(level));
                }));
        styleGroup.addView(volume,new LinearLayout.LayoutParams(-1,ui.px(44.72f)));
        quote=row(tr("显示每日格言","Show daily quote"),"saver-quote");
        quote.setOnClickListener(v->{
            try{
                new DesktopSettingsStore(ui).savePhoneValue(DailyQuote.SAVER,!quote.checked());
                PhoneSettingsSession.get(ui).configurationChanged();
                refresh();
                scene();
            }catch(IOException failure){ui.error(failure.getMessage());}
        });
        styleGroup.addView(quote,new LinearLayout.LayoutParams(-1,ui.px(44.72f)));
        refresh();
    }
    private DisplayAppearanceChoice positionChoice(boolean clock,boolean required,DisplayAppearanceChoice.Preview bridge){
        String key=required?"saver-digital-position":clock?"saver-clock-position":"saver-weather-position";
        String title=required?tr("时钟位置","Clock position"):clock?tr("时钟","Clock"):tr("天气","Weather");
        String[] values=required?ScreensaverSettings.POSITIONS:ScreensaverSettings.PLACEMENTS;
        String[] names=new String[values.length];
        for(int i=0;i<values.length;i++){
            switch(values[i]){
                case ScreensaverSettings.TOP_LEFT:names[i]=tr("左上角","Top left");break;
                case ScreensaverSettings.TOP_RIGHT:names[i]=tr("右上角","Top right");break;
                case ScreensaverSettings.CENTER:names[i]=tr("居中","Center");break;
                case ScreensaverSettings.BOTTOM_LEFT:names[i]=tr("左下角","Bottom left");break;
                case ScreensaverSettings.BOTTOM_RIGHT:names[i]=tr("右下角","Bottom right");break;
                case "off":names[i]=tr("关闭","Off");break;
            }
        }
        return new DisplayAppearanceChoice(ui,key,title,values,names,new DisplayAppearanceChoice.Access(){
            public String read(){
                if(required)return settings.timePosition;
                if(clock)return settings.showTime?settings.timePosition:"off";
                return settings.showWeather?settings.weatherPosition:"off";
            }
            public void save(String value)throws IOException{
                // Moving the standalone clock must not enable the clock overlay in other modes.
                saveSettings(current->required?current.timePosition(value):current.placement(clock,value));
            }
        },false,bridge,rewired).twoColumns();
    }
    private DisplayAppearanceChoice clockChoice(boolean style,DisplayAppearanceChoice.Preview bridge){
        String[] values=style?ScreensaverSettings.ClockOptions.STYLES:ScreensaverSettings.ClockOptions.LAYOUTS;
        String[] labels=style?new String[]{tr("圆形","Round"),tr("方形","Square")}:
            new String[]{tr("标准时间","Standard time"),tr("大字日期","Large date")};
        return new DisplayAppearanceChoice(ui,style?"saver-analog-style":"saver-digital-layout",
            style?tr("表盘样式","Clock face"):tr("数字排版","Digital layout"),values,labels,
            new DisplayAppearanceChoice.Access(){
                public String read(){return style?settings.clock.style:settings.clock.layout;}
                public void save(String value)throws IOException{
                    saveSettings(current->current.clock(style?current.clock.style(value):current.clock.layout(value)));
                }
            },false,bridge,rewired).twoColumns();
    }
    private void editGreeting(){
        SaverGreeting original=settings.greeting;
        ManagementUi.Sheet sheet=ui.new Sheet(tr("祝福文字","Greeting text"));
        sheet.settingsLayout(tr("取消","Cancel"),sheet.dialog::dismiss);
        sheet.contentWidth(408,448);
        EditText title=greetingField(sheet,tr("标题","Title"),original.title,
                new SaverGreeting(original.theme,"","").heading(ui.chinese()),SaverGreeting.TITLE_LIMIT);
        EditText wish=greetingField(sheet,tr("祝福语","Message"),original.message,tr("输入祝福语","Enter a message"),SaverGreeting.MESSAGE_LIMIT);
        sheet.settingsActions(true);
        sheet.action(tr("保存","Save"),()->{
            try{
                saveSettings(current->{
                    if(!current.greetingMode()||current.greeting!=original)
                        throw new IllegalArgumentException(tr("祝福已更改，请重新打开","Greeting changed. Reopen to edit."));
                    return current.greeting(original.text(title.getText().toString(),wish.getText().toString()));
                });
                sheet.dialog.dismiss();
            }catch(IOException|IllegalArgumentException problem){ui.error(problem.getMessage());}
        });
        sheet.dialog.setOnDismissListener(d->{if(greetingText.isShown())greetingText.requestFocusFromTouch();});
        sheet.show(title);
    }
    private EditText greetingField(ManagementUi.Sheet sheet,String name,String value,String hint,int max){
        sheet.body.addView(ui.muted(name,12));
        EditText input=ui.input(value,hint);input.setContentDescription(name);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,ui.px(42));
        size.topMargin=ui.px(4);size.bottomMargin=ui.px(10);sheet.body.addView(input,size);
        return input;
    }
    private DesktopSettingsRow toggle(String title,String tag,Edit edit){
        DesktopSettingsRow row=toggleRow(title,tag,edit);
        styleGroup.addView(row,new LinearLayout.LayoutParams(-1,ui.px(44.72f)));
        return row;
    }
    private DesktopSettingsRow toggleRow(String title,String tag,Edit edit){
        DesktopSettingsRow row=row(title,tag);
        row.setOnClickListener(v->{try{saveSettings(edit);}catch(IOException failure){ui.error(failure.getMessage());}});
        return row;
    }
    private DesktopSettingsRow row(String name,String tag){DesktopSettingsRow row=new DesktopSettingsRow(ui,name,"",false);row.displayStyle();row.hideIcon();row.setTag(tag);row.setId(androidx.core.view.ViewCompat.generateViewId());return row;}
    private void writeSettings(Edit edit)throws IOException{
        try{
            synchronized(store){
                ScreensaverSettings next=edit.apply(store.current());
                store.save(next);
                settings=next;
            }
            error="";
            PhoneSettingsSession.get(ui).configurationChanged();
        }catch(IOException failure){
            error=failure.getMessage();
            refresh();
            scene();
            throw failure;
        }
    }
    private void saveSettings(Edit edit)throws IOException{writeSettings(edit);draftMode="";refresh();scene();}
    void refresh(){
        if(settings==null||choose==null)return;ScreensaverSettings current=store.current();if(current!=null)settings=current;
        boolean greeting=settings.greetingMode();
        boolean custom=ScreensaverSettings.CUSTOM.equals(settings.mode);
        if(!custom){candidate="";expanded=false;}
        greetingText.setVisibility(greeting?View.VISIBLE:View.GONE);
        greetingText.value(settings.greeting.heading(ui.chinese()));
        doubleOk.checked(settings.doubleOk);
        choose.setVisibility(custom?View.VISIBLE:View.GONE);
        choose.tail(expanded?"settings-up":"arrow");
        library.setVisibility(expanded?View.VISIBLE:View.GONE);
        if(expanded)materials.syncCatalog();
        movieMedia.setVisibility(settings.movieWall()?View.VISIBLE:View.GONE);
        movieMedia.value(moviePanel.summary());
        boolean wall=settings.wall();
        wallMedia.setVisibility(wall?View.VISIBLE:View.GONE);
        if(wall){
            int count=WallpaperWall.ids(media.snapshot()).size();
            int columns=WallpaperWall.columns(count),rows=WallpaperWall.rows(count);
            wallMedia.value(count==0?tr("上传静态壁纸","Upload wallpapers"):
                count+tr(" 张"," images")+"  "+columns+" × "+rows);
        }
        boolean digital=settings.digitalMode();
        quote.setVisibility(greeting||digital?View.GONE:View.VISIBLE);
        quote.checked(!digital&&new DesktopSettingsStore(ui).showScreensaverQuote());
        analog.setVisibility(digital?View.VISIBLE:View.GONE);
        analog.checked(settings.clock.analog);
        analogStyle.setVisibility(settings.analogVisible()?View.VISIBLE:View.GONE);
        digitalLayout.setVisibility(digital&&!settings.clock.analog?View.VISIBLE:View.GONE);
        calendar.setVisibility(digital?View.VISIBLE:View.GONE);
        calendar.checked(settings.clock.calendar);
        lunar.setVisibility(settings.lunarAvailable()?View.VISIBLE:View.GONE);
        lunar.checked(settings.clock.lunar);
        seconds.setVisibility(digital&&!settings.largeDateVisible()?View.VISIBLE:View.GONE);
        seconds.checked(settings.clock.seconds);
        WallpaperCatalog catalog=media.snapshot();
        boolean images=settings.rotating()&&settings.selection.has(catalog,false);
        interval.setVisibility(images?View.VISIBLE:View.GONE);
        if(!images)intervalEditor.setVisibility(View.GONE);
        interval.tail(intervalEditor.getVisibility()==View.VISIBLE?"settings-up":"arrow");
        interval.value(WallpaperRotation.label(settings.imageSeconds,ui.chinese()));
        boolean video=settings.hasVideo(catalog);
        sound.setVisibility(video?View.VISIBLE:View.GONE);sound.checked(settings.sound);
        volume.setVisibility(video&&settings.sound?View.VISIBLE:View.GONE);
        volume.value(settings.volume+"%");
        flipSeconds.setVisibility(settings.flipping()?View.VISIBLE:View.GONE);flipSeconds.checked(settings.flipShowSeconds);flipSound.setVisibility(settings.flipping()?View.VISIBLE:View.GONE);flipSound.checked(settings.flipSound);
        boolean positionFocused=timePosition.hasFocus()||digitalPosition.hasFocus()||weatherPosition.hasFocus();
        positionVisible(timePosition,!greeting&&!settings.clockOnly());
        positionVisible(digitalPosition,digital&&!settings.composedClock());
        positionVisible(weatherPosition,!greeting);
        WallpaperCatalog.Entry entry=catalog.find(selected());
        choose.value(settings.rotating()?tr("已选 "+settings.selection.ids.size()+" 项",settings.selection.ids.size()+" selected"):
            ScreensaverSettings.NO_MEDIA.equals(selected())?ScreensaverSettings.blackBackgroundLabel(ui.chinese()):
            entry==null?tr("素材不可用","Unavailable"):entry.label(ui.chinese()));
        for(DisplayAppearanceChoice choice:choices())choice.refresh();
        rewired.run();
        if(positionFocused&&!timePosition.hasFocus()&&!digitalPosition.hasFocus()&&!weatherPosition.hasFocus()){
            if(settings.flipping())flipSeconds.requestFocus();
            else content.focusTrigger();
        }
    }
    private void positionVisible(DisplayAppearanceChoice row,boolean visible){
        if(!visible&&(row.hasFocus()||row.drafting()))row.cancel(false);
        row.setVisibility(visible?View.VISIBLE:View.GONE);
    }
    String styleSummary(){
        if(settings==null)return tr("不可用","Unavailable");
        if(settings.greetingMode())return greetingText.value();
        if(settings.movieWall())return movieMedia.value();
        if(settings.wall())return wallMedia.value();
        if(ScreensaverSettings.CUSTOM.equals(settings.mode))return choose.value();
        if(settings.digitalMode()){
            String face=settings.analogVisible()?analogStyle.selectedName()+tr("表盘"," dial"):digitalLayout.selectedName();
            return settings.clock.calendar?face+"  "+tr("日历","Calendar"):face;
        }
        if(settings.flipping()){
            String digits=settings.flipShowSeconds?tr("时分秒","HH:MM:SS"):tr("时分","HH:MM");
            return settings.flipSound?digits+"  "+tr("翻页声音","Flip sound"):digits;
        }
        if(settings.showTime&&settings.showWeather)return tr("时钟  天气","Clock  Weather");
        if(settings.showTime)return tr("时钟","Clock");
        if(settings.showWeather)return tr("天气","Weather");
        return quote.checked()?tr("每日格言","Daily quote"):tr("仅背景","Background only");
    }
    private void openGreeting(){
        if(greetings==null){
            greetings=new SaverLibrarySheet(ui,this::scene,rewired,this::finishGreeting);
            contentGroup.addView(greetings,new LinearLayout.LayoutParams(-1,-2));
        }
        // Move focus before the choice collapses so it cannot return focus to the trigger over the picker.
        greetings.open(SaverLibrary.get(ui).previewId(settings.greeting.artwork));
        content.setVisibility(View.GONE);
        rewired.run();scene();
    }
    boolean greetingOpen(){return greetings!=null&&greetings.opened();}
    boolean inGreeting(View focus){
        if(!greetingOpen())return false;
        for(View v=focus;v!=null;v=v.getParent() instanceof View?(View)v.getParent():null)if(v==greetings)return true;
        return false;
    }
    void collapseGreeting(){
        if(!greetingOpen())return;
        draftMode="";
        content.setVisibility(View.VISIBLE);
        greetings.close();
        rewired.run();
    }
    private void finishGreeting(){
        collapseGreeting();
        refresh();scene();
        View trigger=content.findViewWithTag("appearance-saver-content");
        if(trigger!=null&&trigger.isShown())trigger.requestFocusFromTouch();
    }
    String greetingHint(){
        if(greetingOpen())return greetings.hint();
        if(ScreensaverSettings.GREETING.equals(draftMode))return tr("确定选择作品  返回取消","OK to choose artwork  Back to cancel");
        if(settings!=null&&settings.greetingMode()&&content!=null&&content.hasFocus()&&draftMode.isEmpty()
                &&!SaverLibrary.get(ui).ready(settings.greeting.artwork))
            return tr("本地作品缺失  请选择节日祝福重新下载","Artwork missing  Choose Holiday greetings to download again");
        return "";
    }
    private SaverGreeting greetingPreview(SaverGreeting base){
        SaverLibrary repository=SaverLibrary.get(ui);
        String id=repository.previewId(greetingOpen()?greetings.focusedId():base.artwork);
        // Each identity change starts an async decode. Progress and focus redraws reuse the same candidate.
        if(previewBase!=base||previewGreeting==null||!id.equals(previewGreeting.artwork)){
            previewBase=base;
            previewGreeting=repository.preview(base,id);
        }
        return previewGreeting;
    }
    private void scene(){
        if(settings==null)return;
        ScreensaverSettings shown=greetingOpen()?settings.content(ScreensaverSettings.GREETING):
            draftMode.isEmpty()?settings:settings.content(draftMode);
        if(shown.greetingMode())shown=shown.greeting(greetingPreview(shown.greeting));
        if(!draftTimePosition.isEmpty()){
            if(!shown.clockOnly())shown=shown.placement(true,draftTimePosition);
            else if(shown.digitalMode()&&!"off".equals(draftTimePosition))shown=shown.timePosition(draftTimePosition);
        }
        if(!draftWeatherPosition.isEmpty())shown=shown.placement(false,draftWeatherPosition);
        if(!draftAnalogStyle.isEmpty())shown=shown.clock(shown.clock.style(draftAnalogStyle));
        if(!draftDigitalLayout.isEmpty())shown=shown.clock(shown.clock.layout(draftDigitalLayout));
        String focused=expanded?materials.focusedId():"";
        if(!focused.isEmpty()&&ScreensaverSettings.CUSTOM.equals(shown.mode))preview.show(shown.media(focused),"");
        else if(shown.greetingMode())preview.show(shown,greetingOpen()?greetings.pendingUpdateId():"");
        else preview.show(shown,candidate);
    }
    DesktopMediaLibrary library(){return materials;}
    void rotationApplied(){settings=store.current();finishMediaSelection();}
    void showPreview(){scene();}
    boolean drafting(){
        if(settings==null||content==null)return false;
        if(greetingOpen())return true;
        for(DisplayAppearanceChoice choice:choices())if(choice.drafting())return true;
        return !candidate.isEmpty()&&!candidate.equals(settings.mediaId);
    }
    private DisplayAppearanceChoice[] choices(){
        return new DisplayAppearanceChoice[]{content,waiting,timePosition,digitalPosition,weatherPosition,analogStyle,digitalLayout};
    }
    String error(){if(!error.isEmpty())return error;for(DisplayAppearanceChoice choice:choices())if(choice!=null&&!choice.error().isEmpty())return choice.error();return "";}
    boolean contains(View view){while(view!=null){if(view==waitGroup||view==contentGroup||view==styleGroup)return true;view=view.getParent() instanceof View?(View)view.getParent():null;}return false;}
    private boolean apply(){
        if(candidate.isEmpty())return false;
        try{
            writeSettings(current->current.media(candidate));
            finishMediaSelection();
            ui.success(tr("屏保素材已应用","Screensaver media applied"));
            return true;
        }catch(IOException error){
            ui.error(error.getMessage());
            return false;
        }
    }
    private void finishMediaSelection(){
        candidate="";
        draftMode="";
        expanded=false;
        refresh();
        scene();
        choose.post(choose::requestFocusFromTouch);
    }
    void wallImported(){refresh();scene();PhoneSettingsSession.get(ui).configurationChanged();}
    void imported(String id,boolean apply)throws IOException{
        WallpaperCatalog.Entry entry=media.snapshot().find(id);
        if(entry==null)throw new IOException("素材不可用");
        if(apply){
            writeSettings(current->current.media(id));
            finishMediaSelection();
            return;
        }
        candidate=id;
        expanded=true;
        materials.chooseType(id);
        renderLibrary();
        refresh();
        scene();
        materials.focusSelected();
    }
    boolean back(){
        if(greetingOpen()){finishGreeting();return true;}
        if(intervalEditor!=null&&intervalEditor.getVisibility()==View.VISIBLE){
            intervalEditor.setVisibility(View.GONE);refresh();interval.requestFocusFromTouch();return true;
        }
        for(DisplayAppearanceChoice choice:choices())if(choice!=null&&choice.back())return true;
        if(expanded||!candidate.isEmpty()){
            expanded=false;candidate="";refresh();scene();choose.requestFocusFromTouch();return true;
        }
        return false;
    }
    void pause(){collapseGreeting();for(DisplayAppearanceChoice choice:choices())if(choice!=null)choice.cancel(false);draftMode=draftTimePosition=draftWeatherPosition=draftAnalogStyle=draftDigitalLayout="";}
    private String selected(){return candidate.isEmpty()?settings.customMediaId(media.snapshot()):candidate;}
    private void renderLibrary(){if(materials!=null&&expanded)materials.render();}
    void refreshNames(){
        if(materials==null)return;
        materials.refreshNames();
        if(!ScreensaverSettings.CUSTOM.equals(settings.mode)||settings.rotating())return;
        WallpaperCatalog.Entry entry=media.snapshot().find(selected());
        if(entry!=null&&!entry.label(ui.chinese()).equals(choose.value())){
            choose.value(entry.label(ui.chinese()));
            rewired.run();
        }
    }
    void refreshLibrary(){if(materials!=null&&expanded)materials.refreshThumbnails();}
    void save(Bundle state){state.putString("saver-media-candidate",candidate);state.putBoolean("saver-library-open",expanded);if(materials!=null)materials.save(state);}
    void restore(Bundle state){if(state==null)return;candidate=state.getString("saver-media-candidate","");WallpaperCatalog catalog=media.snapshot();if(WallpaperCatalog.DEFAULT.equals(candidate)||catalog.find(candidate)==null||catalog.builtinHidden(candidate,true))candidate="";expanded=state.getBoolean("saver-library-open");if(materials!=null)materials.restore(state);refresh();}

    void destroy(){if(greetings!=null)greetings.close();if(materials!=null)materials.destroy();}
}
