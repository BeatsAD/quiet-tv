package home.quiet.tv;

import android.content.*;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Shared weather, startup, HOME and input engines. System scene results remain user evidence. */
final class PhoneSettingsGeneral {
    private final Context context;private final PhoneSettingsTasks tasks;private final String scope;private final Runnable changed;private final Handler main=new Handler(Looper.getMainLooper());private final PhoneSettingsActions actions;
    private final SystemSettingsTrial systemSettingsTrial,networkSettingsTrial;
    PhoneSettingsGeneral(Context context,PhoneSettingsTasks tasks,String scope,Runnable changed){this.context=context;this.tasks=tasks;this.scope=scope;this.changed=changed;actions=new PhoneSettingsActions(context);systemSettingsTrial=new SystemSettingsTrial(context);networkSettingsTrial=new SystemSettingsTrial(context,android.provider.Settings.ACTION_WIFI_SETTINGS);}
    JSONObject weather()throws JSONException{
        WeatherStore store=new WeatherStore(context);WeatherData data=store.cached(true);return new JSONObject().put("weatherEnabled",store.enabled()).put("autoLocation",store.automatic()).put("provider",store.provider()).put("meteoFallback",store.meteoFallback()).put("city",store.city()).put("cityCode",store.adcode()).put("locationKey",store.key(true));
    }
    JSONObject weatherInfo(DesktopSettingsStore desktop)throws JSONException{
        WeatherData data=new WeatherStore(context).cachedForDesktop();long now=System.currentTimeMillis();boolean usable=data!=null&&data.usable(now);
        JSONObject value=new JSONObject().put("weatherText",data==null?"":Math.round(data.temperature)+"°  "+data.description+"  "+data.city).put("weatherFetchedAt",data==null?0:data.fetchedAt).put("weatherSource",data==null?"":WeatherClient.providerName(data.provider)).put("locatedCity",data==null?"":data.city).put("weatherPreviewAvailable",usable);
        value.put("weatherAttribution",data==null?"":data.attribution(true));
        value.put("weatherAttributionUrl",data==null?"":data.desktopAttributionUrl());
        WeatherStore store=new WeatherStore(context);String provider=data==null?store.provider():data.provider;
        if(desktop.showForecast(WallpaperStore.get(context).weatherEnabled())){
            WeatherForecast pair=store.forecast(data,now);
            if(pair!=null)value.put("forecast",pair.json());
        }
        WeatherIllumination illumination=WeatherIllumination.at(now,data==null?Double.NaN:data.latitude,data==null?Double.NaN:data.longitude,WallpaperStore.get(context).snapshot().weatherDayNight);
        android.net.ConnectivityManager network=(android.net.ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);android.net.NetworkInfo connection=network==null?null:network.getActiveNetworkInfo();
        value.put("weatherSceneLabel",WeatherWallpaperScene.name((data==null?"cloudy":WeatherWallpaperScene.key(data)),true))
            .put("weatherPeriod",WallpaperStore.get(context).snapshot().weatherDayNight?illumination.period(true):"白天效果")
            .put("weatherBackgroundState",!usable?"暂用静态背景，天气可用后自动恢复":connection==null||!connection.isConnected()?"天气更新暂停，沿用上次天气":"跟随当前城市天气")
            .put("weatherObservedAt",data==null?0:data.observedAt).put("weatherWebsite",WeatherClient.website(provider)).put("weatherTerms",WeatherClient.terms(provider)).put("weatherUsesMeteo",data!=null&&"openmeteo".equals(data.provider));
        if(usable){WeatherIllumination light=illumination;value.put("weatherScene",WeatherWallpaperScene.key(data)).put("weatherNight",Math.round(light.night*100)/100d).put("weatherWarm",Math.round(light.warm*100)/100d);double wind=data.atmosphere.windSpeed;if(!Double.isNaN(wind))value.put("weatherWind",wind);}
        return value;
    }
    JSONObject places(String query)throws IOException{if(query==null||query.length()>60)throw new PhoneSettingsServer.BadInput();try{return new JSONObject().put("places",WeatherRegions.load(context).items(WeatherRegions.load(context).search(query,50)));}catch(JSONException e){throw new IOException(e);}}
    JSONObject startup()throws JSONException{BootAppStore boot=new BootAppStore(context);return new JSONObject().put("boot",boot.hdmiBoot()?BootAppStore.HDMI:boot.target()).put("bootLabel",boot.label()).put("bootWakeEnabled",boot.wakeEnabled()).put("watchTarget",boot.watchTarget()).put("watchLabel",boot.watchLabel()).put("watchTested",boot.tested());}
    JSONObject guard()throws JSONException{return DesktopTakeoverStatus.read(context).snapshot();}
    JSONObject cache()throws JSONException{
        AppCacheCleaner.Snapshot snapshot=AppCacheCleaner.inspectCached(context);
        return new JSONObject().put("bytes",snapshot.bytes).put("files",snapshot.files).put("label",snapshot.label);
    }
    private SystemSettingsTrial entryTrial(String name)throws IOException{
        if("settings".equals(name))return systemSettingsTrial;
        if("network".equals(name))return networkSettingsTrial;
        throw new PhoneSettingsServer.BadInput();
    }
    private JSONObject entryState(SystemSettingsTrial trial)throws JSONException{
        JSONArray candidates=new JSONArray();
        for(SystemSettingsTrial.Candidate candidate:trial.candidates(true)){
            candidates.put(new JSONObject().put("id",candidate.id).put("label",candidate.label)
                .put("component",candidate.component).put("page",candidate.page.name()).put("preferred",candidate.preferred));
        }
        return new JSONObject().put("hasTried",trial.hasTried()).put("confirmation",trial.confirmation())
            .put("hasSaved",trial.hasSaved()).put("candidates",candidates);
    }
    JSONObject systemSettings()throws JSONException{
        return new JSONObject().put("hasTried",systemSettingsTrial.hasTried()).put("confirmation",systemSettingsTrial.confirmation())
            .put("settings",entryState(systemSettingsTrial)).put("network",entryState(networkSettingsTrial));
    }

