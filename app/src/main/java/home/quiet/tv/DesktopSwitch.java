package home.quiet.tv;

import android.content.*;
import android.content.pm.*;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;

/** Shared TV/phone switching engine. Only the recorded stock launcher and current user may change. */
final class DesktopSwitch {
    private static DesktopSwitch instance;
    static synchronized DesktopSwitch get(Context context){if(instance==null)instance=new DesktopSwitch(context.getApplicationContext());return instance;}
    private static final String[] GUARD_KEYS={"mode","enabled","adbGuardEnabled","status","vendorBoot"};
    private static final String[] IDENTITY_KEYS={"home","firmware","configured","routeHome","relaySource","observeHome","directHomeKeys","proxyPackage","proxyOriginal","proxyFirmware","windowGuardHome","windowGuardEnabled","windowGuardFirmware","windowGuardVersion","adbGuardHome","adbGuardFirmware"};
    final ExecutorService worker=SerialWorker.create("quiet-desktop-switch",30);
    private final Context context;
    private final AtomicBoolean running=new AtomicBoolean();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Runnable> listeners=new CopyOnWriteArrayList<>();
    private DesktopSwitch(Context context){this.context=context;}
    static synchronized void guardConnectionChanged(){
        if(instance!=null && !instance.listeners.isEmpty())instance.changed();
    }
    void listen(Runnable listener){listeners.addIfAbsent(listener);}
    void forget(Runnable listener){listeners.remove(listener);}
    private void changed(){main.post(()->{PhoneSettingsSession.get(context).configurationChanged();for(Runnable listener:listeners)listener.run();});}
    private final Runnable reconcile=()->worker.execute(this::recoverLock);
    void checkLock(){
        if(!BuildConfig.DECLARES_HOME||!HomeGuardState.unlocked(context)||!new DesktopLock(context).enabled())return;
        main.removeCallbacks(reconcile);
        main.postDelayed(reconcile,750);
    }
    private void recoverLock(){
        DesktopLock lock=new DesktopLock(context);
        if(!lock.enabled()||!lock.hold().isEmpty()||!HomeGuardState.unlocked(context))return;
        if(!running.compareAndSet(false,true))return;
        try{
            AppOperations.begin();
            try{new DevicePort(()->lock.enabled()&&HomeGuardState.unlocked(context)).recover(lock,false);}
            finally{AppOperations.end();}
        }catch(Exception failure){DiagnosticLog.error("desktop.lock.check",failure);}
        finally{running.set(false);changed();}
    }
    boolean busy(){return running.get();}
    static boolean guardPaused(boolean configured,String mode){return configured&&"OFF".equals(mode);}
    JSONObject state(){
        DevicePort port=new DevicePort(()->true);
        try{return presentation(new DesktopSwitchPlan(port).state());}
        catch(Exception failure){try{
            JSONObject legacy=new JSONObject().put("phase","quiet").put("problem",message(failure)).put("actions",new JSONArray());
            return presentation(DesktopManagementState.present(legacy,new JSONObject(),port.runtime(),port.load(),port.management()));
        }catch(Exception unavailable){try{return presentation(DesktopManagementState.present(new JSONObject().put("problem","无法读取桌面设置，请通过电脑查看恢复记录。").put("actions",new JSONArray()),new JSONObject(),new JSONObject().put("needsReview",true).put("problem","无法读取桌面设置，请通过电脑查看恢复记录。"),null,new JSONObject()));}catch(JSONException impossible){return new JSONObject();}}}
    }
    private JSONObject presentation(JSONObject snapshot)throws JSONException {
        snapshot.put("busy",busy());if(busy()){JSONObject guard=snapshot.optJSONObject("guard");if(guard!=null)guard.put("state","working").put("label","正在处理");JSONObject desktop=snapshot.optJSONObject("mainDesktop");snapshot.put("summary",(desktop==null?"未确认":desktop.optString("label"))+"  正在处理");}return snapshot;
    }
    JSONObject execute(String id,String revision,Callable<Boolean> authority)throws Exception {return execute(id,revision,authority,false);}
    JSONObject manage(String id,String revision,Callable<Boolean> authority)throws Exception {return execute(id,revision,authority,true);}
    String repairGuard(Context caller,boolean openSettings)throws Exception {
        if(!running.compareAndSet(false,true))throw new IOException("已有桌面操作正在执行，请等待完成。");
        try{
            AppOperations.begin();
            try{
                JSONObject settings=state().optJSONObject("settings");
                JSONObject repair=settings==null?null:settings.optJSONObject("guardRepair");
                if(repair==null)throw new IOException("守护状态已变化，请返回查看。");
                if(!openSettings && repair.optBoolean("canRetry"))
                    return HomeGuardRecovery.retryExistingBinding(context)
                            ?"守护已连接，请按遥控器 HOME 键验证。"
                            :"已请求重新连接，稍后查看守护状态。";
                Intent intent=new DesktopGuardSetup(caller).settings("accessibility");
                if(intent!=null && !(caller instanceof android.app.Activity))intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if(intent==null || !ExternalActivityLauncher.open(caller,"guard.repair.accessibility",intent))
                    throw new IOException("系统无障碍入口不可用，请通过电脑修复。");
                return DesktopGuardSetup.permissionPrompt(caller,"accessibility");
            }finally{AppOperations.end();}
        }finally{running.set(false);changed();}
    }
    private JSONObject execute(String id,String revision,Callable<Boolean> authority,boolean management)throws Exception {
        if(!running.compareAndSet(false,true))throw new IOException("已有桌面操作正在执行，请等待完成。");
        boolean locked=false;changed();try{AppOperations.begin();locked=true;DevicePort port=new DevicePort(authority);
            if(management&&DesktopLock.action(id))return port.manageLock(id,revision);
            if(management&&id.startsWith("setup-"))return port.firstSetup(id,revision);
            DesktopSwitchPlan plan=new DesktopSwitchPlan(port);return management?plan.manage(id,revision):plan.run(id,revision);}
        finally{if(locked)AppOperations.end();running.set(false);changed();}
    }
    JSONObject verify(String scene,String result,String revision,Callable<Boolean> authority)throws Exception {
        if(!running.compareAndSet(false,true))throw new IOException("已有桌面操作正在执行，请等待完成。");
        boolean locked=false;try{AppOperations.begin();locked=true;return new DesktopSwitchPlan(new DevicePort(authority)).verify(scene,result,revision);}
        finally{if(locked)AppOperations.end();running.set(false);changed();}
    }
    String legacy(boolean restore,Callable<Boolean> authority)throws Exception {
        if(!running.compareAndSet(false,true))throw new IOException("已有桌面操作正在执行，请等待完成。");
        boolean locked=false;try{AppOperations.begin();locked=true;DevicePort port=new DevicePort(authority);port.check();return port.ui(()->MaintenanceHelpActivity.perform(context,restore));}
        finally{if(locked)AppOperations.end();running.set(false);changed();}
    }
    private static String quote(String value){return "'"+value.replace("'","'\\''")+"'";}
    static String message(Throwable failure){return failure.getMessage()==null?"桌面切换未完成，请查看电视现在打开的是哪个桌面。":failure.getMessage();}
    private final class DevicePort implements DesktopSwitchPlan.Port {
        private final Callable<Boolean> authority;
        private final ManagementAdb management=ManagementAdb.existing();
        private final AdbController adb=management==null?null:management.adb;
        private final int connection=adb==null?-1:adb.generation();
        private final SetupStore store=new SetupStore(context);
        private final HomeGuardState guard=new HomeGuardState(context,false);
        DevicePort(Callable<Boolean> authority){this.authority=authority;}
        private <T>T ui(Callable<T> action)throws Exception {
            if(Looper.myLooper()==Looper.getMainLooper())return action.call();FutureTask<T> task=new FutureTask<>(action);main.post(task);
            try{return task.get(5,TimeUnit.SECONDS);}catch(TimeoutException failure){task.cancel(false);throw new IOException("电视响应超时，请查看当前桌面状态。",failure);}catch(ExecutionException failure){Throwable cause=failure.getCause();if(cause instanceof Exception)throw (Exception)cause;throw new IOException("电视操作失败",cause);}
        }
        public void check()throws Exception {if(!authority.call())throw new IOException("操作已取消或设置连接已结束。");if(adb!=null&&adb.connected()){if(connection!=adb.generation())throw new IOException("管理连接已变化，请重新连接后再试。");try{adb.validateUser();}catch(Exception failure){invalidate();throw failure;}}}
        private AdbController shell()throws Exception{check();if(adb==null||!adb.connected()||connection!=adb.generation())throw new IOException("需要已授权的本机管理连接。");return adb;}
        private void invalidate(){if(adb!=null)adb.disconnect();if(management!=null)management.disconnect();}
        private String command(AdbController client,String value)throws Exception{try{return client.shell(value);}catch(IOException failure){if(!(failure instanceof AdbController.CommandFailure))invalidate();throw failure;}}
        public JSONObject load()throws Exception{return store.get().optJSONObject("desktopSwitch");}
        public void save(JSONObject record)throws Exception{store.put("desktopSwitch",record);}
        public JSONObject management()throws Exception {JSONObject value=store.get().optJSONObject("desktopManagement");return value==null?new JSONObject():value;}
        public void management(JSONObject record)throws Exception {store.put("desktopManagement",record);}
        public void verify(String scene,String result)throws Exception {new DesktopRoutes(context,false).observation(scene,result);}
        public void recheckRoute()throws Exception {
            if(!authority.call())throw new IOException("操作已取消或设置连接已结束。");
            new DesktopRoutes(context,false).recheckObserver();
        }
        public JSONObject runtime()throws Exception {
            JSONObject r=new JSONObject(),verification=new JSONObject();HomeController.State actual=new HomeController(context).inspect();DesktopRoutes routes=new DesktopRoutes(context,false);
            boolean window=LegacyWindowHomeGuard.configured(context),localAdb=LegacyAdbHomeGuard.configured(context),proxy=routes.proxySelected();
            boolean configured=guard.preferences.getBoolean("configured",false)||window||localAdb||proxy;
            boolean paused=guardPaused(configured,guard.preferences.getString("mode","AUTO"));
            boolean needed=configured&&(window||localAdb||proxy||guard.preferences.getBoolean("observeHome",true));
            boolean authorized=proxy||localAdb?true:window?LegacyWindowHomeGuard.authorized(context):guard.serviceEnabled()||HomeGuardUsageService.connected();
            boolean ready=!paused&&(proxy?new HomeProxy(context).ready():window?LegacyWindowHomeGuard.enabled(context)&&LegacyWindowHomeGuardService.connected():localAdb?LegacyAdbHomeGuard.enabled(context)&&LegacyAdbHomeGuardService.running()&&management!=null&&management.adb.connected():guard.observationReady());
            String problem=paused?"":window||localAdb?"":configured?routes.configurationProblem():"";
            JSONObject takeover=store.get().optJSONObject("takeover");
            boolean review=takeover!=null&&!Arrays.asList("applied","restored","rolled-back").contains(takeover.optString("state"));
            boolean routeCurrent=routes.current();
            String homeRoute=routes.home();
            if(!paused&&needed)review|=window?!LegacyWindowHomeGuard.enabled(context):localAdb?!LegacyAdbHomeGuard.enabled(context):
                !routeCurrent||routes.proxyUpgradePending()||!guard.validSelection()
                ||"DIRECT".equals(homeRoute)&&!actual.isOwn(context)||proxy&&!actual.isProxy(context)
                ||!Arrays.asList("DIRECT","RELAY").contains(homeRoute);
            boolean builtInGuard=!paused&&needed&&!window&&!localAdb&&!proxy&&guard.enabled();
            if(builtInGuard){
                r.put("guardConnected",guard.observationConnected());
                if(!routeCurrent)
                    r.put("canRecheckRoute",routes.canRecheckObserver(actual));
            }
            boolean connected=adb!=null&&adb.connected();
            boolean system=MaintenanceHelpActivity.homeSettingsIntent(context)!=null;
            JSONObject first=null;
            if(!configured&&!paused&&!review&&!guard.preferences.getBoolean("proxyPausePending",false)){
                try{
                    String recorded=original();
                    first=DesktopFirstSetup.options(context,guard,actual,recorded,system,
                            connected,connected&&adb.capabilities.canSetHome()&&!adb.capabilities.resolve.isEmpty());
                    if(first==null&&!recorded.isEmpty()&&!actual.isOwn(context)&&!actual.isProxy(context)
                            &&actual.ownUsable&&(actual.known||DesktopFirstSetup.chooser(actual))){
                        review=true;
                        problem="原桌面记录与当前状态不符，请通过电脑核对。";
                    }
                }catch(IOException conflict){problem=message(conflict);review=true;}
            }
            boolean bindingChanged=builtInGuard&&HomeGuardRecovery.bindingBlocked(context);
            boolean repairable=builtInGuard&&(!ready||bindingChanged)&&!review
                    &&actual.ownUsable&&guard.recoveryReady()&&!guard.helperActive()
                    &&("DIRECT".equals(homeRoute)||actual.actual.equals(guard.selected())||DesktopFirstSetup.chooser(actual)&&guard.selected().equals(store.originalHome()));
            review|=bindingChanged;
            boolean guardForceStopped=builtInGuard&&!review&&HomeGuardForceStopDetector.detect(context,guard);
            if(guardForceStopped&&problem.isEmpty())problem=HomeGuardForceStopDetector.MESSAGE;
            if(review&&problem.isEmpty())problem="无法确认之前的桌面设置，请通过电脑继续。";
            ready&=!review;
            for(String scene:new String[]{"home","reboot","coldBoot","wake"})verification.put(scene,routes.test(scene));
            String homeLabel="其他桌面";if(actual.known&&!actual.actual.isEmpty())try{homeLabel=context.getPackageManager().getActivityInfo(ComponentName.unflattenFromString(actual.actual),0).loadLabel(context.getPackageManager()).toString();}catch(PackageManager.NameNotFoundException|SecurityException ignored){}
            String privateHome=guard.preferredPrivateHome();
            boolean privateHomeGuard=!privateHome.isEmpty()&&guard.supported()&&!guard.helperActive()&&!configured&&!paused;
            JSONObject tclBoot=store.tclBoot();
            return r.put("homeOwn",actual.isOwn(context)).put("homeKnown",actual.known).put("chooser",DesktopFirstSetup.chooser(actual)).put("lock",new DesktopLock(context).view(actual,lockOptions(actual,first),writable(),unsupported())).put("systemHomeLabel",homeLabel).put("systemHome",actual.actual).put("quietUsable",actual.ownUsable)
                .put("tclPolicyStatus",guard.preferences.getString("tclPolicyStatus",""))
                .put("commonHome",actual.commonResolved)
                .put("homeWarning",actual.resolved.startsWith(HomeTakeoverPlan.SETUP+"/")?HomeController.homeProblem(actual.resolved):"")
                .put("tclBootActive",tclBoot!=null&&tclBoot.optBoolean("active"))
                .put("tclBootOriginal",tclBoot==null?"":tclBoot.optString("originalComponent"))
                .put("privateHome",privateHome).put("privateHomeGuard",privateHomeGuard)
                .put("paused",paused).put("configured",configured).put("guardNeeded",needed).put("guardReady",ready).put("guardSupported",guard.supported())
                .put("guardForceStopped",guardForceStopped)
                .put("authorized",authorized).put("routeValid",window||localAdb||routeCurrent).put("needsReview",review).put("problem",problem)
                .put("externalHelper",guard.helperActive()).put("proxyPausePending",guard.preferences.getBoolean("proxyPausePending",false))
                .put("verification",verification).put("canVerify",routeCurrent&&!window&&!localAdb)
                .put("systemSelection",system).put("firstSetup",first)
                .put("guardSetup",first==null?null:new DesktopGuardSetup(context).status(guard,actual,connected))
                .put("guardRepair",repairable?new DesktopGuardSetup(context).repairStatus(guard):null)
                .put("managementConnected",management!=null&&management.adb.connected());
        }
        private JSONObject preferences(String[] keys)throws JSONException{JSONObject values=new JSONObject();Map<String,?> all=guard.preferences.getAll();for(String key:keys)values.put(key,all.containsKey(key)?all.get(key):JSONObject.NULL);return values;}
        private String original()throws Exception {
            String found="";for(String value:new String[]{store.originalHome(),guard.selected(),guard.preferences.getString("proxyOriginal",""),LegacyWindowHomeGuard.original(context),LegacyAdbHomeGuard.original(context)}){
                if(value.isEmpty())continue;ComponentName name=ComponentName.unflattenFromString(value);if(name==null)throw new IOException("原桌面组件记录无效。");value=name.flattenToString();if(!found.isEmpty()&&!found.equals(value))throw new IOException("原桌面记录不一致，请通过电脑查看恢复记录。");found=value;
            }
            return found;
        }
        public JSONObject read()throws Exception {
            if(!HomeGuardState.unlocked(context))throw new IOException("请解锁电视后再切换桌面。");
            String stock=original();String firmware=guard.preferences.getString("firmware",Build.FINGERPRINT);if(!firmware.isEmpty()&&!Build.FINGERPRINT.equals(firmware))throw new IOException("电视系统版本已变化，请通过电脑检查桌面设置。");ComponentName component=ComponentName.unflattenFromString(stock);
            if(component==null||component.getPackageName().equals(context.getPackageName())||home.quiet.proxy.ProxyContract.isPackage(component.getPackageName())||HomeGuardPolicy.placeholder(component.getPackageName(),component.getClassName()))throw new IOException("找不到原桌面记录。");
            PackageManager pm=context.getPackageManager();ActivityInfo info=pm.getActivityInfo(component,HomeController.METADATA);ApplicationInfo app=info.applicationInfo;
            if(!info.exported||app==null||!AppAvailability.installed(pm,app)||(app.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0)throw new IOException("原桌面不是当前用户已安装的系统桌面，请查看恢复记录。");
            int packageSetting=pm.getApplicationEnabledSetting(app.packageName),componentSetting=pm.getComponentEnabledSetting(component);
            HomeController.State home=new HomeController(context).inspect();HomeProxy proxy=new HomeProxy(context);boolean throughProxy=new DesktopRoutes(context,false).proxySelected()&&home.isProxy(context);if(home.isProxy(context)&&!throughProxy)throw new IOException("HOME 代理与接管记录不一致，请通过电脑检查。");
            boolean retained=!home.known&&((LegacyAdbHomeGuard.configured(context)&&LegacyAdbHomeGuard.usable(context,stock))
                ||(LegacyWindowHomeGuard.configured(context)&&LegacyWindowHomeGuard.usable(context,stock)&&Build.FINGERPRINT.equals(guard.preferences.getString("windowGuardFirmware",""))&&pm.getPackageInfo(app.packageName,0).versionCode==guard.preferences.getInt("windowGuardVersion",-1))
                ||("RELAY".equals(guard.preferences.getString("routeHome",""))&&guard.preferences.getBoolean("observeHome",true)&&guard.validSelection()&&new DesktopRoutes(context,false).current()));
            if((!home.known&&!retained)||(home.known&&!home.isOwn(context)&&!home.isProxy(context)&&!home.actual.equals(stock)))throw new IOException("当前 HOME 不属于已记录的新旧桌面，请在系统设置里查看默认桌面。");
            ShellCapabilities commands=adb!=null&&adb.connected()?adb.capabilities:ShellCapabilities.NONE;
            PackageInfo version=pm.getPackageInfo(app.packageName,HomeController.METADATA);
            boolean componentEnabled=info.enabled&&(componentSetting==0||componentSetting==1),packageEnabled=app.enabled&&(packageSetting==0||packageSetting==1);
            boolean depends=retained||throughProxy||"RELAY".equals(guard.preferences.getString("routeHome",""))||!BuildConfig.DECLARES_HOME||LegacyWindowHomeGuard.configured(context)||LegacyAdbHomeGuard.configured(context)||home.actual.equals(stock);
            JSONObject baseline=load();
            int stockPriority=Integer.MIN_VALUE,quietPriority=Integer.MIN_VALUE;ComponentName quiet=new ComponentName(context,HomeActivity.class);
            for(ResolveInfo candidate:pm.queryIntentActivities(HomeController.homeIntent(),HomeController.METADATA))if(candidate.activityInfo!=null){ComponentName name=new ComponentName(candidate.activityInfo.packageName,candidate.activityInfo.name);if(name.equals(component))stockPriority=candidate.priority;if(name.equals(quiet))quietPriority=candidate.priority;}
            boolean requiresDisabled=!depends&&stockPriority>quietPriority;
            SetupPresets rules=SetupPresets.load(context);
            boolean retest=rules.disableRetestRequired();
            int restorePackage=baseline!=null&&baseline.optJSONObject("baseline")!=null&&!"quiet".equals(baseline.optString("phase"))?baseline.getJSONObject("baseline").getInt("packageSetting"):packageSetting;
            int restoreComponent=baseline!=null&&baseline.optJSONObject("baseline")!=null&&!"quiet".equals(baseline.optString("phase"))?baseline.getJSONObject("baseline").getInt("componentSetting"):componentSetting;
            return new JSONObject().put("original",stock).put("label",info.loadLabel(pm).toString()).put("version",Build.VERSION.SDK_INT>=28?version.getLongVersionCode():version.versionCode)
                .put("user",android.os.Process.myUid()/100000).put("fingerprint",Build.FINGERPRINT).put("guardKey",PhoneSettingsState.revision(preferences(IDENTITY_KEYS))).put("guardIdentity",preferences(IDENTITY_KEYS)).put("guard",preferences(GUARD_KEYS))
                .put("routeKey",PhoneSettingsState.revision(guard.preferences.getString("routeRevision","")))
                .put("home",home.actual).put("homeKnown",home.known).put("retainedHome",retained).put("stockHome",throughProxy||retained?home.actual:stock).put("packageSetting",packageSetting).put("componentSetting",componentSetting)
                .put("packageEnabled",packageEnabled).put("componentEnabled",componentEnabled).put("stockEnabled",packageEnabled&&componentEnabled).put("dependsOnStock",depends).put("proxy",throughProxy).put("requiresStockDisabled",baseline!=null&&!"quiet".equals(baseline.optString("phase"))?baseline.getJSONObject("baseline").optBoolean("requiresStockDisabled"):requiresDisabled).put("externalHelper",guard.helperActive())
                .put("routeLabel",baseline!=null&&!"quiet".equals(baseline.optString("phase"))?baseline.getJSONObject("baseline").optString("routeLabel"):throughProxy?"HOME 代理中转":depends?"原桌面中转":"直接 HOME").put("canHome",commands.canSetHome()&&!commands.resolve.isEmpty()).put("canEnable",commands.enable)
                .put("canRestorePackage",!commands.enabledCommand(restorePackage).isEmpty()).put("canRestoreComponent",!commands.enabledCommand(restoreComponent).isEmpty())
                .put("canDisable",commands.disable).put("disableRetestRequired",retest)
                .put("disableAllowed",!retest&&rules.home().equals(stock)
                    && rules.homeAllows("disableVerified")&&rules.homeIdentityMatches(Build.VERSION.SDK_INT>=28?version.getLongVersionCode():version.versionCode,android.os.Process.myUid()/100000)
                    && !guard.protects(app.packageName));
        }
        private String resolve(AdbController client)throws Exception {
            if(client.capabilities.resolve.isEmpty())throw new IOException("无法通过系统命令读取默认桌面。");String result=HomeController.parseComponent(command(client,client.capabilities.resolve+(client.capabilities.resolveFlags?" --query-flags 65536":"")+" --brief --user "+client.user+" -a android.intent.action.MAIN -c android.intent.category.HOME"));if(result.isEmpty())throw new IOException("系统 HOME 查询结果不明确。");return ComponentName.unflattenFromString(result).flattenToString();
        }
        private boolean unsupported(){
            return adb!=null&&adb.connected()&&(!adb.capabilities.canSetHome()||adb.capabilities.resolve.isEmpty());
        }
        private boolean writable(){
            return adb!=null&&adb.connected()&&!management.paused()&&adb.capabilities.canSetHome()&&!adb.capabilities.resolve.isEmpty();
        }
        private JSONObject lockOptions(HomeController.State home,JSONObject first)throws Exception{
            boolean guardConfigured=guard.preferences.getBoolean("configured",false);
            boolean guardPaused="OFF".equals(guard.preferences.getString("mode","AUTO"));
            boolean observerRelayWithoutLock=guardConfigured&&!guardPaused&&!home.isOwn(context)
                    &&"RELAY".equals(guard.preferences.getString("routeHome",""))
                    &&!new DesktopLock(context).enabled();
            if(!DesktopLock.allowed(BuildConfig.DECLARES_HOME,guardConfigured,guardPaused,
                    guard.preferences.getBoolean("proxyPausePending",false),
                    new DesktopRoutes(context,false).proxySelected(),
                    LegacyWindowHomeGuard.configured(context)||LegacyAdbHomeGuard.configured(context),
                    observerRelayWithoutLock))return null;
            JSONObject record=load(),pending=management().optJSONObject("pending"),takeover=store.get().optJSONObject("takeover");
            if(record!=null&&!"quiet".equals(record.optString("phase"))||pending!=null&&!"completed".equals(pending.optString("phase"))
                    ||takeover!=null&&!Arrays.asList("applied","restored","rolled-back").contains(takeover.optString("state")))return null;
            if(first!=null)return first;
            String original;
            try{original=original();}catch(IOException conflict){return null;}
            return DesktopFirstSetup.options(context,guard,home,original,false,false,false);
        }
        private JSONObject lockView(HomeController.State home)throws Exception{
            DesktopLock lock=new DesktopLock(context);
            return lock.view(home,lockOptions(home,null),writable(),unsupported());
        }
        private DevicePort authorize()throws Exception{
            ManagementAdb link=ui(()->ManagementAdb.get(context));
            link.worker.submit(link::requestAuthorization).get();
            if(link.worker.submit(link::state).get()!=AdbConnectionKeeper.State.CONNECTED)throw new IOException(link.description());
            return new DevicePort(authority);
        }
        private JSONObject manageLock(String id,String revision)throws Exception{
            if(!authority.call())throw new IOException("操作已取消或设置连接已结束。");
            DesktopLock lock=new DesktopLock(context);
            HomeController.State home=new HomeController(context).inspect();
            JSONObject view=lockView(home);
            JSONObject action=view.optJSONObject("lock-on".equals(id)||"lock-off".equals(id)?"toggle":id.substring("lock-".length()));
            if(action==null||!id.equals(action.optString("id"))||!revision.equals(action.getString("revision")))
                throw new IOException("桌面状态已变化，请重新确认。");
            String result;
            if("lock-off".equals(id)){
                lock.disable();
                result="已解除自动锁定，系统默认桌面和守护设置保留。";
            }else if("lock-verify".equals(id)){
                AdbController client=shell();
                String focus=AdbHomeGuardPolicy.focused(client.shell(DesktopLock.FOCUS),client.user);
                if(!focus.startsWith(context.getPackageName()+"/")||!home.actual.equals(resolve(client)))
                    throw new IOException("请确认 Quiet TV 是默认桌面，并在电视上打开 Quiet TV 后再验证。");
                check();
                lock.verified();
                result="已记录手动验证结果。";
            }else if("lock-on".equals(id)||"lock-reapply".equals(id)||"lock-default".equals(id)){
                boolean enableLock=!"lock-default".equals(id);
                DevicePort active=adb!=null&&adb.connected()?this:authorize();
                active.setDefault(lock,revision,enableLock);
                result=enableLock?"桌面锁定已开启。请重启后按 HOME 键验证。":"Quiet TV 已设为默认桌面。可以从其他应用按 HOME 键试一下。";
            }else{
                if(lock.enabled()){
                    DevicePort active=!writable() && DesktopFirstSetup.chooser(home)
                            && (lock.hold().isEmpty() || DesktopLock.REPEATED_LOSS.equals(lock.hold()))?authorize():this;
                    active.recover(lock,true);
                }
                result="已重新读取系统默认桌面和守护状态。";
            }
            return state().put("message",result);
        }
        private void setDefault(DesktopLock lock,String revision,boolean enableLock)throws Exception{
            AdbController client=shell();
            HomeController.State home=new HomeController(context).inspect();
            JSONObject options=lockOptions(home,null);
            String stock=DesktopLock.target(options);
            if(stock.isEmpty()||!revision.equals(lock.view(home,options,writable(),unsupported()).getString("revision")))
                throw new IOException("桌面状态已变化，请重新确认。");
            if(!writable())throw new IOException("本机 ADB 无法设置并核对默认桌面，请使用系统选择或桌面守护。");
            if(!home.resolved.equals(resolve(client)))throw new IOException("系统默认桌面已变化，请重新确认。");
            store.baseline(home.resolved,stock);
            if(!stock.equals(store.originalHome()))throw new IOException("原桌面记录不一致，未切换。");
            if(!home.isOwn(context))setAndVerify(client,home.resolved);
            check();
            if(enableLock)lock.enable(stock);
        }
        private void recover(DesktopLock lock,boolean manual)throws Exception{
            HomeController.State home=new HomeController(context).inspect();
            if(home.known&&!home.isOwn(context)){
                lock.hold("当前默认是其他桌面，已暂停自动恢复。请核对后重新设置。");
                return;
            }
            if(!lock.sameDevice()||!lock.stock().equals(store.originalHome()))return;
            String target=DesktopLock.target(lockOptions(home,null));
            if(home.isOwn(context)){
                if(manual&&target.equals(lock.stock())&&writable()&&home.actual.equals(resolve(shell())))lock.hold("");
                return;
            }
            if(!DesktopLock.canRepair(home.resolved,lock.stock(),target,writable(),!manual&&!lock.hold().isEmpty()))return;
            AdbController client=shell();
            String current=resolve(client);
            if(!DesktopFirstSetup.isChooser(current))return;
            if(!manual && lock.lostAgain()){
                lock.hold(DesktopLock.REPEATED_LOSS);
                DiagnosticLog.info("desktop.lock.repeated_loss","automatic_repair_paused");
                return;
            }
            // A failed or interrupted write needs a fresh user check. Never loop on package broadcasts.
            lock.hold("恢复结果待确认，请重新检查桌面状态。");
            setAndVerify(client,current);
            lock.repaired();
            DiagnosticLog.info("desktop.lock.restored","HOME confirmed");
            // Restoring the preference does not dismiss an already open boot HOME chooser.
            // Never send BACK or interact with a generic resolver dialog.
            if(manual)return;
            // Full activity dumps can be truncated on the local TV connection. Read only
            // the record boundaries and HOME intent needed to identify the focused chooser.
            String focus=client.shell(DesktopLock.FOCUS);
            if(!DesktopFirstSetup.isChooser(AdbHomeGuardPolicy.focused(focus,client.user)))return;
            String records=client.shell(DesktopLock.CHOOSER_RECORDS);
            String own=new ComponentName(context,HomeActivity.class).flattenToString();
            String category=DesktopLock.foregroundHomeCategory(records,client.user);
            boolean combined=HomeController.COMMON_HOME.equals(category);
            if(!category.isEmpty() && own.equals(resolve(client))
                    &&(!combined || own.equals(new HomeController(context).inspect().commonResolved))
                    &&DesktopFirstSetup.isChooser(AdbHomeGuardPolicy.focused(
                            client.shell(DesktopLock.FOCUS),client.user))){
                check();
                command(client,"am start --user "+client.user+" -a android.intent.action.MAIN -c android.intent.category.HOME"
                        +(combined?" -c "+HomeController.COMMON_HOME:""));
            }
        }
        JSONObject firstSetup(String id,String revision)throws Exception {
            if(!authority.call())throw new IOException("操作已取消或设置连接已结束。");
            JSONObject settings=state().getJSONObject("settings"),first=settings.optJSONObject("firstSetup");
            if(first==null||!first.getString("revision").equals(revision))throw new IOException("桌面状态已变化，请重新确认。");
            if("setup-guard".equals(id)){
                JSONObject setup=settings.optJSONObject("guardSetup");
                if(setup==null)throw new IOException("当前无法设置守护。");
                ui(()->{new DesktopGuardSetup(context).enable(setup.getString("original"));return null;});
                return state().put("message","桌面守护已启用。请从其他应用按遥控器 HOME 键试一下。");
            }
            if("setup-guard-authorize".equals(id)){
                JSONObject setup=settings.optJSONObject("guardSetup");
                if(setup==null||!setup.optBoolean("canAutoAuthorize"))throw new IOException("当前不支持自动配置守护权限。");
                AdbController client=adb!=null&&adb.connected()?shell():null;
                String message=new DesktopGuardSetup(context).authorizePermissions(client);
                return state().put("message",message);
            }
            if(id.startsWith("setup-guard-select-")){
                JSONObject setup=settings.optJSONObject("guardSetup");
                JSONArray candidates=setup==null?null:setup.optJSONArray("candidates");
                int index=-1;
                try{index=Integer.parseInt(id.substring("setup-guard-select-".length()));}catch(NumberFormatException ignored){}
                if(candidates==null||index<0||index>=candidates.length())throw new IOException("原桌面候选已变化，请重新查看。");
                boolean paused="OFF".equals(guard.preferences.getString("mode","AUTO")),configured=guard.preferences.getBoolean("configured",false);
                if(configured||paused||load()!=null||store.get().optJSONObject("takeover")!=null)
                    throw new IOException("当前桌面状态不支持更改原桌面。");
                JSONObject chosen=candidates.getJSONObject(index);
                String component=chosen.getString("component"),label=chosen.optString("label",component);
                store.updateOriginalHome(first.getString("resolved"),component);
                DesktopLock lock=new DesktopLock(context);
                if(lock.enabled()&&!component.equals(lock.stock()))lock.enable(component);
                return state().put("message","已切换守护目标为 "+label+"。");
            }
            JSONArray actions=first.getJSONArray("actions");JSONObject action=null;
            for(int i=0;i<actions.length();i++)if(id.equals(actions.getJSONObject(i).getString("id")))action=actions.getJSONObject(i);
            if(action==null)throw new IOException("当前不能执行此桌面操作。");
            String stock=action.getString("original"),before=first.getString("resolved");
            if(id.startsWith("setup-original-")&&!guard.preferences.getBoolean("configured",false)
                    &&load()==null&&store.get().optJSONObject("takeover")==null){
                store.updateOriginalHome(before,stock);
                DesktopLock lock=new DesktopLock(context);
                if(lock.enabled()&&!stock.equals(lock.stock()))lock.enable(stock);
            }else{
                store.baseline(before,stock);
            }
            if(!stock.equals(store.originalHome()))throw new IOException("原桌面记录不一致，未切换。");
            String result="已记录电视原桌面，未更改系统默认桌面。";
            if("setup-system".equals(id)){
                boolean opened=ui(()->MaintenanceHelpActivity.openHomeSettings(context,"desktop.first")
                        ||DesktopFirstSetup.isChooser(before)&&ExternalActivityLauncher.open(context,"desktop.chooser",HomeController.homeIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
                if(!opened)throw new IOException("系统选择入口不可用，请通过 ADB 设置或使用桌面守护。");
                result="请在电视上选择 Quiet TV。若有「始终」选项，请选「始终」。";
            }else if("setup-system-settings".equals(id)){
                boolean opened=ui(()->MaintenanceHelpActivity.openFallbackHomeSettings(context,"desktop.first.fallback"));
                if(!opened)throw new IOException("系统默认应用设置入口不可用，请通过 ADB 设置或使用桌面守护。");
                result="请在电视系统设置中将主屏幕应用改为 Quiet TV，返回后核对。";
            }else if("setup-connect".equals(id)||"setup-adb".equals(id)){
                DevicePort active="setup-connect".equals(id)?authorize():this;
                active.setFirstHome(first,stock);
                result="Quiet TV 已设为默认桌面。可以从其他应用按 HOME 键试一下。";
            }
            return state().put("message",result);
        }
        private void setFirstHome(JSONObject expected,String stock)throws Exception {
            AdbController client=shell();
            JSONObject first=state().getJSONObject("settings").optJSONObject("firstSetup");
            String before=expected.getString("resolved");
            if(first==null||!stock.equals(first.optString("original"))||!before.equals(first.optString("resolved"))
                    ||!expected.getJSONArray("choices").toString().equals(first.getJSONArray("choices").toString()))
                throw new IOException("桌面状态已变化，请重新确认。");
            if(!first.optBoolean("writable"))throw new IOException("本机 ADB 无法设置并核对默认桌面，请使用系统选择或桌面守护。");
            setAndVerify(client,before);
        }
        private void setAndVerify(AdbController client,String before)throws Exception{
            String target=new ComponentName(context,HomeActivity.class).flattenToString();
            if(!before.equals(resolve(client)))throw new IOException("系统 HOME 已变化，请重新确认。");
            check();
            store.homeSwitch(before,target,client.user,"pending","");
            writeHome(client,target,before,false,null);
            HomeController.State observed=new HomeController(context).inspect();
            boolean confirmed=target.equals(observed.actual);
            store.homeSwitch(before,target,client.user,confirmed?"complete":"unconfirmed",observed.resolved);
            if(!confirmed)throw new IOException("系统默认桌面未确认，请查看当前状态。");
        }
        public void enabled(boolean component,int value)throws Exception {
            AdbController client=shell();JSONObject before=read();String stock=before.getString("original"),pkg=ComponentName.unflattenFromString(stock).getPackageName();
            AppPackageState actual=AppPackageState.parse(command(client,"dumpsys package "+quote(pkg)),client.user);if(!actual.installed||actual.version!=before.getLong("version")||actual.enabled!=before.getInt("packageSetting"))throw new IOException("原桌面状态已变化，请返回查看。");
            String command=client.capabilities.enabledCommand(value);if(command.isEmpty())throw new IOException("系统不支持恢复此启用状态。");command(client,client.formatPackageCommand(command,client.user,quote(component?stock:pkg)));
            client.validateUser();AppPackageState after=AppPackageState.parse(command(client,"dumpsys package "+quote(pkg)),client.user);if(after.version!=actual.version||!after.installed||(!component&&after.enabled!=value))throw new IOException("原桌面包状态写入后未确认。");
            if(component&&context.getPackageManager().getComponentEnabledSetting(ComponentName.unflattenFromString(stock))!=value)throw new IOException("原桌面组件状态写入后未确认。");
        }
        public void home(String target,boolean deferred)throws Exception {
            AdbController client=shell();JSONObject r=load(),b=r.getJSONObject("baseline");if(!(target.equals(b.getString("home"))||target.equals(b.getString("stockHome"))))throw new IOException("HOME 目标不属于本次切换记录。");
            if(!new HomeController(context).component(target,true))throw new IOException("目标 HOME 组件不可用。");String before=resolve(client);if(!before.equals(b.getString("home"))&&!before.equals(b.getString("stockHome")))throw new IOException("系统 HOME 已被其他操作改变。");
            writeHome(client,target,before,deferred,b);
        }
        private void writeHome(AdbController client,String target,String before,boolean deferred,JSONObject baseline)throws Exception {
            String own=new ComponentName(context,HomeActivity.class).flattenToString();
            if(!own.equals(target))HomeController.restoreTclBootLauncher(client,store);
            List<String> commands=new ArrayList<>();
            String user=" --user "+client.user+" ";
            if(!client.capabilities.home.isEmpty())commands.add(client.capabilities.home+user+quote(target));
            if(!client.capabilities.roleHome.isEmpty())commands.add(client.capabilities.roleHome+user+"android.app.role.HOME "+quote(ComponentName.unflattenFromString(target).getPackageName()));
            if(!client.capabilities.homeSingleUser.isEmpty()&&client.user==0&&android.os.Process.myUid()/100000==0)
                commands.add(client.capabilities.homeSingleUser+" "+quote(target));
            if(commands.isEmpty())throw new IOException("系统没有可用于当前用户的 HOME 切换命令。");
            IOException rejection=null;
            for(String value:commands){
                check();
                try{command(client,value);}
                catch(AdbController.CommandFailure failure){rejection=failure;}
                client.validateUser();
                String after=resolve(client);
                if(homeConfirmed(target,after,deferred,baseline)){
                    if(own.equals(target))HomeController.applyTclBootLauncher(context,client,store);
                    return;
                }
                if(!before.equals(after))throw new IOException("系统已切换到其他桌面，请重新核对。");
            }
            if(rejection!=null)throw rejection;
            throw new IOException("默认桌面未生效。请查看桌面管理中的守护选项。");
        }
        private boolean homeConfirmed(String target,String after,boolean deferred,JSONObject b)throws JSONException {
            return !after.isEmpty()&&(after.equals(target)||(deferred&&b.optBoolean("requiresStockDisabled")&&!b.optBoolean("dependsOnStock")&&target.equals(new ComponentName(context,HomeActivity.class).flattenToString())&&after.equals(b.getString("stockHome"))));
        }
        public void pause()throws Exception {ui(()->{if(!guard.pause("用户暂停桌面接管"))throw new IOException("暂停接管未保存。");if(guard.preferences.getBoolean("proxyPausePending",false))throw new IOException("还没确认桌面中转是否暂停，请查看状态后再切换。");return null;});}
        public void resume(JSONObject baseline)throws Exception {
            ui(()->{if(guard.helperActive())throw new IOException("独立中转助手状态已变化，请打开原助手查看设置。");JSONObject values=baseline.getJSONObject("guard");SharedPreferences.Editor editor=guard.preferences.edit();for(String key:GUARD_KEYS){Object value=values.opt(key);if(value==null||value==JSONObject.NULL)editor.remove(key);else if(value instanceof Boolean)editor.putBoolean(key,(Boolean)value);else editor.putString(key,(String)value);}BootAppStore.commit(guard.preferences,editor);
                if(baseline.optBoolean("proxy")&&!"OFF".equals(guard.preferences.getString("mode","AUTO"))){String problem=new HomeProxy(context).resume();if(!problem.isEmpty())throw new IOException(problem);}
                if(values.optBoolean("vendorBoot")){String problem=new DesktopRoutes(context,false).configureVendor();if(!problem.isEmpty())throw new IOException(problem);}
                if(!guard.preferences.getString("mode","AUTO").equals(values.optString("mode","AUTO"))||guard.preferences.getBoolean("adbGuardEnabled",false)!=values.optBoolean("adbGuardEnabled"))throw new IOException("接管开关恢复后未确认。");
                HomeGuardSync.refresh(context);HomeGuardUsageService.ensure(context);LegacyAdbHomeGuard.updateBootReceiver(context);LegacyAdbHomeGuard.refresh(context);HomeGuardAdb.ensure(context);if(guard.automatic())HomeGuardRecovery.ensureBinding(context,"用户切回 Quiet TV");return null;
            });
        }
        public void launch(boolean stock)throws Exception {
            // A guard-only route already points to stock, so it can skip writeHome entirely.
            if(stock && TclStartup.vendor(Build.BRAND,Build.MANUFACTURER) && store.get().has("tclStartup")){
                if(adb!=null && adb.connected())TclStartup.configure(context,shell(),store,true);
                else guard.preferences.edit().putString("tclPolicyStatus","待连接 ADB 恢复").apply();
            }
            ui(()->{Intent intent=stock?new Intent(Intent.ACTION_MAIN).setComponent(ComponentName.unflattenFromString(read().getString("original"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK):HomeController.launchIntent(context);if(!ExternalActivityLauncher.open(context,"desktop.switch",intent))throw new IOException("无法打开桌面，请查看电视当前画面。");return null;});}
    }
}
