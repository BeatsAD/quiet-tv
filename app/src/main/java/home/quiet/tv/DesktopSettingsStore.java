package home.quiet.tv;

import android.content.Context;
import android.content.SharedPreferences;
import home.quiet.tv.data.DesktopSettingsSchema;
import home.quiet.tv.data.DesktopSettingsSchema.*;
import java.io.IOException;
import java.util.Map;

/** Local display preferences shared by Home and its settings page. */
final class DesktopSettingsStore {
    static final Object MUTATIONS=new Object();
    static final String SECOND_COLUMNS=DesktopSettingsSchema.SECOND_COLUMNS;
    static boolean validAppCount(int n){return DesktopSettingsSchema.validAppCount(n);}
    static final String MOVIE_INFO=DesktopSettingsSchema.MOVIE_INFO;
    static final String FORECAST=DesktopSettingsSchema.FORECAST;
    static final String FORECAST_DAYS=DesktopSettingsSchema.FORECAST_DAYS,WEATHER_SOUND=DesktopSettingsSchema.WEATHER_SOUND;
    static final String[] FORECAST_OPTIONS=Option.DAYS.values;
    private final Context app;
    private final SharedPreferences preferences;
    private final SharedPreferences dock;
    DesktopSettingsStore(Context context){
        app=context.getApplicationContext();
        preferences=context.getSharedPreferences("desktop-settings",0);
        dock=context.getSharedPreferences("dock",0);
        // Capture the old combined setting once, before either independent switch changes.
        if(!preferences.contains("show-date"))preferences.edit().putBoolean("show-date",preferences.getBoolean("show-time",true)).apply();
        initializeKeySoundsDefault();
        if(preferences.contains("icon-size"))synchronized(MUTATIONS){
            String size=preferences.getString("icon-size",null);
            if(size!=null){
                int scale=DesktopSettingsSchema.migratedDockScale(size,appearance(Range.SCALE.key));
                preferences.edit().remove("icon-size").putInt(Range.SCALE.key,scale).apply();
            }
        }
        // The former Dock limit also set the column count. Keep its effective value once.
        if(!preferences.contains(SECOND_COLUMNS))synchronized(MUTATIONS){
            if(!preferences.contains(SECOND_COLUMNS))preferences.edit().putInt(SECOND_COLUMNS,appearance("dock-limit")).apply();
        }
    }
    private void initializeKeySoundsDefault(){
        if(preferences.contains("key-sounds"))return;
        boolean hasOther=false;
        for(String key:preferences.getAll().keySet())if(!"show-date".equals(key)){hasOther=true;break;}
        long first=0,last=0;
        try{
            android.content.pm.PackageInfo info=app.getPackageManager().getPackageInfo(app.getPackageName(),0);
            first=info.firstInstallTime;last=info.lastUpdateTime;
        }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        boolean enabled=defaultKeySoundsForInstall(false,hasOther,first,last);
        preferences.edit().putBoolean("key-sounds",enabled).apply();
        if(enabled)KeySounds.prepare(app);
    }
    static boolean defaultKeySoundsForInstall(boolean hasSavedPreference,boolean hasOtherPreferences,long firstInstallTime,long lastUpdateTime){
        return !hasSavedPreference&&!hasOtherPreferences&&firstInstallTime>0&&firstInstallTime==lastUpdateTime;
    }
    String layout(){return option(Option.LAYOUT);}
    boolean galleryLayout(){return "gallery".equals(layout());}
    void layout(String layout){synchronized(MUTATIONS){if(!Option.LAYOUT.accepts(layout))throw new IllegalArgumentException("Unknown home layout");preferences.edit().putString("home-layout",layout).apply();DiagnosticLog.info("desktop.layout",layout);}}
    boolean enabled(Toggle toggle){return preferences.getBoolean(toggle.key,toggle.fallback);}
    void saveToggle(Toggle toggle,boolean value)throws IOException{
        switch(toggle){
            case TIME:case DATE:case APPS:case BACKGROUND:case NAMES:
                synchronized(MUTATIONS){preferences.edit().putBoolean(toggle.key,value).apply();}
                DiagnosticLog.info("desktop.setting",toggle.key+"="+value);
                break;
            case MAGNIFY:saveAppearance(toggle.key,value);break;
            default:savePhoneValue(toggle.key,value);
        }
    }
    boolean showDate(){return enabled(Toggle.DATE);}
    boolean showSeconds(){return enabled(Toggle.SECONDS);}
    boolean showLunarDate(){return enabled(Toggle.LUNAR);}
    boolean showHomeQuote(){return showHomeQuote(WallpaperStore.get(app).dailyMovieSelected());}
    boolean showHomeQuote(boolean movieWallpaper){return preferences.getBoolean(DailyQuote.HOME,false)&&!showMovieInfo(movieWallpaper);}
    String forecastDays(){return preferences.getString(FORECAST_DAYS,"2");}
    boolean weatherSound(){return enabled(Toggle.SOUND);}
    boolean wallpaperSound(WallpaperCatalog wall){
        return wall.weather?weatherSound()&&"weather".equals(WeatherWallpaperMode.selected(app)):wall.audible();
    }
    void toggleWallpaperSound()throws IOException{
        WallpaperStore store=WallpaperStore.get(app);
        WallpaperCatalog wall=store.snapshot();
        if(wall.weather)savePhoneValue(WEATHER_SOUND,!weatherSound());
        else if(wall.rotating)throw new IOException("轮换背景保持静音");
        else store.sound(!wall.sound);
    }
    boolean showForecast(boolean weatherWallpaper){return showForecast(weatherWallpaper,galleryLayout());}
    boolean showForecast(boolean weatherWallpaper,boolean gallery){
        return weatherWallpaper&&!gallery&&!showHomeQuote(false)&&preferences.getBoolean(FORECAST,false);
    }
    boolean showScreensaverQuote(){return preferences.getBoolean(DailyQuote.SAVER,false);}
    boolean showMovieInfo(boolean movieWallpaper){return movieWallpaper&&preferences.getBoolean(MOVIE_INFO,true);}
    void greetingEnabled(boolean enabled){synchronized(MUTATIONS){preferences.edit().putBoolean("greeting-enabled",enabled).apply();DiagnosticLog.info("desktop.greeting.visibility",String.valueOf(enabled));}}
    boolean greetingEnabled(){return preferences.getBoolean("greeting-enabled",true);}
    String greetingText(String fallback){return preferences.getString("greeting-text",fallback);}
    static String automaticGreeting(boolean chinese,int hour){return hour<11?(chinese?"早上好":"Good morning"):hour<18?(chinese?"下午好":"Good afternoon"):(chinese?"晚上好":"Good evening");}
    boolean avatarEnabled(){return preferences.getBoolean("greeting-avatar-enabled",false);}
    String avatarFile(){return preferences.getString("greeting-avatar-file","");}
    /** Called on the editor worker only, after its candidate file has been flushed. */
    void saveGreeting(boolean enabled,String text,boolean avatarEnabled,String file) throws IOException {saveGreeting(enabled,text,avatarEnabled,file,null);}
    void saveGreeting(boolean enabled,String text,boolean avatarEnabled,String file,String expectedText) throws IOException {synchronized(MUTATIONS){
        if(expectedText!=null&&!greetingText("").equals(expectedText))throw new IOException("问候语已在其他位置修改，请返回后重新编辑");
        if(!file.isEmpty()&&!GreetingAvatarStore.validName(file))throw new IOException("无效的头像 / Invalid avatar");
        Map<String,?> before=preferences.getAll();
        boolean written=preferences.edit().putBoolean("greeting-enabled",enabled).putString("greeting-text",text.replace('\r',' ').replace('\n',' ').replace('\t',' ').trim())
            .putBoolean("greeting-avatar-enabled",avatarEnabled&&!file.isEmpty()).putString("greeting-avatar-file",file).commit();
        if(!written){
            // commit can fail after updating the in-memory map. Restore these four keys too.
            SharedPreferences.Editor rollback=preferences.edit();
            for(String key:new String[]{"greeting-enabled","greeting-text","greeting-avatar-enabled","greeting-avatar-file"}){
                Object value=before.get(key);if(value instanceof Boolean)rollback.putBoolean(key,(Boolean)value);else if(value instanceof String)rollback.putString(key,(String)value);else rollback.remove(key);
            }
            rollback.commit();throw new IOException("保存失败，请检查电视存储空间后重试 / Unable to save settings");
        }
        DiagnosticLog.info("desktop.greeting.saved","enabled="+enabled+" avatar="+(avatarEnabled&&!file.isEmpty()));
    }}
    boolean keySounds(){return preferences.getBoolean("key-sounds",false);}
    KeySoundTheme keySoundTheme(){return KeySoundTheme.from(preferences.getString("key-sound-theme",KeySoundTheme.WOOD.id));}
    String keySoundChoice(){return keySounds()?keySoundTheme().id:"off";}
    void keySoundChoice(String choice)throws IOException{
        boolean enabled=!"off".equals(choice);
        if(enabled&&!KeySoundTheme.valid(choice))throw new PhoneSettingsServer.Rejected("按键音选项无效");
        synchronized(MUTATIONS){
            // Retain the last tone for the Quick Control switch and existing backups.
            if(enabled)saveValue("key-sound-theme",choice,"key-sounds",true);
            else saveValue("key-sounds",false);
            KeySounds.playChoice(app,choice);
        }
    }
    void keySoundTheme(String theme)throws IOException{savePhoneValue("key-sound-theme",theme);}
    void keySounds(boolean enabled){synchronized(MUTATIONS){preferences.edit().putBoolean("key-sounds",enabled).apply();}if(enabled)KeySounds.prepare(app);else KeySounds.stop();}
    boolean showTime(){return enabled(Toggle.TIME);}
    // Older configurations and backups have only the visibility switch.
    String appTitlePosition(){return preferences.getString("app-title-position",preferences.getBoolean("show-app-title",true)?"below":"hidden");}
    static final String APP_FOCUS_STYLE=DesktopSettingsSchema.APP_FOCUS_STYLE;
    static final String FOCUS_OUTLINE=DesktopSettingsSchema.FOCUS_OUTLINE;
    static final String[] APP_FOCUS_STYLES=Option.FOCUS.values;
    String appFocusStyle(){return option(Option.FOCUS);}
    static final String TOP_SHELF = DesktopSettingsSchema.TOP_SHELF;
    boolean topShelf(){return enabled(Toggle.SHELF);}
    boolean showHomeApps(){return enabled(Toggle.APPS);}
    boolean recentApps(){return enabled(Toggle.RECENT);}
    boolean autoOpenUsb(){return enabled(Toggle.USB);}
    boolean hideHomeAppsOnSecondScreen(){return enabled(Toggle.HIDE_HOME);}
    String appListSignature(){return showWatchTv()+":"+appearance("dock-limit")+":"+hideHomeAppsOnSecondScreen()+":"+iconShape();}
    boolean showWatchTv(){return enabled(Toggle.WATCH);}
    static final String[] CONTROL_VISIBILITY=Option.CONTROL.values;
    String quickControlVisibility(){return option(Option.CONTROL);}
    boolean controlFocusOnly(){return "focus".equals(quickControlVisibility());}
    boolean showDockBackground(){return enabled(Toggle.BACKGROUND);}
    boolean showAllAppsNames(){return enabled(Toggle.NAMES);}
    String iconShape(){return option(Option.SHAPE);}
    String appearanceSelection(String key){
        if(GlassStyle.KEY.equals(key))return glassStyle().id;
        Option option=DesktopSettingsSchema.appearanceOption(key);
        if(option==null)return String.valueOf(appearance(key));
        if(option==Option.TIME)return option.values[!showTime()?0:showSeconds()?2:1];
        if(option==Option.DATE)return option.values[!showDate()?0:showLunarDate()?2:1];
        return option==Option.TITLES?appTitlePosition():option(option);
    }
    private String option(Option option){
        String fallback=option.fallback();
        String value=preferences.getString(option.key,fallback);
        return option.accepts(value)?value:fallback;
    }
    int appearance(String key){
        if(Range.DOCK_LIMIT.key.equals(key)||SECOND_COLUMNS.equals(key)){
            if(Range.DOCK_LIMIT.key.equals(key)&&!preferences.contains(key))return defaultDockLimit(dock.getString("packages","[]"));
            // Older installations could display 12. Keep their full pin list intact.
            return DesktopSettingsSchema.defaultDockLimit(preferences.getInt(key,Range.DOCK_LIMIT.fallback));
        }
        int fallback=Range.SCALE.key.equals(key)?Range.SCALE.fallback:Range.MAGNIFICATION.key.equals(key)?Range.MAGNIFICATION.fallback:16;
        return preferences.getInt(key,fallback);
    }
    static int defaultDockLimit(String saved){
        try{return DesktopSettingsSchema.defaultDockLimit(new org.json.JSONArray(saved).length());}
        catch(org.json.JSONException error){return 5;} // DockStore reports malformed saved content when loading it.
    }
    boolean dockMagnify(){return enabled(Toggle.MAGNIFY);}
    GlassStyle.Mode glassStyle(){return GlassStyle.read(preferences);}
    void saveLegacyGlass(boolean enabled)throws IOException {
        synchronized(MUTATIONS){
            if(enabled!=(glassStyle()!=GlassStyle.Mode.TRANSLUCENT))
                saveValue(GlassStyle.KEY,enabled?GlassStyle.Mode.FROSTED.id:GlassStyle.Mode.TRANSLUCENT.id);
        }
    }
    void saveAppearance(String key,Object value)throws IOException {synchronized(MUTATIONS){
        if(!DesktopSettingsSchema.isValidAppearanceValue(key,value,GlassStyle.KEY.equals(key)&&GlassStyle.Mode.find(value)!=null))throw new IOException("外观参数无效");
        // Each mode maps to the two existing backup keys. Publish both flags in one edit.
        if(Option.TIME.key.equals(key))saveValue(Toggle.TIME.key,!"off".equals(value),Toggle.SECONDS.key,"hms".equals(value));
        else if(Option.DATE.key.equals(key))saveValue(Toggle.DATE.key,!"off".equals(value),Toggle.LUNAR.key,"lunar".equals(value));
        else saveValue(key,value);
    }}
    void savePhoneValue(String key,Object value)throws IOException {
        boolean valid=DesktopSettingsSchema.isPhoneBooleanKey(key,DailyQuote.HOME,DailyQuote.SAVER)&&value instanceof Boolean
            ||"greeting-text".equals(key)&&value instanceof String&&((String)value).length()<=GreetingInputServer.MAX_TEXT
            ||"home-layout".equals(key)&&Option.LAYOUT.accepts(value)
            ||FORECAST_DAYS.equals(key)&&Option.DAYS.accepts(value)
            ||"key-sound-theme".equals(key)&&KeySoundTheme.valid(value);
        if(!valid)throw new IOException("设置内容无效");
        synchronized(MUTATIONS){
            if(WEATHER_SOUND.equals(key)){
                if(!WallpaperStore.get(app).weatherEnabled()||!"weather".equals(WeatherWallpaperMode.selected(app)))
                    throw new PhoneSettingsServer.Rejected("请先选择动态天气壁纸");
                saveValue(key,value);
                if(Boolean.TRUE.equals(value))DesktopMedia.use(app,"ambience");
            }else if(FORECAST_DAYS.equals(key)){
                if(!showForecast(WallpaperStore.get(app).weatherEnabled()))throw new PhoneSettingsServer.Rejected("请先开启预报卡片");
                saveValue(key,value);
            }else if(DailyQuote.HOME.equals(key)||MOVIE_INFO.equals(key)||FORECAST.equals(key))saveHomeContent(key,(Boolean)value);
            else if(DailyQuote.SAVER.equals(key)){
                WallpaperStore.get(app);
                ScreensaverStore saver=ScreensaverStore.get(app);
                synchronized(saver){
                    ScreensaverSettings current=saver.current();
                    if(current==null||current.digitalMode())throw new PhoneSettingsServer.Rejected("当前屏保内容无法设置每日格言");
                    saveValue(key,value);
                }
            }else saveValue(key,value);
        }
        if("key-sound-theme".equals(key)||"key-sounds".equals(key)&&Boolean.FALSE.equals(value))KeySounds.stop();
        else if("key-sounds".equals(key))KeySounds.prepare(app);
    }
    String homeInfo(boolean movie,boolean weather){
        if(showMovieInfo(movie))return "movie";
        if(showHomeQuote(movie))return "quote";
        return showForecast(weather)?"forecast":"off";
    }
    String[] homeInfoOptions(boolean movie,boolean weather){
        if(movie)return new String[]{"off","quote","movie"};
        if(weather&&!galleryLayout())return new String[]{"off","quote","forecast"};
        return new String[]{"off","quote"};
    }
    static String[] homeInfoLabels(String[] options,boolean chinese){
        if(options.length==2)return chinese?new String[]{"关闭","每日格言"}:new String[]{"Off","Daily quote"};
        boolean movie="movie".equals(options[2]);
        return chinese?new String[]{"关闭","每日格言",movie?"影片信息":"天气预报"}:
            new String[]{"Off","Daily quote",movie?"Movie info":"Forecast"};
    }
    void saveHomeInfo(String value)throws IOException{
        synchronized(MUTATIONS){
            WallpaperStore wallpaper=WallpaperStore.get(app);
            synchronized(wallpaper){
                boolean movie=wallpaper.dailyMovieSelected(),forecast=wallpaper.weatherEnabled()&&!galleryLayout();
                if("movie".equals(value)&&!movie)throw new PhoneSettingsServer.Rejected("选择每日电影后可设置影片信息");
                if("forecast".equals(value)&&!forecast)throw new PhoneSettingsServer.Rejected("天气预报需要经典布局和天气壁纸");
                if(!"movie".equals(value)&&!"forecast".equals(value)&&!"quote".equals(value)&&!"off".equals(value))
                    throw new IllegalArgumentException("Unknown desktop information");
                // Only replace the visible slot. Keep dormant preferences for other wallpaper types.
                String related=movie?MOVIE_INFO:forecast?FORECAST:null;
                saveValue(DailyQuote.HOME,"quote".equals(value),related,"movie".equals(value)||"forecast".equals(value));
            }
        }
    }
    private void saveHomeContent(String key,boolean enabled)throws IOException{
        if(enabled)saveHomeInfo(MOVIE_INFO.equals(key)?"movie":FORECAST.equals(key)?"forecast":"quote");
        else saveValue(key,false);
    }
    private void saveValue(String key,Object value)throws IOException{saveValue(key,value,null,false);}
    private void saveValue(String key,Object value,String relatedKey,boolean relatedValue)throws IOException {
        Map<String,?> before=preferences.getAll();
        SharedPreferences.Editor edit=preferences.edit();
        put(edit,key,value);
        if(relatedKey!=null)edit.putBoolean(relatedKey,relatedValue);
        if(!edit.commit()){
            SharedPreferences.Editor rollback=preferences.edit();
            restore(rollback,before,key);
            if(relatedKey!=null)restore(rollback,before,relatedKey);
            rollback.commit();
            DiagnosticLog.info("desktop.configuration.result","result=FAILED reason=commit_failed");
            throw new IOException("保存失败，已保留当前外观");
        }
        DiagnosticLog.info("desktop.configuration.result","result=SAVED field="+key+" visualVerified=false");
    }
    private static void restore(SharedPreferences.Editor editor,Map<String,?> before,String key){
        Object old=before.get(key);
        if(old==null)editor.remove(key);else put(editor,key,old);
    }
    private static void put(SharedPreferences.Editor edit,String key,Object value){if(value instanceof String)edit.putString(key,(String)value);else if(value instanceof Boolean)edit.putBoolean(key,(Boolean)value);else edit.putInt(key,(Integer)value);}
    String homeBlurMode(){return option(Option.BLUR);}
    void homeBlurMode(String mode)throws IOException{if(!Option.BLUR.accepts(mode))throw new IOException("模糊方式无效");synchronized(MUTATIONS){saveValue("home-blur-mode",mode);}}
    private static String adjustmentKey(boolean second,Range range){
        return (second?"second-wallpaper-":"home-wallpaper-")+range.key;
    }
    int adjustment(boolean second,Range range){
        if(!range.isWallpaperEffect())return appearance(range.key);
        int value=preferences.getInt(adjustmentKey(second,range),range.fallback);
        if(range==Range.BLUR)return DesktopSettingsSchema.clampBlur(value);
        if(range==Range.BRIGHTNESS)return DesktopSettingsSchema.clampBrightness(value);
        return DesktopSettingsSchema.clampFade(value);
    }
    void saveAdjustment(boolean second,Range range,int value,Integer expected)throws IOException {synchronized(MUTATIONS){
        if(expected!=null&&expected!=adjustment(second,range))
            throw new IOException("设置已变化，请重新调整 / Setting changed. Adjust again.");
        if(!range.isWallpaperEffect()){saveAppearance(range.key,value);return;}
        if(!DesktopSettingsSchema.validWallpaperEffect(range.key,value))throw new IllegalArgumentException("Wallpaper effect outside range");
        saveValue(adjustmentKey(second,range),value);
    }}
    boolean showButtons(){return preferences.getBoolean("show-buttons",true);}
    void showWatchTv(boolean show)throws IOException{savePhoneValue("show-watch-tv",show);}
}
