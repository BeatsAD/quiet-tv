package home.quiet.tv;

import android.content.Context;
import home.quiet.tv.data.DesktopSettingsSchema;
import home.quiet.tv.data.DesktopSettingsSchema.*;
import android.content.pm.ResolveInfo;
import static home.quiet.tv.data.DesktopSettingsSchema.choice;
import static home.quiet.tv.data.DesktopSettingsSchema.field;
import static home.quiet.tv.data.DesktopSettingsSchema.range;
import java.io.IOException;
import java.io.File;
import java.util.*;
import org.json.*;

/** Explicit phone fields over shared TV configuration. No arbitrary preference keys are accepted. */
final class PhoneSettingsConfiguration implements PhoneSettingsState.Source {
    private final Context context;
    private final DesktopSettingsStore desktop;
    private static final Toggle[] TOGGLES=Toggle.values();
    private static final Set<String> OTHER_SWITCHES=new HashSet<>(Arrays.asList(
        "showHomeQuote","showForecast","showScreensaverQuote","keySounds","showMovieInfo","showGreeting","showAvatar",
        "dockGlass","globalGlass","saverDoubleOk","saverClock","saverWeather","saverSound","saverFlipSeconds",
        "saverFlipSound","saverAnalogClock","saverCalendar","saverLunarDate","saverSeconds","dayNight","wallSound"));
    private final String fallback;
    private final boolean chinese;
    private final Runnable changed,mediaNamesChanged;
    private final PhoneSettingsPreview preview;
    private final PhoneSettingsIcons icons;
    private final String scope=UUID.randomUUID().toString();
    private final PhoneSettingsFiles files;private final PhoneSettingsBackups backups;private final PhoneSettingsUpdates updates;private final PhoneSettingsHelp help;private final PhoneSettingsGeneral general;private final PhoneSettingsChildren children;private final PhoneSettingsApplications applications;private final PhoneSettingsActions actions;private final PhoneSettingsTasks tasks;private final PhoneSettingsMedia media;
    PhoneSettingsConfiguration(Context context,boolean chinese,String fallback,PhoneSettingsTasks tasks,Runnable changed,Runnable mediaNamesChanged,Runnable ended){this.context=context;desktop=new DesktopSettingsStore(context);this.chinese=chinese;this.fallback=fallback;this.tasks=tasks;this.changed=changed;this.mediaNamesChanged=mediaNamesChanged;icons=new PhoneSettingsIcons(context,tasks,scope,changed);actions=new PhoneSettingsActions(context);children=new PhoneSettingsChildren(context,changed);applications=new PhoneSettingsApplications(context,tasks,scope,changed,children.parent);general=new PhoneSettingsGeneral(context,tasks,scope,changed);preview=PhoneSettingsPreview.get(context);files=new PhoneSettingsFiles(context,tasks,scope,changed);backups=new PhoneSettingsBackups(context,tasks,scope,changed,ended,files);updates=new PhoneSettingsUpdates(context);help=new PhoneSettingsHelp(context,tasks,scope);media=new PhoneSettingsMedia(context,tasks,scope,fallback,changed,files,backups);}
    void offerFile(String id)throws IOException{files.offer(id);}
    public String[] domains(){return new String[]{"appearance","feedback","greeting","holiday","wallpaper","dock","buttons","weather","catalog","quick","screensaver","saverLibrary","movieWall","uploads","tasks","audio","power","apps","child","childUsage","quiz","parent","weatherInfo","boot","guard","management","inputs","systemSettings","cache","files","appFolders","backup","update","diagnostics","components","desktopSwitch","bootAds","icons"};}
    public Object lock(String domain){switch(domain){case "saverLibrary":return ScreensaverStore.get(context);case "holiday":return HolidaySettings.LOCK;case "icons":return AppCoverStore.get(context);case "desktopSwitch":return DesktopSwitch.get(context);case "bootAds":return BootAdSettings.get(context);case "boot":return BootAppStore.class;case "inputs":case "guard":case "management":case "systemSettings":case "cache":return general;case "files":return files;case "backup":return backups;case "update":return updates;case "diagnostics":return help;case "child":case "childUsage":case "parent":return ChildModeStore.LOCK;case "quiz":return ChildQuizStore.LOCK;case "wallpaper":case "screensaver":return WallpaperStore.get(context);case "buttons":return HomeButtonStore.LOCK;case "quick":return QuickControlStore.LOCK;case "movieWall":return FeiniuMovieWall.get(context);case "catalog":return preview;case "tasks":return tasks;default:return DesktopSettingsStore.MUTATIONS;}}
    public JSONObject read(String domain)throws IOException {
        try{
            switch(domain){
                case "appearance":{
                    WallpaperStore walls=WallpaperStore.get(context);
                    boolean movie=walls.dailyMovieSelected();
                    JSONObject state=new JSONObject();
                    for(Toggle toggle:TOGGLES)if("appearance".equals(toggle.domain()))state.put(toggle.field,desktop.enabled(toggle));
                    Calendar today=state.getBoolean(Toggle.LUNAR.field)?Calendar.getInstance():null;
                    return state.put("homeBrightness",desktop.adjustment(false,Range.BRIGHTNESS)).put("homeBlur",desktop.adjustment(false,Range.BLUR))
                        .put("homeBlurMode",WallpaperGpuSupport.available(context)?desktop.homeBlurMode():"uniform")
                        .put("homeFade",desktop.adjustment(false,Range.FADE)).put("secondBlur",desktop.adjustment(true,Range.BLUR))
                        .put("secondBrightness",desktop.adjustment(true,Range.BRIGHTNESS)).put("secondFade",desktop.adjustment(true,Range.FADE))
                        .put("secondColumns",desktop.appearance(DesktopSettingsStore.SECOND_COLUMNS))
                        .put("layout",desktop.layout()).put("iconShape",desktop.iconShape())
                        .put(Option.TIME.field,desktop.appearanceSelection(Option.TIME.key))
                        .put(Option.DATE.field,desktop.appearanceSelection(Option.DATE.key))
                        .put("homeInfo",desktop.homeInfo(movie,walls.weatherEnabled()))
                        .put("showMovieInfo",desktop.showMovieInfo(movie))
                        .put("showHomeQuote",desktop.showHomeQuote(movie)).put("showForecast",desktop.showForecast(walls.weatherEnabled()))
                        .put("forecastDays",desktop.forecastDays()).put("showScreensaverQuote",desktop.showScreensaverQuote())
                        .put("dailyQuote",dailyQuote()).put("lunarDate",today==null?"":LunarDate.format(today))
                        .put("lunarDateFor",today==null?"":LunarDate.key(today))
                        .put("appNames",desktop.appTitlePosition()).put("appFocusStyle",desktop.appFocusStyle());
                }
                case "child":return children.configuration();case "childUsage":return children.usage();case "quiz":return children.quiz();case "parent":return children.parent.state();
                case "apps":return applications.state();case "icons":return icons.state();
                case "audio":return actions.audio();
                case "holiday":return holidayState(new HolidaySettings(context).read());
                case "power":return PhonePowerReceiver.state(context);
                case "feedback":return new JSONObject().put("keySounds",desktop.keySounds()).put("keySoundTheme",desktop.keySoundTheme().id)
                    .put("keySoundChoice",desktop.keySoundChoice());
                case "greeting":return new JSONObject().put("greeting",desktop.greetingText(fallback)).put("automaticGreeting",DesktopSettingsStore.automaticGreeting(chinese,Calendar.getInstance().get(Calendar.HOUR_OF_DAY))).put("showGreeting",desktop.greetingEnabled()).put("showAvatar",desktop.avatarEnabled()).put("avatar",desktop.avatarFile().isEmpty()?"":"api/resources/avatar/"+desktop.avatarFile());
                case "wallpaper":{
                    WallpaperStore store=WallpaperStore.get(context);WallpaperCatalog catalog=store.snapshot();String mode=catalog.weather&&WeatherWallpaperMode.supported(context)?"weather":WallpaperCatalog.DAILY.equals(catalog.current)?"daily":catalog.rotating?"rotation":"fixed";
                    String staticPreview=HomeActivity.staticWeatherPreviewKey();
                    String selected=mode.equals("weather")?WeatherWallpaperMode.selected(context):"";
                    String engine=selected.isEmpty()?"none":!staticPreview.isEmpty()||"weather-static".equals(selected)?"static":"gpu";
                    return new JSONObject().put("weatherComponent",selected).put("weatherEngine",engine).put("weatherStaticReady",WeatherWallpaperMode.staticReady(context)).put("wallpaperBuiltinHidden",catalog.wallpaperBuiltinHidden).put("wallpaper",catalog.current).put("wallMode",mode)
                        .put("wallRotationIds",new JSONArray(catalog.selection.ids)).put("wallSubset",catalog.subset())
                        .put("wallImageInterval",catalog.imageInterval()).put("dailySource",DailyWallpaperLoader.source(catalog)).put("dailyPending",store.dailyPending()).put("dailyWallpaper",dailyInfo(catalog)).put("rotation",WallpaperRotation.legacyMinutes(catalog.rotationSeconds)).put("rotationSeconds",catalog.rotationSeconds).put("wallVideo",catalog.dynamic()).put("wallSound",catalog.audible()).put("wallVolume",catalog.volume).put("weatherQuality",catalog.weatherQuality).put("dayNight",catalog.weatherDayNight).put("manualVersion",store.manualVersion()).put("previewKey",engine.equals("static")?staticPreview:store.imageKey(catalog.current));
                }
                case "dock":
                    GlassStyle.Mode glass=desktop.glassStyle();
                    boolean legacyGlass=glass!=GlassStyle.Mode.TRANSLUCENT;
                    return new JSONObject().put("dockScale",desktop.appearance("dock-scale")).put("dockMagnification",desktop.appearance("dock-magnification")).put("dockLimit",desktop.appearance("dock-limit")).put("dockMagnify",desktop.dockMagnify()).put("glassStyle",glass.id).put("globalGlass",legacyGlass).put("dockGlass",legacyGlass).put("dockBackground",desktop.showDockBackground()).put("dockApps",new JSONArray(new DockStore(context).load())).put("gridOrder",new JSONArray(new HomeOrderStore(context).displayOrder()));
                case "buttons":return new JSONObject().put("homeButtons",new JSONArray(new HomeButtonStore(context).read().ids)).put("quickControlVisibility",desktop.quickControlVisibility());
                case "appFolders":return new AppFolderStore(context).read().json().put("pinned",new JSONArray(new DockStore(context).load()));
                case "files":return files.state();case "backup":return backups.state();case "update":return updates.state();case "diagnostics":return help.diagnosticState();
                case "weather":return general.weather();case "weatherInfo":return general.weatherInfo(desktop);case "boot":return general.startup();case "guard":return general.guard();case "systemSettings":return general.systemSettings();case "cache":return general.cache();case "management":return general.management();case "inputs":return general.inputs();
                case "saverLibrary":return SaverLibrary.get(context).state(true);
                case "components":return componentSnapshot();
                case "desktopSwitch":return DesktopSwitch.get(context).state();
                case "bootAds":return BootAdSettings.get(context).snapshot();
                case "catalog":return preview.signature().put("media",PhoneSettingsState.revision(library(WallpaperStore.get(context).snapshot())));
                case "quick":return new JSONObject().put("quickControls",new JSONArray(quick().read().ids));
                case "movieWall":return new JSONObject().put("movieWall",FeiniuMovieWall.get(context).state());
                case "screensaver":{WallpaperCatalog screensaverCatalog=WallpaperStore.get(context).snapshot();return saverValues(ScreensaverStore.get(context).snapshot(screensaverCatalog),screensaverCatalog);}
                case "uploads":return new JSONObject().put("policyVersion",1);
                case "tasks":return tasks.snapshot(scope);
                default:throw new IllegalArgumentException();
            }
        }catch(JSONException e){throw new IOException(e);}
    }
    public JSONObject metadata()throws IOException {
        try{
            JSONObject fields=new JSONObject()
                .put("keySounds",field("feedback","按键音","toggle"))
                .put("greeting",field("greeting","问候语","text").put("maxLength",GreetingInputServer.MAX_TEXT))
                .put("wallpaper",field("wallpaper","桌面背景","select"));
            desktopFields(fields);
            choice(fields,"keySoundTheme","feedback","按键音色",KeySoundTheme.ids(),KeySoundTheme.titles(true));
            choice(fields,"keySoundChoice","feedback","按键音",KeySoundTheme.choiceIds(),KeySoundTheme.choiceTitles(true));
            JSONArray quickCatalog=new JSONArray(),buttonCatalog=new JSONArray();JSONObject quickIcons=new JSONObject();java.util.Set<String> glyphs=new java.util.LinkedHashSet<>();
            for(String id:QuickControlStore.PANEL_ITEMS){String glyph=QuickControlPreviewView.glyph(id);glyphs.add(glyph);quickCatalog.put(new JSONObject().put("id",id).put("title",QuickControlStore.title(id,true)).put("shortTitle",QuickControlStore.shortTitle(context,id,true)).put("glyph",glyph));}
            for(String id:HomeButtonStore.EDITABLE){glyphs.add(HomeButtonStore.glyph(id));buttonCatalog.put(new JSONObject().put("id",id).put("title",HomeButtonStore.title(id,true)));}
            java.util.Collections.addAll(glyphs,"range-sun-low","range-sun-high","range-speaker-low","range-speaker-high","speaker-off","device-mobile","header-control");for(String glyph:glyphs)quickIcons.put(glyph,QuickControlIcon.description(glyph));
            HomeAppCatalog apps=new HomeAppCatalog(context);
            LinkedHashMap<String,ResolveInfo> launchable=apps.launchable();
            AppFolderStore.State folders=new AppFolderStore(context).read();
            List<HomeAppCatalog.Entry> choices=apps.load(folders.catalogPins(new DockStore(context).load()),false,launchable);
            WallpaperStore walls=WallpaperStore.get(context);
            WallpaperCatalog catalog;
            ScreensaverSettings saver;
            synchronized(walls){
                catalog=walls.snapshot();
                saver=ScreensaverStore.get(context).snapshot(catalog);
            }
            mediaFields(fields,catalog,saver);childFields(fields);generalFields(fields,launchable.values());JSONObject audio=actions.audio();range(fields,"volume","audio","音量",0,audio.getInt("maximum"),1,"",1);if(!audio.getBoolean("available"))fields.getJSONObject("volume").put("disabledReason","此电视音量由外部设备或系统控制");
            JSONObject metadata=new JSONObject().put("device",new JSONObject().put("name",android.os.Build.MODEL).put("version",BuildConfig.VERSION_NAME).put("build",BuildConfig.VERSION_CODE).put("sdk",android.os.Build.VERSION.SDK_INT).put("channel",BuildConfig.UPDATE_CHANNEL))
                .put("fields",fields).put("wallpapers",library(catalog)).put("uploadLimits",media.limits()).put("homeApps",preview.entries(folders.project(choices))).put("folderApps",preview.folderApps(folders.enabled?choices:Collections.emptyList())).put("apps",applications.entries()).put("childApps",children.apps(launchable.values())).put("quickCatalog",quickCatalog).put("quickIcons",quickIcons).put("homeButtonCatalog",buttonCatalog)
                .put("iconLibrary",icons.metadata()).put("dailyWallpaper",dailyInfo(catalog)).put("actions",new JSONObject().put("backup.list",true).put("diagnostics.export",true).put("guard.open",true).put("bootAds.open",true).put("inputs.open",true).put("quick.run",true).put("quick.reset",true).put("quick.add",true).put("wallpaper.daily",true).put("files.preview",true)).put("pollIntervalMs",2500);
            metadata.put("squareIconPath",SurfaceCorners.squareIconPath());
            metadata.put("folderFocusOutlines",AppFolderArtwork.focusOutlines());
            JSONObject extra=help.metadata();
            for(Iterator<String> keys=extra.keys();keys.hasNext();){
                String key=keys.next();metadata.put(key,extra.get(key));
            }
            long now=System.currentTimeMillis();
            Calendar local=new GregorianCalendar(TimeZone.getDefault());
            local.setTimeInMillis(now);
            JSONObject lunar=new JSONObject().put("date",LunarDate.key(local))
                .put("text",LunarDate.screenText(local)).put("monthStarts",new JSONArray(LunarDate.monthStarts(local)));
            return metadata.put("serverTimeMs",now).put("timeZone",local.getTimeZone().getID()).put("saverLunar",lunar);
        }catch(JSONException e){throw new IOException(e);}
    }
    void connectionEnded(){children.parent.end();}
    void closed(){connectionEnded();general.closed();updates.close();}
    void delivered(String id){backups.delivered(id);}
    PhoneSettingsServer.Download download(String route)throws IOException{String[] parts=route.split("/",2);if(parts.length!=2)throw new PhoneSettingsServer.BadInput();switch(parts[0]){case "file":return files.download(parts[1]);case "backup":return backups.download(parts[1]);case "diagnostics":return help.download(parts[1]);default:throw new PhoneSettingsServer.BadInput();}}
    JSONObject about(boolean runtime)throws IOException{return help.about(runtime);}
    JSONObject places(String query)throws IOException{return general.places(query);}
    JSONObject parent(JSONObject value,PhoneSettingsServer.Active active)throws IOException{requireRestoreIdle();JSONObject result=children.parent.execute(value,active);changed.run();return result;}
    PhoneSettingsServer.Download previewFile(String id)throws IOException{return files.preview(id);}
    PhoneSettingsServer.Download previewVideo(String id)throws IOException{
        if(!WallpaperCatalog.userId(id))throw new PhoneSettingsServer.BadInput();
        WallpaperStore store=WallpaperStore.get(context);synchronized(store){WallpaperCatalog.Entry entry=store.entry(id);if(entry==null||!entry.video())throw new PhoneSettingsServer.BadInput();java.io.File file=store.file(id);if(file==null||!file.isFile())throw new PhoneSettingsServer.BadInput();String mime=PhoneSettingsVideo.mime(file);return new PhoneSettingsServer.Download(new java.io.FileInputStream(file),file.length(),id,mime);}
    }
    byte[] saverImage(String path)throws IOException{
        String[] parts=path.split("/",-1);
        if(parts.length<2||!SaverLibraryCatalog.validId(parts[1]))throw new PhoneSettingsServer.BadInput();
        SaverLibrary library=SaverLibrary.get(context);
        if("hd".equals(parts[0])){
            if(parts.length!=3||!parts[2].matches("[0-9a-f]{64}"))throw new PhoneSettingsServer.BadInput();
            if(!parts[2].equals(library.hdHash(parts[1])))throw new PhoneSettingsServer.Conflict();
            byte[] image=library.hdPreview(parts[1]);
            // A catalog refresh must not put a newer image into the phone's previous cache entry.
            if(!parts[2].equals(IconLibraryCache.hash(image)))throw new PhoneSettingsServer.Conflict();
            return image;
        }
        if(parts.length!=2)throw new PhoneSettingsServer.BadInput();
        if("thumb".equals(parts[0]))return library.thumbnail(parts[1]);
        if("active".equals(parts[0]))return library.phonePreview(parts[1],chinese);
        throw new PhoneSettingsServer.BadInput();
    }
    byte[] resource(String route)throws IOException{
        if(route.startsWith("movie-wall/"))return FeiniuMovieWall.get(context).posterBytes(route.substring("movie-wall/".length()));
        return route.startsWith("icon-library/")?icons.resource(route.substring(13)):preview.resource(route);
    }
    JSONObject task(String id)throws IOException{PhoneSettingsTasks.Job job=tasks.find(id);if(job==null||!job.key.startsWith(scope+"/"))throw new PhoneSettingsServer.BadInput();try{return job.json();}catch(JSONException e){throw new IOException(e);}}
    void importMedia(String id,java.io.InputStream in,long length,PhoneSettingsServer.Active active)throws IOException{
        requireRestoreIdle();
        if(!active.valid())throw new PhoneSettingsServer.Ended();
        home.quiet.components.MediaPacks.get(context).upload(id,in,length,()->{
            if(!active.valid())throw new PhoneSettingsServer.Ended();
        });
        changed.run();
    }
    JSONObject upload(String id,java.io.InputStream input,long length,PhoneSettingsServer.Active active)throws IOException{requireRestoreIdle();return media.upload(id,input,length,active);}
    private JSONArray library(WallpaperCatalog catalog)throws JSONException{
        WallpaperStore store=WallpaperStore.get(context);JSONArray entries=new JSONArray();
        for(WallpaperCatalog.Entry entry:catalog.entries()){
            int width=entry.width,height=entry.height;long bytes=entry.bytes;String kind=WallpaperCatalog.DEFAULT.equals(entry.id)?"color":WallpaperCatalog.DAILY.equals(entry.id)?"daily":entry.video()?"video":"image";
            if("daily".equals(kind)){WallpaperCatalog.DailyImage image=catalog.dailyImages.get(catalog.dailySource);if(store.cached(image)){width=image.width;height=image.height;bytes=store.dailyFile(image.source,image.slot).length();}}
            entries.put(new JSONObject().put("id",entry.id).put("name",entry.label(true)).put("kind",kind).put("video",entry.video()).put("canRename",entry.custom()).put("canDelete",entry.custom()||WallpaperCatalog.BUILTIN.equals(entry.id)).put("width",width).put("height",height).put("bytes",bytes).put("durationMs",entry.durationMs).put("posterVersion",entry.video()&&entry.custom()?store.posterKey(entry.id):""));
        }return entries;
    }
    private JSONObject dailyInfo(WallpaperCatalog catalog)throws JSONException{
        WallpaperStore store=WallpaperStore.get(context);WallpaperCatalog.DailyImage image=catalog.dailyImages.get(catalog.dailySource);
        boolean cached=store.cached(image);
        JSONObject info=new JSONObject().put("source",WallpaperCatalog.sourceLabel(catalog.dailySource,true)).put("sourceId",DailyWallpaperLoader.source(catalog)).put("cached",cached);
        if(image!=null)info.put("title",image.title).put("copyright",image.copyright).put("day",image.day).put("width",image.width).put("height",image.height).put("bytes",cached?store.dailyFile(image.source,image.slot).length():0);
        if(image!=null&&image.movie!=null)info.put("movie",image.movie.json().getJSONObject("movie")).put("contentDate",image.movie.contentDate).put("revision",image.movie.revision);
        return info;
    }
    private void desktopFields(JSONObject fields)throws JSONException{
        boolean avatarDisabled=!desktop.avatarEnabled()&&new GreetingAvatarStore(context).existing(desktop.avatarFile())==null;
        DesktopSettingsSchema.populateDesktopFields(
            fields,
            WallpaperGpuSupport.available(context),
            GlassStyle.IDS,
            DesktopSettingsSchema.GLASS_TITLES,
            TopShelfContent.supportedApps(true).toArray(new String[0]),
            avatarDisabled);
    }
    private void childFields(JSONObject fields)throws JSONException,IOException{
        fields.put("childEnabled",field("child","儿童模式","toggle"));choice(fields,"restTheme","child","休息屏保",new Object[]{1,0,2},new String[]{"云朵","森林","星空"});
        choice(fields,"quizInterval","quiz","答题间隔",new Object[]{10,15,20},new String[]{"10 分钟","15 分钟","20 分钟"});
        choice(fields,"quizGrade","quiz","年级",ChildQuizBank.GRADES,ChildQuizBank.GRADES);
    }
    private void generalFields(JSONObject fields,Collection<ResolveInfo> launchable)throws JSONException{
        fields.put("autoLocation",field("weather","自动定位","toggle")).put("cityCode",field("weather","天气城市","select"));
        List<Object> providers=new ArrayList<>();List<String> names=new ArrayList<>();WeatherClient client=new WeatherClient(context);for(String id:new String[]{"auto","qweather","uapi","openweather","openmeteo"})if(client.available(id)){providers.add(id);names.add("auto".equals(id)?"自动切换":WeatherClient.providerName(id));}choice(fields,"provider","weather","天气来源",providers.toArray(),names.toArray(new String[0]));
        AppNameStore aliases=new AppNameStore(context);
        List<Object> ids=new ArrayList<>();List<String> labels=new ArrayList<>();ids.add("");labels.add("QuietTV 首页");BootAppStore boot=new BootAppStore(context);for(ResolveInfo app:launchable){String pkg=app.activityInfo.packageName;if(boot.launchIntent(pkg)!=null){ids.add(pkg);labels.add(aliases.display(pkg,app.loadLabel(context.getPackageManager()).toString()));}}if(boot.tested()){ids.add(BootAppStore.HDMI);labels.add(boot.watchLabel());}choice(fields,"boot","boot","开机去向",ids.toArray(),labels.toArray(new String[0]));
        fields.put("bootWakeEnabled",field("boot","待机唤醒后也打开应用","toggle"));
    }
    private QuickControlStore quick(){return new QuickControlStore(new File(context.getFilesDir(),"quick-controls"));}
    private void mediaFields(JSONObject fields,WallpaperCatalog catalog,ScreensaverSettings saver)throws JSONException{
        boolean weather=WeatherWallpaperMode.supported(context);choice(fields,"wallMode","wallpaper","切换方式",weather?new Object[]{"fixed","rotation","daily","weather"}:new Object[]{"fixed","rotation","daily"},weather?new String[]{"固定一张","自动轮换","每日更新","随天气变化"}:new String[]{"固定一张","自动轮换","每日更新"});
        choice(fields,"dailySource","wallpaper","图片来源",new Object[]{WallpaperCatalog.BING,WallpaperCatalog.MICROSOFT,WallpaperCatalog.MOVIE},new String[]{"必应","微软壁纸","每日电影"});
        choice(fields,"rotation","wallpaper","轮换间隔",new Object[]{1,5,10,15,30,60,"custom"},new String[]{"1 分钟","5 分钟","10 分钟","15 分钟","30 分钟","60 分钟","自定义"});
        JSONArray intervals=new JSONArray();
        for(boolean minutes:new boolean[]{false,true})for(int seconds:WallpaperRotation.presets(minutes))
            intervals.put(new JSONObject().put("value",seconds).put("title",WallpaperRotation.label(seconds,minutes,true)));
        choice(fields,"wallRotateAll","wallpaper","自动轮换",new String[]{"image","video"},new String[]{"全部图片","全部视频"});
        fields.put("wallRotationIds",field("wallpaper","多选","order"));
        fields.put("saverRotationIds",field("screensaver","多选","order"));
        fields.put("saverImageSeconds",field("screensaver","图片轮换间隔","select").put("options",intervals)
            .put("min",WallpaperRotation.MIN_SECONDS).put("max",WallpaperRotation.MAX_SECONDS));
        fields.put("rotationSeconds",field("wallpaper","轮换间隔","select").put("options",intervals)
            .put("min",WallpaperRotation.MIN_SECONDS).put("max",WallpaperRotation.MAX_SECONDS));
        fields.put("dayNight",field("wallpaper","随昼夜变化","toggle"));
        if(WallpaperGpuSupport.available(context))choice(fields,"weatherQuality","wallpaper","天气画质上限",WeatherPerformance.MODES,WeatherPerformance.LABELS);
        String[] info=desktop.homeInfoOptions(catalog.dailyMovieSelected(),catalog.weather);
        choice(fields,"homeInfo","appearance","桌面信息",info,DesktopSettingsStore.homeInfoLabels(info,true));
        fields.put("showMovieInfo",field("appearance","显示影片信息","toggle"));
        if(catalog.dynamic()&&!catalog.weather){fields.put("wallSound",field("wallpaper","背景声音","toggle"));if(catalog.rotating)fields.getJSONObject("wallSound").put("disabledReason","当前方式保持静音");}
        range(fields,"wallVolume","wallpaper","壁纸音量",0,100,1,"%",1);
        int[] idleSeconds=ScreensaverSettings.IDLE_SECONDS;
        Object[] waits=new Object[idleSeconds.length];String[] labels=new String[waits.length];
        for(int i=0;i<waits.length;i++){
            int seconds=idleSeconds[i];
            waits[i]=saverIdleValue(seconds);
            labels[i]=ScreensaverSettings.idleLabel(seconds,true)+(seconds==0?"":"后");
        }
        choice(fields,"idle","screensaver","自动屏保",waits,labels);fields.put("saverDoubleOk",field("screensaver","双击确认键进入屏保","toggle"));choice(fields,"saverContent","screensaver","屏保内容",new Object[]{ScreensaverSettings.FOLLOW,ScreensaverSettings.CLOCK,ScreensaverSettings.FLIP,ScreensaverSettings.WALL,ScreensaverSettings.MOVIE_WALL,ScreensaverSettings.GREETING,ScreensaverSettings.CUSTOM},new String[]{"跟随桌面","时钟","翻页时钟","壁纸墙","影视墙","节日祝福","自定义"});
        fields.put("saverGreetingTitle",field("screensaver","祝福标题","text").put("maxLength",SaverGreeting.TITLE_LIMIT));
        fields.put("saverGreetingMessage",field("screensaver","祝福语","text").put("maxLength",SaverGreeting.MESSAGE_LIMIT));
        fields.put("saverSound",field("screensaver","屏保声音","toggle"));if(!saver.hasVideo(catalog))fields.getJSONObject("saverSound").put("disabledReason","选择视频屏保后可开启");
        range(fields,"saverVolume","screensaver","屏保音量",0,100,1,"%",1);
        fields.put("saverFlipSeconds",field("screensaver","显示秒","toggle")).put("saverFlipSound",field("screensaver","翻页声音","toggle"));
        fields.put("saverAnalogClock",field("screensaver","模拟时钟","toggle"))
            .put("saverCalendar",field("screensaver","日历","toggle"))
            .put("saverLunarDate",field("screensaver","显示农历","toggle"))
            .put("saverSeconds",field("screensaver","显示秒","toggle"));
        choice(fields,"saverAnalogStyle","screensaver","表盘样式",ScreensaverSettings.ClockOptions.STYLES,new String[]{"圆形","方形"});
        choice(fields,"saverDigitalLayout","screensaver","数字排版",ScreensaverSettings.ClockOptions.LAYOUTS,new String[]{"标准时间","大字日期"});
        fields.put("saverClock",field("screensaver","显示时钟","toggle")).put("saverWeather",field("screensaver","显示天气","toggle")).put("saverMedia",field("screensaver","屏保素材","select"));
        for(boolean clock:new boolean[]{true,false}){
            choice(fields,clock?"saverTimePlacement":"saverWeatherPlacement","screensaver",clock?"时钟":"天气",
                ScreensaverSettings.PLACEMENTS,new String[]{"关闭","左上角","右上角","左下角","居中","右下角"});
        }
        choice(fields,"saverClockPosition","screensaver","时钟位置",ScreensaverSettings.POSITIONS,new String[]{"左上角","右上角","居中","左下角","右下角"});choice(fields,"saverWeatherPosition","screensaver","天气位置",ScreensaverSettings.POSITIONS,new String[]{"左上角","右上角","居中","左下角","右下角"});
    }
    static JSONObject saverValues(ScreensaverSettings saver,WallpaperCatalog catalog)throws JSONException{
        return new JSONObject().put("saverBuiltinHidden",catalog.saverBuiltinHidden).put("idle",saverIdleValue(saver.idleSeconds)).put("saverDoubleOk",saver.doubleOk).put("saverContent",saver.mode)
            .put("saverGreetingArtwork",saver.greeting.artwork)
            .put("saverGreetingTitle",saver.greeting.title)
            .put("saverGreetingMessage",saver.greeting.message).put("saverClock",saver.showTime).put("saverWeather",saver.showWeather).put("saverSound",saver.sound).put("saverSoundActive",saver.sound&&saver.hasVideo(catalog)).put("saverFlipSeconds",saver.flipShowSeconds).put("saverFlipSound",saver.flipSound).put("saverMedia",saver.customMediaId(catalog)).put("saverClockPosition",saver.timePosition).put("saverWeatherPosition",saver.weatherPosition)
            .put("saverTimePlacement",saver.showTime?saver.timePosition:"off")
            .put("saverWeatherPlacement",saver.showWeather?saver.weatherPosition:"off")
            .put("saverRotationIds",new JSONArray(saver.selection.ids)).put("saverRotating",saver.rotating())
            .put("saverImageSeconds",saver.imageSeconds).put("saverImageInterval",saver.rotating()&&saver.selection.has(catalog,false))
            .put("saverHasVideo",saver.hasVideo(catalog)).put("saverVolume",saver.volume)
            .put("saverAnalogClock",saver.clock.analog).put("saverAnalogStyle",saver.clock.style)
            .put("saverDigitalLayout",saver.clock.layout).put("saverCalendar",saver.clock.calendar)
            .put("saverLunarDate",saver.clock.lunar).put("saverSeconds",saver.clock.seconds);}
    private void requireRestoreIdle()throws PhoneSettingsServer.Rejected{
        if(tasks.restoring()||DesktopBackups.get(context).restoreState().running())
            throw new PhoneSettingsServer.Rejected("桌面正在恢复，请等待完成后核对配置");
    }
    JSONObject connectMovieWall(JSONObject value,PhoneSettingsServer.Active active)throws IOException{
        if(value.length()!=5)throw new PhoneSettingsServer.BadInput();
        for(String key:new String[]{"provider","address","username","password","revision"})
            if(!(value.opt(key) instanceof String))throw new PhoneSettingsServer.BadInput();
        String provider=value.optString("provider"),address=value.optString("address").trim(),
                username=value.optString("username").trim(),password=value.optString("password");
        boolean shared=FeiniuMovieWall.SMB.equals(provider),plex=FeiniuMovieWall.PLEX.equals(provider);
        if((!shared&&!plex&&!FeiniuMovieWall.MEDIA.equals(provider))||address.isEmpty()
                ||address.length()>1024||username.length()>256||password.length()>(plex?2048:512))
            throw new PhoneSettingsServer.BadInput();
        if(plex&&password.trim().isEmpty())
            throw new PhoneSettingsServer.Rejected("请输入 Plex 访问令牌");
        if(!shared&&!plex&&username.isEmpty())
            throw new PhoneSettingsServer.Rejected("请输入媒体账号");
        FeiniuMovieWall wall=FeiniuMovieWall.get(context);
        synchronized(wall){
            if(!active.valid())throw new PhoneSettingsServer.Ended();
            requireRestoreIdle();
            if(wall.busy())throw new PhoneSettingsServer.Rejected("正在连接或同步，请稍后重试");
            if(!value.optString("revision").equals(PhoneSettingsState.revision(read("movieWall"))))
                throw new PhoneSettingsServer.Conflict();
            boolean started=shared?wall.syncSmb(address,username,password,null):wall.connect(provider,address,username,password,null);
            if(!started)throw new PhoneSettingsServer.Rejected("连接未提交，请重试");
            try{return new JSONObject().put("operation",wall.operation());}
            catch(JSONException e){throw new IOException(e);}
        }
    }
    private JSONObject holidayState(HolidaySettings.Snapshot snapshot)throws JSONException{
        return new JSONObject().put("holidaySettings",snapshot.phone(java.time.LocalDate.now(),chinese));
    }
    JSONObject holidayDate(JSONObject form)throws IOException{
        try{
            java.time.LocalDate date=HolidaySettings.draftDate(form,java.time.LocalDateTime.now());
            return new JSONObject().put("date",date==null?"":date.toString());
        }catch(JSONException|IllegalArgumentException|java.time.DateTimeException e){
            throw new PhoneSettingsServer.Rejected("此日期不可用");
        }
    }
    private PhoneSettingsState.Result writeHoliday(String field,Object value,PhoneSettingsServer.Active active)throws IOException{
        HolidaySettings store=new HolidaySettings(context);
        HolidaySettings.Snapshot snapshot=store.read();
        try{
            if("preview".equals(field)){
                HolidaySettings.Greeting greeting=value instanceof String?snapshot.greeting((String)value,chinese)
                    :value instanceof JSONObject?HolidaySettings.draft((JSONObject)value,chinese):null;
                if(greeting==null)throw new PhoneSettingsServer.BadInput();
                if(greeting.theme!=null&&!home.quiet.components.MediaPacks.get(context).ready("holiday")){
                    DesktopMedia.use(context,"holiday");
                    throw new PhoneSettingsServer.Rejected("请等待祝福素材就绪后再预览");
                }
                PhoneSettingsTasks.Job job=tasks.begin(scope+"/holiday/preview","节日祝福预览","preview",active,"holiday","open");
                tasks.start(job,task->{
                    if(!HomeActivity.phoneHolidayPreview(greeting,task::active))
                        throw new PhoneSettingsTasks.Problem("请先返回电视桌面首屏",false);
                    task.stage("电视已接受预览",100);
                    return new JSONObject();
                });
                return new PhoneSettingsState.Result(read("holiday"),tasks.receipt(job));
            }
            if(!active.valid())throw new PhoneSettingsServer.Ended();
            HolidaySettings.Snapshot updated=store.change(snapshot.revision,field,value,java.time.LocalDateTime.now());
            changed.run();
            return new PhoneSettingsState.Result(holidayState(updated));
        }catch(IllegalArgumentException e){throw new PhoneSettingsServer.Rejected(e.getMessage());}
        catch(JSONException e){throw new IOException(e);}
    }
    @Override public boolean requiresRevision(String domain,String field){
        // Download progress can advance between a phone poll and a click. Keep removal revision-checked.
        if("components".equals(domain)&&("auto".equals(field)||"startAll".equals(field)||
                "mediaStart".equals(field)||"mediaCancel".equals(field)||"later".equals(field)))return false;
        if("saverLibrary".equals(domain)&&("cancel".equals(field)||"browse".equals(field)))return false;
        // Advancing the wallpaper changes the domain revision, but not the interval being edited.
        return !("wallpaper".equals(domain)&&"rotationSeconds".equals(field)||"cache".equals(domain)&&"clear".equals(field));
    }
    public PhoneSettingsState.Result write(String domain,String field,Object value,String expected,PhoneSettingsServer.Active active)throws IOException {
        if(!active.valid())throw new PhoneSettingsServer.Ended();
        requireRestoreIdle();
        if(domain.equals("saverLibrary")){
            if(!(value instanceof String))throw new PhoneSettingsServer.BadInput();
            try{SaverLibrary.get(context).action(field,(String)value);}
            catch(IOException problem){throw new PhoneSettingsServer.Rejected(problem.getMessage());}
            return new PhoneSettingsState.Result(read(domain));
        }
        if(domain.equals("holiday"))return writeHoliday(field,value,active);
        if(domain.equals("movieWall")){
            if(!(value instanceof String))throw new PhoneSettingsServer.BadInput();
            FeiniuMovieWall wall=FeiniuMovieWall.get(context);
            boolean started;
            switch(field){
                case "sync":started=wall.sync((String)value,null);break;
                case "syncLibrary":started=wall.syncFeiniu((String)value,null);break;
                case "syncSmb":
                    if(!"smb".equals(value))throw new PhoneSettingsServer.BadInput();
                    started=wall.syncSavedSmb(null);
                    break;
                default:throw new PhoneSettingsServer.BadInput();
            }
            if(!started)throw new PhoneSettingsServer.Rejected("请检查海报来源，或等待当前同步完成");
            return new PhoneSettingsState.Result(read(domain));
        }
        if(domain.equals("bootAds")){
            JSONObject receipt=general.bootAds(field,value,active);
            return new PhoneSettingsState.Result(read(domain),receipt);
        }
        if(domain.equals("desktopSwitch"))return new PhoneSettingsState.Result(read(domain),general.desktopSwitch(field,value,active));
        if(domain.equals("components")){
            home.quiet.components.MediaPacks mediaPacks=home.quiet.components.MediaPacks.get(context);
            boolean all="startAll".equals(field)&&"media".equals(value);
            if(all||value instanceof String && mediaPacks.supported((String)value)){
                try{
                    if(all)mediaPacks.startAll();
                    else mediaPacks.action((String)value,"mediaStart".equals(field)?"start":"mediaCancel".equals(field)?"cancel":field);
                }
                catch(IOException e){throw new PhoneSettingsServer.Rejected(e.getMessage());}
                return new PhoneSettingsState.Result(read("components"));
            }
            if(!(value instanceof String)||!home.quiet.components.ComponentRepository.isWeather((String)value))throw new PhoneSettingsServer.Rejected("不支持的天气组件");
            String id=(String)value;
            home.quiet.components.ComponentRepository repository=home.quiet.components.ComponentRepository.get(context);
            if(field.equals("start"))repository.start(id);
            else if(field.equals("downloadAndUse")&&"weather-static".equals(id))WeatherComponentActions.downloadAndUse(context);
            else if(field.equals("uninstall"))WeatherComponentActions.uninstall(context,id);
            else if(field.equals("cancel"))WeatherComponentActions.cancel(context,id);
            else throw new PhoneSettingsServer.BadInput();
            return new PhoneSettingsState.Result(read("components"));
        }
        Toggle toggle=DesktopSettingsSchema.toggle(field);
        if(!(value instanceof Boolean)&&(toggle!=null||OTHER_SWITCHES.contains(field)))throw new IllegalArgumentException();
        if("catalog".equals(domain)&&"renameMedia".equals(field)){
            if(!(value instanceof JSONObject))throw new PhoneSettingsServer.BadInput();JSONObject request=(JSONObject)value;
            if(request.length()!=3||!(request.opt("id") instanceof String)||!(request.opt("originalName") instanceof String))throw new PhoneSettingsServer.BadInput();
            String id=(String)request.opt("id"),name=PhoneSettingsMediaName.read(request.opt("name"));
            if(!WallpaperCatalog.userId(id))throw new PhoneSettingsServer.BadInput();
            boolean renamed=WallpaperStore.get(context).rename(id,(String)request.opt("originalName"),name,active);if(renamed)mediaNamesChanged.run();
            try{return new PhoneSettingsState.Result(read(domain),new JSONObject().put("mediaId",id).put("name",name).put("renamed",true));}catch(JSONException error){throw new IOException(error);}
        }
        if("icons".equals(domain)){if(!(value instanceof JSONObject))throw new PhoneSettingsServer.BadInput();return new PhoneSettingsState.Result(read(domain),icons.command(field,(JSONObject)value,active));}
        if("files".equals(domain)&&"wallpaper".equals(field)&&value instanceof String)return new PhoneSettingsState.Result(read(domain),media.fromFile((String)value,active));
        if("files".equals(domain)){JSONObject operation=files.command(field,value,active);return new PhoneSettingsState.Result(read(domain),operation);}
        if("power".equals(domain)){
            JSONObject operation=PhonePowerReceiver.command(context,field,value,active);
            if(PhonePowerReceiver.timerField(field))changed.run();
            return new PhoneSettingsState.Result(read(domain),operation);
        }
        if("appFolders".equals(domain)){
            String id="",argument;
            if("enable".equals(field)&&value instanceof Boolean)argument=value.toString();
            else if(value instanceof JSONObject&&Arrays.asList("create","createMove","rename","move","remove","earlier","later","pin","unpin","delete").contains(field)){
                JSONObject input=(JSONObject)value;
                id=input.optString("id","");
                argument=input.optString("value","");
            }else throw new PhoneSettingsServer.BadInput();
            if(!active.valid())throw new PhoneSettingsServer.Ended();
            try{new AppFolderStore(context).change(field,id,argument);}
            catch(AppFolderStore.Rejected rejected){throw new PhoneSettingsServer.Rejected(rejected.getMessage());}
            changed.run();
            return new PhoneSettingsState.Result(read(domain));
        }
        if("backup".equals(domain)){JSONObject operation=backups.command(field,value,active);return new PhoneSettingsState.Result(read(domain),operation);}
        if("update".equals(domain)){JSONObject operation=updates.command(field,value,active);return new PhoneSettingsState.Result(read(domain),operation);}
        if("diagnostics".equals(domain)){
            if("recording".equals(field)&&value instanceof Boolean){
                if(!active.valid())throw new PhoneSettingsServer.Ended();
                DiagnosticLog.setRecording(context,(Boolean)value);
                changed.run();
                return new PhoneSettingsState.Result(read(domain));
            }
            if(Boolean.TRUE.equals(value)&&("export".equals(field)||"exportInputs".equals(field)))
                return new PhoneSettingsState.Result(read(domain),help.export(field,active));
            throw new PhoneSettingsServer.BadInput();
        }
        if("systemSettings".equals(domain)){JSONObject operation=general.systemSettings(field,value,active);return new PhoneSettingsState.Result(read(domain),operation);}
        if(Arrays.asList("weather","boot","guard","management","inputs","cache").contains(domain)){JSONObject operation=general.write(domain,field,value,active);return new PhoneSettingsState.Result(read(domain),operation);}
        if("child".equals(domain)||"quiz".equals(domain)){children.write(domain,field,value,active);return new PhoneSettingsState.Result(read(domain));}
        if("apps".equals(domain)){if("renameApp".equals(field)&&value instanceof JSONObject){JSONObject operation=applications.rename((JSONObject)value,active);return new PhoneSettingsState.Result(read(domain),operation);}if("refresh".equals(field)&&Boolean.TRUE.equals(value))return new PhoneSettingsState.Result(read(domain),applications.refresh(active));if(value instanceof JSONObject)return new PhoneSettingsState.Result(read(domain),applications.perform(field,(JSONObject)value,active));throw new IllegalArgumentException();}
        if("audio".equals(domain)&&"volume".equals(field)){actions.volume(value,active);changed.run();return new PhoneSettingsState.Result(read(domain));}
        if("quick".equals(domain)&&"run".equals(field)&&value instanceof String)return new PhoneSettingsState.Result(read(domain),actions.run((String)value,active));
        if("uploads".equals(domain)&&"begin".equals(field)&&value instanceof JSONObject)return new PhoneSettingsState.Result(read(domain),media.begin((JSONObject)value,active));
        if("uploads".equals(domain)&&"cancel".equals(field)&&value instanceof String){PhoneSettingsTasks.Job job=tasks.find((String)value);if(job==null||!job.key.startsWith(scope+"/"))throw new IllegalArgumentException();tasks.cancel(job.id);return new PhoneSettingsState.Result(read(domain));}
        if("builtinMediaVisible".equals(field)&&("wallpaper".equals(domain)||"screensaver".equals(domain))){
            if(!Boolean.FALSE.equals(value))throw new PhoneSettingsServer.BadInput();
            if(!active.valid())throw new PhoneSettingsServer.Ended();
            WallpaperStore.get(context).removeBuiltin("screensaver".equals(domain));
            changed.run();return new PhoneSettingsState.Result(read(domain));
        }
        if("screensaver".equals(domain))return writeSaver(field,value,expected,active);
        if(toggle!=null&&toggle.domain().equals(domain)){
            if(toggle==Toggle.MAGNIFY)desktop.saveAppearance(toggle.key,value);
            else desktop.savePhoneValue(toggle.key,value);
        }
        else if("feedback".equals(domain)){
            if("keySoundChoice".equals(field)&&value instanceof String)desktop.keySoundChoice((String)value);
            else if("keySounds".equals(field)&&value instanceof Boolean)desktop.keySoundChoice((Boolean)value?desktop.keySoundTheme().id:"off");
            else if("keySoundTheme".equals(field)&&KeySoundTheme.valid(value)){
                if(desktop.keySounds())desktop.keySoundChoice((String)value);
                else desktop.keySoundTheme((String)value);
            }else throw new IllegalArgumentException();
        }
        else if("greeting".equals(domain)&&"greeting".equals(field))desktop.savePhoneValue("greeting-text",greeting(value));
        else if("wallpaper".equals(domain))return writeWallpaper(field,value,active);
        else if("appearance".equals(domain)){
            switch(field){
                case "homeBlur":case "homeBrightness":case "homeFade":case "secondBlur":case "secondBrightness":case "secondFade":
                    Range effect=field.endsWith("Blur")?Range.BLUR:field.endsWith("Fade")?Range.FADE:Range.BRIGHTNESS;
                    desktop.saveAdjustment(field.startsWith("second"),effect,integer(value,effect.min,effect.max),null);
                    break;
                case "homeBlurMode":if(!(value instanceof String)||"progressive".equals(value)&&!WallpaperGpuSupport.available(context))throw new IllegalArgumentException();desktop.homeBlurMode((String)value);break;
                case "layout":desktop.savePhoneValue("home-layout",value);break;
                case "timeDisplay":desktop.saveAppearance(Option.TIME.key,value);break;
                case "dateDisplay":desktop.saveAppearance(Option.DATE.key,value);break;
                case "iconShape":desktop.saveAppearance("icon-shape",value);break;
                case "appFocusStyle":desktop.saveAppearance(DesktopSettingsStore.APP_FOCUS_STYLE,value);break;
                case "secondColumns":desktop.saveAppearance(Range.COLUMNS.key,integer(value,Range.COLUMNS.min,Range.COLUMNS.max));break;
                case "homeInfo":if(!(value instanceof String))throw new IllegalArgumentException();desktop.saveHomeInfo((String)value);break;
                case "showForecast":desktop.savePhoneValue(DesktopSettingsStore.FORECAST,value);break;
                case "forecastDays":desktop.savePhoneValue(DesktopSettingsStore.FORECAST_DAYS,value);break;
                case "showHomeQuote":desktop.savePhoneValue(DailyQuote.HOME,value);break;
                case "showScreensaverQuote":desktop.savePhoneValue(DailyQuote.SAVER,value);break;
                case "showMovieInfo":desktop.savePhoneValue(DesktopSettingsStore.MOVIE_INFO,value);break;
                case "appNames":desktop.saveAppearance(Option.TITLES.key,value);break;
                default:throw new IllegalArgumentException();
            }
        }else if("greeting".equals(domain)&&"showGreeting".equals(field))desktop.savePhoneValue("greeting-enabled",value);
        else if("greeting".equals(domain)&&"showAvatar".equals(field)){if(Boolean.TRUE.equals(value)&&new GreetingAvatarStore(context).existing(desktop.avatarFile())==null)throw new IllegalArgumentException();desktop.savePhoneValue("greeting-avatar-enabled",value);}
        else if("dock".equals(domain))writeDock(field,value,active);
        else if("buttons".equals(domain)&&"quickControlVisibility".equals(field))desktop.saveAppearance("quick-control-visibility",value);
        else if("buttons".equals(domain)&&"homeButtons".equals(field)){HomeButtonStore store=new HomeButtonStore(context);store.save(store.read().revision,shortcutIds(value,HomeButtonStore.EDITABLE,3));}
        else if("quick".equals(domain)){
            QuickControlStore store=quick();QuickControlStore.Snapshot before=store.read();List<String> next=new ArrayList<>(before.ids);
            if("quickControls".equals(field))next=shortcutIds(value,QuickControlStore.PANEL_ITEMS,QuickControlStore.PANEL_ITEMS.size());
            else if("reset".equals(field)&&Boolean.TRUE.equals(value))next=new ArrayList<>(QuickControlStore.DEFAULT);
            else if("add".equals(field)&&value instanceof String){String id=(String)value;if(!ShortcutFolder.validSelection(Collections.singletonList(id),QuickControlStore.PANEL_ITEMS,1)||ShortcutFolder.alreadyAdded(next,id,""))throw new IllegalArgumentException();next.add(id);}
            else if("remove".equals(field)&&value instanceof String){if(QuickControlStore.SETTINGS.equals(value))throw new PhoneSettingsServer.Rejected("桌面设置必须保留，可调整位置");if(!next.remove(value))throw new IllegalArgumentException();}
            else throw new IllegalArgumentException();
            try{QuickControlStore.validateLimit(before.ids,next);ShortcutFolder.checkBinding(context,before.ids,next);}catch(IOException invalid){throw new PhoneSettingsServer.Rejected(invalid.getMessage());}store.save(before.revision,next);
        }else throw new IllegalArgumentException();
        changed.run();return new PhoneSettingsState.Result(read(domain));
    }
    private JSONObject dailyQuote()throws JSONException{
        DailyQuote.Entry quote=DailyQuote.get(context).current(DailyQuote.date(System.currentTimeMillis()));
        return quote==null?new JSONObject():quote.json();
    }
    private PhoneSettingsState.Result writeWallpaper(String field,Object value,PhoneSettingsServer.Active active)throws IOException{
        WallpaperStore store=WallpaperStore.get(context);WallpaperCatalog catalog=store.snapshot();
        switch(field){
            case "wallRotateAll":
                if(!"image".equals(value)&&!"video".equals(value))throw new PhoneSettingsServer.BadInput();
                store.rotateAll("video".equals(value));break;
            case "wallRotationIds":{
                List<String> chosen=ids(value,null,catalog.custom.size()+1);
                if(!active.valid())throw new PhoneSettingsServer.Ended();
                store.selectedRotation(chosen,false);break;
            }
            case "wallpaper":{
                if(!(value instanceof String)||catalog.find((String)value)==null||catalog.builtinHidden((String)value,false))throw new IllegalArgumentException();
                if(WallpaperCatalog.DAILY.equals(value))return new PhoneSettingsState.Result(read("wallpaper"),media.daily(true,active));store.select((String)value);break;
            }
            case "wallMode":{
                if(!(value instanceof String)||!Arrays.asList("fixed","rotation","daily","weather").contains(value))throw new IllegalArgumentException();String mode=(String)value;
                if(mode.equals("daily"))return new PhoneSettingsState.Result(read("wallpaper"),media.daily(true,active));
                if(mode.equals("weather")&&!WeatherWallpaperMode.ready(context))throw new PhoneSettingsServer.Rejected(WeatherWallpaperMode.downloadHint(context));
                String id=mode.equals("fixed")?catalog.fixedCandidate(catalog.current):catalog.current;
                if(mode.equals("rotation")&&WallpaperCatalog.DAILY.equals(id))id=catalog.dailyFallback();
                if(mode.equals("rotation")&&catalog.count(catalog.dynamic())<2)throw new PhoneSettingsServer.Rejected("同类素材至少需要两张图片或两个视频才能轮换");
                store.background(mode,id,catalog.rotationSeconds,catalog.weatherDayNight);break;
            }
            case "rotation":store.rotationInterval(integer(value,1,WallpaperRotation.MAX_SECONDS/60)*60);break;
            case "rotationSeconds":{
                if(!(value instanceof JSONObject))throw new PhoneSettingsServer.BadInput();
                JSONObject interval=(JSONObject)value;
                int seconds=integer(interval.opt("seconds"),WallpaperRotation.MIN_SECONDS,WallpaperRotation.MAX_SECONDS);
                int expected=integer(interval.opt("expectedSeconds"),WallpaperRotation.MIN_SECONDS,WallpaperRotation.MAX_SECONDS);
                Object video=interval.opt("video");if(!(video instanceof Boolean))throw new PhoneSettingsServer.BadInput();
                boolean videoInterval=!catalog.imageInterval();
                if(!catalog.rotating||catalog.rotationSeconds!=expected||videoInterval!=(Boolean)video)throw new PhoneSettingsServer.Conflict();
                store.rotationInterval(seconds);break;
            }
            case "weatherComponent":
                if(!(value instanceof String)||!home.quiet.components.ComponentRepository.isWeather((String)value))throw new PhoneSettingsServer.BadInput();
                if(!active.valid())throw new PhoneSettingsServer.Ended();
                try{store.applyWeatherComponent((String)value);}
                catch(IOException error){throw new PhoneSettingsServer.Rejected(error.getMessage());}
                break;
            case "weatherQuality":
                if(!catalog.weather||!"weather".equals(WeatherWallpaperMode.selected(context))||!(value instanceof String))throw new IllegalArgumentException();
                store.weatherQuality((String)value);break;
            case "dayNight":if(!catalog.weather||!WeatherWallpaperMode.ready(context))throw new IllegalArgumentException();store.background("weather",catalog.current,catalog.rotationSeconds,(Boolean)value);break;
            case "wallSound":if(!catalog.dynamic()||(catalog.rotating||catalog.weather)&&Boolean.TRUE.equals(value))throw new PhoneSettingsServer.Rejected("当前背景方式保持静音");store.sound((Boolean)value);break;
            case "wallVolume":
                if(!catalog.dynamic())throw new PhoneSettingsServer.Rejected("选择动态壁纸后可调节音量");
                store.volume(integer(value,0,100));break;
            case "dailySource":if(!(value instanceof String))throw new PhoneSettingsServer.BadInput();return new PhoneSettingsState.Result(read("wallpaper"),media.dailySource((String)value,active));
            case "dailyRefresh":return new PhoneSettingsState.Result(read("wallpaper"),media.daily(false,active));
            case "removeMedia":if(!(value instanceof String)||catalog.find((String)value)==null||!catalog.find((String)value).custom())throw new IllegalArgumentException();store.remove((String)value);break;
            default:throw new IllegalArgumentException();
        }
        changed.run();return new PhoneSettingsState.Result(read("wallpaper"));
    }
    private static final String IDLE_HALF_MINUTE="30s";
    private static Object saverIdleValue(int seconds){
        return seconds==ScreensaverSettings.HALF_MINUTE?IDLE_HALF_MINUTE:seconds/60;
    }
    private PhoneSettingsState.Result writeSaver(String field,Object value,String expected,PhoneSettingsServer.Active active)throws IOException{
        WallpaperCatalog catalog=WallpaperStore.get(context).snapshot();
        ScreensaverStore store=ScreensaverStore.get(context);
        synchronized(store){
            ScreensaverSettings current=store.snapshot(catalog);
            try{
                if(!PhoneSettingsState.revision(saverValues(current,catalog)).equals(expected))throw new PhoneSettingsServer.Conflict();
                ScreensaverSettings next;
                switch(field){
                    case "idle":next=current.waitSeconds(IDLE_HALF_MINUTE.equals(value)?ScreensaverSettings.HALF_MINUTE:integer(value,0,30)*60);break;
                    case "saverDoubleOk":next=current.doubleOk((Boolean)value);break;
                    case "saverContent":if(!(value instanceof String))throw new IllegalArgumentException();next=current.content((String)value);break;
                    case "saverGreetingTitle":case "saverGreetingMessage":
                        if(!current.greetingMode()||!(value instanceof String))throw new PhoneSettingsServer.BadInput();
                        next=current.greeting(current.greeting.edit(field,(String)value));break;
                    case "saverClock":next=current.time((Boolean)value);break;
                    case "saverFlipSeconds":next=current.flipSeconds((Boolean)value);break;
                    case "saverFlipSound":next=current.flipSound((Boolean)value);break;
                    case "saverAnalogClock":next=current.clock(current.clock.analog((Boolean)value));break;
                    case "saverCalendar":next=current.clock(current.clock.calendar((Boolean)value));break;
                    case "saverLunarDate":next=current.clock(current.clock.lunar((Boolean)value));break;
                    case "saverSeconds":next=current.clock(current.clock.seconds((Boolean)value));break;
                    case "saverAnalogStyle":next=current.clock(current.clock.style(value instanceof String?(String)value:null));break;
                    case "saverDigitalLayout":next=current.clock(current.clock.layout(value instanceof String?(String)value:null));break;
                    case "saverWeather":next=current.weather((Boolean)value);break;
                    case "saverSound":
                        if(!current.hasVideo(catalog))throw new PhoneSettingsServer.Rejected("选择视频屏保后可开启");
                        next=current.sound((Boolean)value);break;
                    case "saverVolume":
                        if(!current.hasVideo(catalog))throw new PhoneSettingsServer.Rejected("选择视频屏保后可调节音量");
                        next=current.volume(integer(value,0,100));break;
                    case "saverTimePlacement":case "saverWeatherPlacement":
                        if(!(value instanceof String)||current.greetingMode())throw new IllegalArgumentException();
                        boolean clock="saverTimePlacement".equals(field);
                        if(clock&&current.clockOnly())throw new IllegalArgumentException();
                        next=current.placement(clock,(String)value);break;
                    case "saverClockPosition":if(!(value instanceof String))throw new IllegalArgumentException();next=current.timePosition((String)value);break;
                    case "saverWeatherPosition":if(!(value instanceof String))throw new IllegalArgumentException();next=current.weatherPosition((String)value);break;
                    case "saverRotationIds":{
                        List<String> chosen=ids(value,null,catalog.custom.size()+1);
                        if(!active.valid())throw new PhoneSettingsServer.Ended();
                        WallpaperStore.get(context).selectedRotation(chosen,true);
                        changed.run();
                        return new PhoneSettingsState.Result(saverValues(store.current(),catalog));
                    }
                    case "saverImageSeconds":
                        if(!current.rotating()||!current.selection.has(catalog,false))throw new PhoneSettingsServer.Conflict();
                        next=current.interval(integer(value,WallpaperRotation.MIN_SECONDS,WallpaperRotation.MAX_SECONDS));break;
                    case "saverMedia":
                        if(!(value instanceof String)||WallpaperCatalog.DEFAULT.equals(value)||catalog.builtinHidden((String)value,true)
                            ||!ScreensaverSettings.NO_MEDIA.equals(value)&&catalog.find((String)value)==null)throw new IllegalArgumentException();
                        next=current.media((String)value);break;
                    default:throw new IllegalArgumentException();
                }
                if(!active.valid())throw new PhoneSettingsServer.Ended();store.save(next);changed.run();return new PhoneSettingsState.Result(saverValues(next,catalog));
            }catch(JSONException e){throw new IOException(e);}
        }
    }
    private void writeDock(String field,Object value,PhoneSettingsServer.Active active)throws IOException{
        switch(field){
            case "dockScale":{
                int requested=integer(value,Range.SCALE.min,Range.SCALE.max);
                List<String> pinned=new DockStore(context).load();
                int count=Math.min(desktop.appearance("dock-limit"),HomeAppCatalog.pinnedIds(new HomeAppCatalog(context).desktop(pinned),pinned).size());
                int maximum=DockLayout.maximumScale(count,desktop.iconShape(),desktop.appTitlePosition());
                if(!active.valid())throw new PhoneSettingsServer.Ended();
                desktop.saveAppearance("dock-scale",Math.min(requested,Math.max(Range.SCALE.min,maximum)));return;
            }
            case "dockMagnification":desktop.saveAppearance("dock-magnification",integer(value,Range.MAGNIFICATION.min,Range.MAGNIFICATION.max));return;
            case "dockLimit":desktop.saveAppearance(Range.DOCK_LIMIT.key,integer(value,Range.DOCK_LIMIT.min,Range.DOCK_LIMIT.max));return;
            case "glassStyle":desktop.saveAppearance(GlassStyle.KEY,value);return;case "globalGlass":case "dockGlass":desktop.saveLegacyGlass((Boolean)value);return;
            case "dockApps":{
                DockStore store=new DockStore(context);List<String> existing=store.load();List<HomeAppCatalog.Entry> available=new HomeAppCatalog(context).desktop(existing);List<String> allowed=new ArrayList<>(existing);for(HomeAppCatalog.Entry app:available)if(!allowed.contains(app.id))allowed.add(app.id);
                List<String> next=ids(value,allowed,DockStore.CAPACITY);if(next.size()>store.capacity()&&!new HashSet<>(existing).containsAll(next))throw new IllegalArgumentException();if(!active.valid())throw new PhoneSettingsServer.Ended();if(!store.saveOrder(next))throw new IOException("Dock 顺序保存未确认");return;
            }
            case "gridOrder":{
                if(desktop.recentApps())throw new PhoneSettingsServer.Rejected("请先将第二屏的排列顺序改为手动");
                List<String> available=HomeAppCatalog.gridIds(new HomeAppCatalog(context).desktop(new DockStore(context).load()));List<String> next=ids(value,available,available.size());if(next.size()!=available.size())throw new PhoneSettingsServer.Conflict();if(!active.valid())throw new PhoneSettingsServer.Ended();if(!new HomeOrderStore(context).save(next,available,false))throw new IOException("应用顺序保存未确认");return;
            }
            default:throw new IllegalArgumentException();
        }
    }
    static List<String> ids(Object value,List<String> allowed,int maximum){
        if(!(value instanceof JSONArray))throw new IllegalArgumentException();
        JSONArray array=(JSONArray)value;
        if(array.length()>maximum)throw new IllegalArgumentException();
        List<String> out=new ArrayList<>(array.length());
        Set<String> ids=allowed==null?new HashSet<>():new HashSet<>(allowed);
        for(int i=0;i<array.length();i++){
            Object item=array.opt(i);
            if(!(item instanceof String))throw new IllegalArgumentException();
            String id=(String)item;
            // Consuming a permitted id rejects both duplicates and unknown entries.
            if(!(allowed==null?ids.add(id):ids.remove(id)))throw new IllegalArgumentException();
            out.add(id);
        }
        return out;
    }
    private static List<String> shortcutIds(Object value,List<String> allowed,int maximum){
        List<String> result=ids(value,null,maximum);
        if(!ShortcutFolder.validSelection(result,allowed,maximum))throw new IllegalArgumentException();
        return result;
    }
    static int integer(Object value,int min,int max){if(!(value instanceof Number))throw new IllegalArgumentException();double n=((Number)value).doubleValue();int result=((Number)value).intValue();if(n!=result||result<min||result>max)throw new IllegalArgumentException();return result;}
    static String greeting(Object value){
        if(!(value instanceof String))throw new IllegalArgumentException();String text=((String)value).replace('\r',' ').replace('\n',' ').replace('\t',' ').trim();if(text.length()>GreetingInputServer.MAX_TEXT)throw new IllegalArgumentException();
        for(int i=0;i<text.length();i++){char c=text.charAt(i);if(c<32||c==127)throw new IllegalArgumentException();if(Character.isHighSurrogate(c)){if(++i>=text.length()||!Character.isLowSurrogate(text.charAt(i)))throw new IllegalArgumentException();}else if(Character.isLowSurrogate(c))throw new IllegalArgumentException();}return text;
    }

    private JSONObject componentSnapshot()throws org.json.JSONException{
        JSONObject result=home.quiet.components.ComponentRepository.get(context).snapshot();
        result.put("mediaPacks",home.quiet.components.MediaPacks.get(context).snapshot());
        result.getJSONObject("weather-static")
            .put("preferred","weather-static".equals(WeatherWallpaperMode.downloadId(context)))
            .put("applyWhenReady",WeatherComponentActions.pending());
        return result;
    }
}
