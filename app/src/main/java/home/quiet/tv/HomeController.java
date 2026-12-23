package home.quiet.tv;

import android.app.role.RoleManager;
import android.os.Build;
import android.provider.Settings;
import android.content.*;
import android.content.pm.*;
import java.io.IOException;
import java.util.*;

/** HOME identity and transport availability are read before any user-confirmed mutation. */
final class HomeController {
    static final class SwitchFailure extends IOException {
        final DesktopRoutePolicy.Result result;
        SwitchFailure(DesktopRoutePolicy.Result result,String message){super(message);this.result=result;}
    }
    static final int METADATA=Build.VERSION.SDK_INT>=24?PackageManager.MATCH_DISABLED_COMPONENTS|PackageManager.MATCH_UNINSTALLED_PACKAGES:PackageManager.GET_DISABLED_COMPONENTS|PackageManager.GET_UNINSTALLED_PACKAGES;
    static final class State {
        String actual="",original="",reason="默认桌面状态未确认",resolved="",commonResolved=null;
        final List<String> claimants=new ArrayList<>();
        boolean known,ownUsable,roleAvailable,connected;
        boolean isProxy(Context context){return known && new HomeProxy(context).isComponent(actual);}
        boolean isOwn(Context context){return BuildConfig.DECLARES_HOME && known && actual.equals(new ComponentName(context,HomeActivity.class).flattenToString());}
    }
    private final Context context;
    private final PackageManager pm;
    final SetupPresets presets;
    HomeController(Context context){this(context,SetupPresets.load(context));}
    HomeController(Context context,SetupPresets presets){this.context=context;pm=context.getPackageManager();this.presets=presets;}
    static final String COMMON_HOME="android.intent.category.COMMON_HOME";
    static Intent homeIntent(){return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);}
    static Intent launchIntent(Context context){
        ResolveInfo home=context.getPackageManager().resolveActivity(homeIntent(),PackageManager.MATCH_DEFAULT_ONLY);
        boolean nativeHome=home!=null && home.activityInfo!=null && context.getPackageName().equals(home.activityInfo.packageName);
        // Retained-stock and proxy routes must not replace the firmware's home process identity.
        return new Intent(context,HomeActivity.class).setAction(BuildConfig.DECLARES_HOME && !nativeHome?Intent.ACTION_VIEW:Intent.ACTION_MAIN)
                .addCategory(BuildConfig.DECLARES_HOME?Intent.CATEGORY_HOME:Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }
    private boolean ownEntryUsable(){
        if(BuildConfig.DECLARES_HOME)return component(new ComponentName(context,HomeActivity.class).flattenToString(),true);
        try{ActivityInfo info=pm.getActivityInfo(new ComponentName(context,HomeActivity.class),0);
            return info.exported && info.enabled && info.applicationInfo.enabled && AppAvailability.installed(pm,info.applicationInfo);
        }catch(PackageManager.NameNotFoundException|SecurityException failure){return false;}
    }
    boolean component(String flattened,boolean requireEnabled){
        ComponentName name=ComponentName.unflattenFromString(flattened);
        if(name==null || HomeGuardPolicy.placeholder(name.getPackageName(),name.getClassName()))return false;
        try{
            ActivityInfo activity=pm.getActivityInfo(name,METADATA);
            if(!activity.exported)return false;
            if(requireEnabled && (!activity.enabled || !activity.applicationInfo.enabled || !AppAvailability.installed(pm,activity.applicationInfo)))return false;
            for(ResolveInfo candidate:pm.queryIntentActivities(homeIntent().setPackage(name.getPackageName()),requireEnabled?0:METADATA))
                if(candidate.activityInfo!=null && name.equals(new ComponentName(candidate.activityInfo.packageName,candidate.activityInfo.name)))return true;
        }catch(PackageManager.NameNotFoundException|SecurityException ignored){}return false;
    }
    State inspect() throws Exception {
        State state=new State();state.ownUsable=ownEntryUsable();
        if(component(presets.home(),false))state.original=presets.home();
        if(state.original.isEmpty()){
            SetupStore store=new SetupStore(context);org.json.JSONObject takeover=store.get().optJSONObject("takeover");
            String saved=takeover==null?store.originalHome():takeover.optString("original");if(component(saved,false))state.original=saved;
        }
        state.roleAvailable=BuildConfig.DECLARES_HOME && requestIntent()!=null;
        state.connected=false;
        for(ResolveInfo candidate:pm.queryIntentActivities(homeIntent(),0))if(candidate.activityInfo!=null)
            state.claimants.add(new ComponentName(candidate.activityInfo.packageName,candidate.activityInfo.name).flattenToString());
        if(!state.known){
            ComponentName name=null;ResolveInfo resolved=pm.resolveActivity(homeIntent(),PackageManager.MATCH_DEFAULT_ONLY);if(resolved!=null && resolved.activityInfo!=null)name=new ComponentName(resolved.activityInfo.packageName,resolved.activityInfo.name);
            if(name!=null && component(name.flattenToString(),true)){state.actual=name.flattenToString();state.known=true;}
            if(name!=null)state.resolved=name.flattenToString();
        }
        // Our own filter matches on all devices. Only report a second route with vendor evidence.
        if(BuildConfig.DECLARES_HOME && commonHomeDevice(state.claimants)){
            ResolveInfo common=pm.resolveActivity(homeIntent().addCategory(COMMON_HOME),PackageManager.MATCH_DEFAULT_ONLY);
            state.commonResolved=common==null || common.activityInfo==null?""
                :new ComponentName(common.activityInfo.packageName,common.activityInfo.name).flattenToString();
        }
        if(state.known){
            String label="其他桌面";try{label=pm.getActivityInfo(ComponentName.unflattenFromString(state.actual),0).loadLabel(pm).toString();}catch(PackageManager.NameNotFoundException ignored){}
            state.reason=state.isProxy(context)?"系统 HOME 已指向 Quiet TV 中转助手":state.isOwn(context)?"系统 HOME 已指向 Quiet TV":"当前系统 HOME："+label;
        }
        String conflict=homeProblem(state.resolved);
        if(!conflict.isEmpty())state.reason=conflict;
        if(!state.ownUsable)state.reason="Quiet TV 启动组件不可用";
        return state;
    }
    private static boolean commonHomeDevice(List<String> candidates){
        for(String home:candidates)if(home.startsWith("com.cvte."))return true;
        return CommonHomeProperty.enabled;
    }
    private static final class CommonHomeProperty {
        private static final String flag=CoocaaHomeRoutes.read("ro.CVT_EN_COMMON_HOME_INTENT");
        static final boolean enabled="1".equals(flag) || "true".equalsIgnoreCase(flag);
    }
    static String parseComponent(String output){
        String component="";
        for(String line:output.split("\\r?\\n")){
            String value=line.trim();
            if(!value.matches("(?:android|[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+)/[A-Za-z0-9_.$]+"))continue;
            if(!component.isEmpty())return "";
            component=value;
        }
        return component;
    }
    static String parseSettingValue(String output){
        if(output==null)return "";
        for(String line:output.split("\\r?\\n")){
            String value=line.trim();
            if(value.isEmpty())continue;
            return "null".equalsIgnoreCase(value)?"":value;
        }
        return "";
    }
    static boolean validComponentString(String value){
        if(value==null)return false;
        String trimmed=value.trim();
        return !trimmed.startsWith("android/") && trimmed.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+/[A-Za-z0-9_.$]+");
    }
    private static String shellQuote(String value){return "'"+value.replace("'","'\\''")+"'";}
    static void applyTclBootLauncher(Context context,AdbController adb,SetupStore store) throws Exception {
        if(adb==null || !adb.connected() || adb.user!=0 || !TclStartup.vendor(Build.BRAND,Build.MANUFACTURER))return;
        adb.validateUser();
        String origComp,origMode="";
        try{
            origComp=parseSettingValue(adb.shell("settings get system boot_app_componentname"));
            origMode=parseSettingValue(adb.shell("settings get system boot_app_mode"));
        }catch(IOException unavailable){return;}
        String own=new ComponentName(context,HomeActivity.class).flattenToString();
        if(validComponentString(origComp) && !own.equals(origComp))store.tclBootBaseline(origMode,origComp);
        org.json.JSONObject tcl=store.tclBoot();
        if(tcl==null || !validComponentString(tcl.optString("originalComponent")))return;
        String recordedMode=tcl.optString("originalMode"),recordedComp=tcl.optString("originalComponent");
        adb.shell("settings put system boot_app_mode boot_launcher");
        adb.shell("settings put system boot_app_componentname "+shellQuote(own));
        String readMode=parseSettingValue(adb.shell("settings get system boot_app_mode"));
        String readComp=parseSettingValue(adb.shell("settings get system boot_app_componentname"));
        if(!"boot_launcher".equals(readMode) || !own.equals(readComp)){
            try{
                if(!recordedMode.isEmpty())adb.shell("settings put system boot_app_mode "+shellQuote(recordedMode));
                adb.shell("settings put system boot_app_componentname "+shellQuote(recordedComp));
            }catch(IOException ignored){}
            throw new IOException("TCL 开机进入设置写入校验失败，已尝试还原原厂值");
        }
        store.tclBootActive(true);
        TclStartup.configure(context,adb,store,false);
    }
    static boolean restoreTclBootLauncher(AdbController adb,SetupStore store) throws Exception {
        org.json.JSONObject tcl=store.tclBoot();
        if(tcl==null)return false;
        String origComp=tcl.optString("originalComponent"),origMode=tcl.optString("originalMode");
        if(!validComponentString(origComp))return false;
        adb.validateUser();
        adb.shell("settings put system boot_app_componentname "+shellQuote(origComp));
        if(!origMode.isEmpty())adb.shell("settings put system boot_app_mode "+shellQuote(origMode));
        String readComp=parseSettingValue(adb.shell("settings get system boot_app_componentname"));
        if(!origComp.equals(readComp))throw new IOException("TCL 开机进入设置未确认还原，请勿卸载 Quiet TV");
        store.tclBootActive(false);
        return true;
    }
    static final String RECOVERY_WARNING="Google TV 进入恢复页，请勿重启，先按记录恢复原桌面和设置向导。此固件需单独适配。";
    static boolean googleRecovery(String component){
        return component.startsWith(HomeTakeoverPlan.SETUP+"/") && component.endsWith(".RecoveryActivity");
    }
    static String homeProblem(String component){
        if(component.startsWith("android/"))return "系统尚未选定默认桌面，请在电视确认；不会自动禁用候选应用";
        if(googleRecovery(component))return RECOVERY_WARNING;
        if(component.startsWith("com.google.android.tungsten.setupwraith/"))return "Google TV 设置向导正在接管 HOME；当前固件需单独适配，不会自动禁用";
        return "";
    }
    List<Intent> requestIntents(){
        ArrayList<Intent> intents=new ArrayList<>();
        try{
            if(Build.VERSION.SDK_INT>=29){Intent role=Api29.request(context);if(role!=null && role.resolveActivity(pm)!=null)intents.add(role);}
            Intent homeSettings=new Intent(Settings.ACTION_HOME_SETTINGS);
            if(homeSettings.resolveActivity(pm)!=null)intents.add(homeSettings);
            if(Build.VERSION.SDK_INT>=24){
                Intent defaultApps=new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
                if(defaultApps.resolveActivity(pm)!=null)intents.add(defaultApps);
            }
        }catch(RuntimeException ignored){}
        return intents;
    }
    Intent requestIntent(){
        List<Intent> intents=requestIntents();
        return intents.isEmpty()?null:intents.get(0);
    }
    @android.annotation.TargetApi(29)
    private static final class Api29 {
        static Intent request(Context context){RoleManager roles=context.getSystemService(RoleManager.class);return roles!=null && roles.isRoleAvailable(RoleManager.ROLE_HOME)?roles.createRequestRoleIntent(RoleManager.ROLE_HOME):null;}
    }
    static String unavailableSwitchReason(boolean systemEntry,boolean connected,String command){
        if(!connected || !command.isEmpty())return "";
        return systemEntry?"当前固件未提供 ADB 桌面切换命令，请使用系统默认桌面设置"
            :"当前固件未提供默认桌面设置入口或 ADB 切换命令；可临时使用 Quiet TV，请保留原桌面";
    }
    Intent request(){if(!BuildConfig.DECLARES_HOME)throw new IllegalStateException("此兼容包不声明 HOME，请使用原桌面中转");Intent intent=requestIntent();if(intent==null)throw new IllegalStateException("系统默认桌面入口不可用");return intent;}
    void remember(State state) throws Exception {new SetupStore(context).baseline(state.known?state.actual:"",!state.original.isEmpty()?state.original:state.known && !state.isOwn(context) && !state.isProxy(context)?state.actual:"");}
}