    JSONObject systemSettings(String field,Object value,PhoneSettingsServer.Active active)throws IOException{
        if("remember".equals(field)&&value instanceof String)return actions.onMain(()->{
            if(!systemSettingsTrial.remember((String)value))throw new PhoneSettingsServer.Rejected("入口已变化或测试已过期，请重新打开设置");
            return new JSONObject().put("message","已记住当前电视的打开方式");
        },active);
        if("tryEntry".equals(field)&&value instanceof JSONObject){
            JSONObject req=(JSONObject)value;
            String entry=req.optString("entry"),mode=req.optString("mode");
            if(!("open".equals(mode)||"next".equals(mode)||"detect".equals(mode)))throw new PhoneSettingsServer.BadInput();
            SystemSettingsTrial trial=entryTrial(entry);
            return actions.onMain(()->{
                if(!trial.open("next".equals(mode)))throw new PhoneSettingsServer.Rejected(trial.hasTried()
                    ?"没有其他可用入口，可重新检测":"当前电视没有可用的"+("network".equals(entry)?"网络设置":"系统设置")+"入口");
                return new JSONObject().put("state","waitingTelevision").put("message","请在电视确认是否正常打开");
            },active);
        }
        if("openCandidate".equals(field)&&value instanceof JSONObject){
            JSONObject req=(JSONObject)value;
            String entry=req.optString("entry"),id=req.optString("id");
            if(id.isEmpty())throw new PhoneSettingsServer.BadInput();
            SystemSettingsTrial trial=entryTrial(entry);
            return actions.onMain(()->{
                if(!trial.openCandidate(id))throw new PhoneSettingsServer.Rejected("此入口暂不可用，请尝试其他入口");
                return new JSONObject().put("state","waitingTelevision").put("message","请在电视确认是否正常打开");
            },active);
        }
        if("confirmEntry".equals(field)&&value instanceof JSONObject){
            JSONObject req=(JSONObject)value;
            String entry=req.optString("entry"),confirmation=req.optString("confirmation");
            SystemSettingsTrial trial=entryTrial(entry);
            return actions.onMain(()->{
                if(!trial.remember(confirmation))throw new PhoneSettingsServer.Rejected("入口已变化或测试已过期，请重新打开设置");
                return new JSONObject().put("message","已记住当前电视的打开方式");
            },active);
        }
        if("resetEntry".equals(field)&&value instanceof String){
            SystemSettingsTrial trial=entryTrial((String)value);
            return actions.onMain(()->{trial.reset();return new JSONObject().put("message","已恢复默认入口顺序");},active);
        }
        if(!Boolean.TRUE.equals(value)||!("open".equals(field)||"next".equals(field)||"detect".equals(field)))throw new PhoneSettingsServer.BadInput();
        return actions.onMain(()->{
            if(!systemSettingsTrial.open("next".equals(field)))throw new PhoneSettingsServer.Rejected(systemSettingsTrial.hasTried()
                ?"没有其他可用入口，可重新检测":"当前电视没有可用的系统设置入口");
            return new JSONObject().put("state","waitingTelevision").put("message","请在电视确认系统设置是否正常打开");
        },active);
    }
    JSONObject management()throws JSONException{ManagementAdb management=ManagementAdb.get(context);return new JSONObject().put("connected",management.state()==AdbConnectionKeeper.State.CONNECTED).put("detail",management.description()).put("state",management.state().name()).put("label",management.label()).put("tone",management.tone()).put("debugging",management.debugging()).put("port",management.port()).put("paused",management.paused()).put("waitingAuthorization",management.waitingAuthorization()).put("authorizationSeconds",management.authorizationSeconds()).put("timedOut",management.timedOut()).put("developerSettingsAvailable",new SystemSettingsRouter(context).hasDirectDeveloperSettings());}
    JSONObject inputs()throws IOException{try{SourcePairing pairing=SourcePairing.get(context);JSONObject state=pairing.snapshot();return state.put("busy",pairing.blocksExternalInput()).put("owned",scope.equals(state.optString("owner"))).put("startupTarget",new BootAppStore(context).target());}catch(Exception e){throw new IOException("信号源状态无法读取",e);}}
    void closed(){SourcePairing pairing=SourcePairing.existing();if(pairing!=null&&scope.equals(pairing.owner()))pairing.cancel(scope,true);}
    JSONObject write(String domain,String field,Object value,PhoneSettingsServer.Active active)throws IOException{
        if(!active.valid())throw new PhoneSettingsServer.Ended();
        {
            if(domain.equals("weather")){
                if(field.equals("refresh")&&Boolean.TRUE.equals(value))return refreshWeather(active);
                new WeatherStore(context).savePhoneSetting(field,value);changed.run();return null;
            }
            if(domain.equals("cache")){
                if(!"clear".equals(field)||!Boolean.TRUE.equals(value))throw new PhoneSettingsServer.BadInput();
                AppCacheCleaner.Result result=AppCacheCleaner.clear(context);
                changed.run();
                try{
                    String message=result.freedBytes>0?"已释放 "+result.freedLabel+"，已上传壁纸和桌面设置均保留":"缓存已清理，已上传壁纸和桌面设置均保留";
                    return new JSONObject().put("freedBytes",result.freedBytes).put("remainingBytes",result.remainingBytes).put("label",result.remainingLabel).put("message",message);
                }catch(JSONException e){throw new IOException(e);}
            }
            if(domain.equals("boot")){
                BootAppStore store=new BootAppStore(context);
                if(field.equals("bootWakeEnabled")){
                    if(!(value instanceof Boolean))throw new IllegalArgumentException();
                    store.wakeEnabled((Boolean)value);changed.run();return null;
                }
                if(!field.equals("boot")||!(value instanceof String))throw new IllegalArgumentException();String target=(String)value;
                if(target.equals(BootAppStore.HDMI))store.hdmiBoot(true);else{String label="QuietTV 首页";if(!target.isEmpty()){android.content.pm.ResolveInfo app=new HomeAppCatalog(context).find(target);if(app==null||store.launchIntent(target)==null)throw new PhoneSettingsServer.Rejected("此应用已不可用");label=app.loadLabel(context.getPackageManager()).toString();}if(!active.valid())throw new PhoneSettingsServer.Ended();store.select(target,label);}changed.run();return null;
            }
            if(domain.equals("management")){
                if(!Boolean.TRUE.equals(value)||!Arrays.asList("connect","disconnect","check","developerSettings").contains(field))throw new IllegalArgumentException();
                return actions.onMain(()->{
                    if(field.equals("developerSettings")){
                        if(!new SystemSettingsRouter(context).openDirectDeveloperSettings())
                            throw new PhoneSettingsServer.Rejected("无法直接打开电视开发者选项，可能被系统限制");
                        changed.run();
                        return new JSONObject().put("message","已尝试在电视打开开发者选项，请在电视上查看并开启调试。").put("state","waitingTelevision");
                    }
                    ManagementAdb management=ManagementAdb.get(context);String message;
                    if(field.equals("connect")){management.requestAuthorization();message="正在连接当前电视，如出现系统调试授权弹窗，请在电视允许。";}
                    else if(field.equals("disconnect")){management.pause();message="已断开连接，自动重连已暂停。";}
                    else{management.check();message="已重新读取 ADB 状态。";}
                    changed.run();return new JSONObject().put("message",message);
                },active);
            }
            if(domain.equals("guard")&&(field.equals("pause")||field.equals("restore")))return legacyDesktop(field.equals("restore"),active);
            if(domain.equals("guard"))return actions.onMain(()->{
                String message;
                if(field.equals("system")){if(MaintenanceHelpActivity.homeSettingsIntent(context)==null)throw new PhoneSettingsServer.Rejected("此电视没有默认桌面选择入口，请沿电视说明通过电脑配置");if(!MaintenanceHelpActivity.openHomeSettings(context,"phone.home_settings"))throw new PhoneSettingsServer.Rejected("默认桌面选择入口不可用");message="已打开电视系统选择，请完成后检查实际 HOME 行为";}
                else if(("repair".equals(field)||"repairAccessibility".equals(field))&&Boolean.TRUE.equals(value))
                    message=DesktopSwitch.get(context).repairGuard(context,"repairAccessibility".equals(field));
                else if(("accessibility".equals(field)||"notification".equals(field))&&Boolean.TRUE.equals(value)){
                    JSONObject settings=DesktopSwitch.get(context).state().optJSONObject("settings");
                    JSONObject setup=settings==null?null:settings.optJSONObject("guardSetup");
                    if(setup==null||!setup.optBoolean(field+"Settings"))throw new PhoneSettingsServer.Rejected("当前权限入口不可用，请在电视核对桌面状态");
                    Intent intent=new DesktopGuardSetup(context).settings(field);
                    if(intent==null||!ExternalActivityLauncher.open(context,"phone.guard."+field,intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)))
                        throw new PhoneSettingsServer.Rejected("系统授权入口不可用，请通过电脑继续");
                    message=DesktopGuardSetup.permissionPrompt(context,field);
                }
                else if(field.equals("pause")||field.equals("restore"))message=MaintenanceHelpActivity.perform(context,field.equals("restore"));else throw new IllegalArgumentException();changed.run();return new JSONObject().put("message",message).put("state","waitingTelevision");
            },active);
            if(domain.equals("inputs")&&field.equals("autoEnter"))return inputAutoEnter(value,active);
            if(domain.equals("inputs"))return actions.onMain(()->{
                SourcePairing pairing=SourcePairing.get(context);JSONObject result=new JSONObject();
                if(field.equals("search")&&Boolean.TRUE.equals(value))result.put("searchId",pairing.search(scope));
                else if(field.equals("setDefault")&&value instanceof JSONObject){
                    JSONObject request=(JSONObject)value;
                    if(request.length()!=2)throw new IllegalArgumentException();
                    pairing.selectDefault(scope,request.getString("id"),request.getString("revision"));
                    return result.put("state","checking");
                }
                else if(field.equals("open")&&value instanceof String){
                    if(pairing.blocksExternalInput())throw new PhoneSettingsServer.Rejected("另一项信号源任务尚未结束，请先确认或停止");
                    SourceSearch.Candidate candidate=pairing.candidate((String)value);
                    if(candidate==null)throw new PhoneSettingsServer.Rejected("信号源列表已变化，请重新检测");
                    if(!HomeActivity.phoneAction(context,"input:"+candidate.id,active))throw new PhoneSettingsServer.Rejected("桌面尚未就绪，请先在电视打开 QuietTV 首页");
                    return new JSONObject().put("message","已请求切换到 "+candidate.label+"，请核对电视画面和声音").put("state","waitingTelevision");
                }
                else if(field.equals("cancel")&&Boolean.TRUE.equals(value)){if(!scope.equals(pairing.owner()))throw new PhoneSettingsServer.Rejected("当前信号源任务属于电视或其他连接");pairing.cancel(scope,true);}
                else if((field.equals("test")||field.equals("calibrate"))&&value instanceof JSONObject){JSONObject request=(JSONObject)value;if(request.length()!=3)throw new IllegalArgumentException();String id=request.getString("id"),expected=request.getString("revision"),label=request.getString("label");SourceSearch.Candidate candidate=pairing.candidate(id);if(candidate==null)throw new PhoneSettingsServer.Rejected("搜索入口已变化，请重新搜索");if(field.equals("calibrate")){HdmiTarget saved=HdmiTarget.decode(new BootAppStore(context).watchTarget()),target=candidate.target;if(saved==null||target==null||!saved.kind.equals(target.kind)||!saved.id.equals(target.id)||!saved.scope.equals(target.scope))throw new PhoneSettingsServer.Rejected("请选择当前保存的信号源，再测试并校正名称");}result.put("request",pairing.request(scope,id,candidate.scope,expected,label));}
                else if(field.equals("confirm")&&value instanceof JSONObject){JSONObject request=(JSONObject)value;if(request.length()!=3||!(request.opt("worked") instanceof Boolean)||!(request.opt("physical") instanceof Boolean))throw new IllegalArgumentException();pairing.confirm(scope,request.getString("request"),request.getBoolean("worked"),request.getBoolean("physical"),"user",request.getBoolean("worked")?"用户从手机确认实际端口、画面和声音":"用户从手机报告入口或画面异常");}
                else if(field.equals("observe")&&value instanceof Boolean)result.put("observation",pairing.observe(scope,(Boolean)value));
                else if((field.equals("restore")||field.equals("defaults"))&&value instanceof String)pairing.restore(scope,(String)value,field.equals("defaults"));
                else throw new IllegalArgumentException();return result.put("message","信号源请求已受理，请按实际电视画面核对");
            },active);
            throw new IllegalArgumentException();
        }
    }
    JSONObject bootAds(String field,Object value,PhoneSettingsServer.Active active)throws IOException{
        boolean refresh="check".equals(field),restore="restore".equals(field);
        if(!refresh&&!restore&&!"apply".equals(field))throw new PhoneSettingsServer.BadInput();
        if(!(value instanceof String)||!(refresh?((String)value).isEmpty():((String)value).matches("[0-9a-f]{64}")))
            throw new PhoneSettingsServer.BadInput();
        if(tasks.restoring())throw new PhoneSettingsServer.Rejected("桌面正在恢复，请稍后核对。");
        String title=refresh?"检查开机广告":restore?"恢复开机广告设置":"关闭开机广告";
        PhoneSettingsTasks.Job job=tasks.begin(scope+"/bootAds",title,field+":"+value,active,"bootAds",field);
        tasks.start(job,work->{
            work.check();
            work.cancellable=false;
            work.stage("正在核对广告设置",-1);
            BootAdSettings settings=BootAdSettings.get(context);
            ManagementAdb management=ManagementAdb.get(context);
            try{
                management.worker.submit(()->{
                    work.check();
                    if(refresh)settings.refresh();
                    else settings.change(restore,(String)value,work::active);
                    return null;
                }).get();
            }catch(ExecutionException failure){
                Throwable cause=failure.getCause();
                if(cause instanceof IOException)throw (IOException)cause;
                throw new PhoneSettingsTasks.Problem("操作未完成，请重新检测实际设置。",false);
            }finally{changed.run();}
            String message=refresh?"已检查当前广告状态":restore?"已恢复此次修改前的开机广告设置。":"已应用。下次开机时，请确认广告是否消失。";
            if(refresh){
                BootAdSettings.State state=settings.state();
                if(state.needsAuthorization)throw new PhoneSettingsTasks.Problem("请先完成本机 ADB 授权，再重新检测。",false);
                if(!state.detail.isEmpty())throw new PhoneSettingsTasks.Problem(state.detail,false);
            }
            work.stage(message,100);
            return settings.snapshot();
        });
        return tasks.receipt(job);
    }
    JSONObject desktopSwitch(String field,Object value,PhoneSettingsServer.Active active)throws IOException{
        if(!(value instanceof JSONObject)||!Arrays.asList("switch","manage","verify").contains(field))throw new PhoneSettingsServer.BadInput();
        JSONObject request=(JSONObject)value;boolean verify=field.equals("verify");
        if(request.length()!=(verify?3:2)||!(request.opt("revision") instanceof String))throw new PhoneSettingsServer.BadInput();
        String action=verify?request.optString("scene"):request.optString("action"),revision=request.optString("revision");
        if(verify){if(!(request.opt("scene") instanceof String)||!(request.opt("result") instanceof String)||!Arrays.asList("home","reboot","coldBoot","wake").contains(action)||!Arrays.asList("通过","失败","待验证").contains(request.optString("result")))throw new PhoneSettingsServer.BadInput();}
        else if(!(request.opt("action") instanceof String)||!(field.equals("switch")?Arrays.asList("stock","quiet","quiet-disable").contains(action):(DesktopSwitchPlan.managementAction(action)||DesktopLock.action(action)||action.startsWith("setup-"))))throw new PhoneSettingsServer.BadInput();
        if(tasks.restoring())throw new PhoneSettingsServer.Rejected("桌面正在恢复，请稍后核对。");
        boolean systemSelection=field.equals("manage")&&DesktopFirstSetup.systemAction(action);
        String title=verify?"记录使用验证":systemSelection?"打开系统默认桌面设置":"桌面管理";
        PhoneSettingsTasks.Job job=systemSelection
                ?tasks.begin(scope+"/desktopSwitch",title,field+":"+request.toString(),active,"desktopSwitch","default-selection")
                :tasks.begin(scope+"/desktopSwitch",title,field+":"+request.toString(),active);
        tasks.start(job,work->{work.check();work.cancellable=false;work.stage(verify?"正在记录用户确认结果":"正在核对并处理电视桌面",-1);try{
            DesktopSwitch engine=DesktopSwitch.get(context);JSONObject result=verify?engine.verify(action,request.optString("result"),revision,work::active):field.equals("manage")?engine.manage(action,revision,work::active):engine.execute(action,revision,work::active);
            if(systemSelection)result.put("waitingTelevision",true);
            work.stage(verify?"已记录用户确认的实际结果":result.optString("message","请核对电视画面和 HOME 行为"),100);changed.run();return result;
        }catch(Exception failure){throw new PhoneSettingsTasks.Problem(DesktopSwitch.message(failure),true);}});return tasks.receipt(job);
    }
    private JSONObject legacyDesktop(boolean restore,PhoneSettingsServer.Active active)throws IOException {
        PhoneSettingsTasks.Job job=tasks.begin(scope+"/desktopSwitch",restore?"恢复原桌面":"暂停桌面接管",restore?"legacy-restore":"legacy-pause",active);
        tasks.start(job,work->{work.check();work.cancellable=false;try{String message=DesktopSwitch.get(context).legacy(restore,work::active);changed.run();return new JSONObject().put("message",message).put("state","waitingTelevision");}catch(Exception failure){throw new PhoneSettingsTasks.Problem(DesktopSwitch.message(failure),true);}});return tasks.receipt(job);
    }
    private JSONObject inputAutoEnter(Object value,PhoneSettingsServer.Active active)throws IOException{
        if(!(value instanceof JSONObject))throw new PhoneSettingsServer.BadInput();JSONObject request=(JSONObject)value;
        if(request.length()!=3||!(request.opt("enabled") instanceof Boolean)||!(request.opt("revision") instanceof String)||!(request.opt("startup") instanceof String))throw new PhoneSettingsServer.BadInput();
        boolean enabled=request.optBoolean("enabled");String expected=request.optString("revision");
        PhoneSettingsTasks.Job job=tasks.begin(scope+"/inputs/autoEnter","设置信号源开机自动进入",request.toString(),active);
        tasks.start(job,work->{
            work.check();work.stage("正在核对已保存的信号源",-1);if(SourcePairing.get(context).blocksExternalInput())throw new PhoneSettingsTasks.Problem("另一项信号源任务尚未结束，请先确认或停止",false);SourcePairingStore sources=new SourcePairingStore(context);BootAppStore boot=new BootAppStore(context);
            if(!expected.equals(sources.revision())||!request.optString("startup").equals(boot.target()))throw new PhoneSettingsTasks.Problem("信号源或开机设置已变化，请重新读取",false);
            HdmiTarget target=enabled?HdmiTarget.decode(boot.watchTarget()):null;SavedInputLaunch launch=target==null?null:target.prepare(context);
            JSONObject result=actions.onMain(()->{if(SourcePairing.get(context).blocksExternalInput())throw new PhoneSettingsTasks.Problem("另一项信号源任务尚未结束，请先确认或停止",false);synchronized(BootAppStore.class){
                if(!expected.equals(sources.revision())||!request.optString("startup").equals(boot.target()))throw new PhoneSettingsTasks.Problem("信号源或开机设置已变化，请重新读取",false);
                if(enabled&&(launch==null||!launch.current(context)||!boot.tested()))throw new PhoneSettingsTasks.Problem("请先测试当前信号源并确认画面和声音",false);
                work.check();boot.hdmiBoot(enabled);return new JSONObject().put("enabled",enabled);
            }},work::active);
            changed.run();work.stage(enabled?"已开启开机自动进入":"已关闭开机自动进入",100);return result;
        });return tasks.receipt(job);
    }
    private JSONObject refreshWeather(PhoneSettingsServer.Active active)throws IOException{
        if(!new WeatherStore(context).enabled())throw new PhoneSettingsServer.Rejected("请先开启天气");PhoneSettingsTasks.Job job=tasks.begin(scope+"/weather","更新电视天气","refresh",active);
        tasks.start(job,work->{CountDownLatch done=new CountDownLatch(1);boolean[] armed={false},loading={false};String[] message={""};WeatherController[] controller={null};
            main.post(()->{if(!work.active()){done.countDown();return;}controller[0]=new WeatherController(context,true,(data,error,busy)->{if(busy)loading[0]=true;if(armed[0]&&!busy&&(loading[0]||!error.isEmpty())){message[0]=error;done.countDown();}});controller[0].resume();armed[0]=true;controller[0].refresh(true);});
            try{work.stage("正在按电视位置和来源更新天气",-1);long deadline=SystemClock.elapsedRealtime()+90_000;while(!done.await(200,TimeUnit.MILLISECONDS)){work.check();if(SystemClock.elapsedRealtime()>deadline)throw new PhoneSettingsTasks.Problem("天气刷新尚未确认，已保留可用缓存，请稍后核对",true);}work.check();if(!message[0].isEmpty())throw new PhoneSettingsTasks.Problem("天气未更新，已保留可用缓存："+message[0],false);changed.run();work.stage("电视天气已更新",100);return new JSONObject();}
            finally{main.post(()->{if(controller[0]!=null)controller[0].destroy();});}
        });return tasks.receipt(job);
    }
}
