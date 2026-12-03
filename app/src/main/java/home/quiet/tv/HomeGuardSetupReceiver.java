package home.quiet.tv;

import android.app.Activity;
import android.content.*;
import android.os.Build;
import android.provider.Settings;
import org.json.JSONObject;

/** Explicit, permission-protected computer setup; never changes the system HOME or stock apps. */
public final class HomeGuardSetupReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        setResultCode(Activity.RESULT_CANCELED);
        if(intent==null || !(context.getPackageName()+".CONFIGURE_HOME_GUARD").equals(intent.getAction()))return;
        HomeGuardState state=new HomeGuardState(context,false);
        try{
            if(intent.getIntExtra("user",-1)!=android.os.Process.myUid()/100000)throw new IllegalStateException("目标用户不一致");
            if(BuildConfig.LEGACY_19 && Build.VERSION.SDK_INT<21){legacyAdb(context,intent);return;}
            if(intent.getBooleanExtra("inspect",false)){
                org.json.JSONArray candidates=new org.json.JSONArray();
                for(HomeGuardState.Candidate candidate:state.candidates())candidates.put(candidate.component.flattenToString());
                android.content.pm.ResolveInfo resolved=context.getPackageManager().resolveActivity(HomeController.homeIntent(),android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
                String resolvedHome=resolved==null || resolved.activityInfo==null?"":new ComponentName(resolved.activityInfo.packageName,resolved.activityInfo.name).flattenToString();
                setResultData(new JSONObject().put("schemaVersion",1).put("package",context.getPackageName())
                    .put("supported",state.supported()).put("selected",state.selected()).put("candidates",candidates).put("resolvedHome",resolvedHome)
                    .put("directHomeAvailable",state.directHomeAvailable()).put("directHomeConfigured",state.directHomeConfigured())
                    .put("nativeObserverSupported",true).put("nativeObserverAvailable",state.nativeObserverAvailable())
                    .put("nativeObserverConfigured",state.nativeObserverConfigured()).put("paused","OFF".equals(state.preferences.getString("mode","AUTO")))
                    .put("usageRequired",HomeGuardService.usageRequired(context)).put("accessibilityAllowed",state.serviceEnabled())
                    .put("homeEventUsageSupported",state.supported())
                    .put("patchwallRecoverySupported",true)
                    .put("accessibilityBound",HomeGuardService.connected()).put("physicalHomeVerified",false)
                    .put("permissions",HomeGuardRecovery.permissions(context))
                    .put("configurationProblem",HomeGuardRecovery.configurationProblem(context))
                    .put("adbOnlySupported",true).put("adb",HomeGuardAdb.snapshot(context))
                    .put("adbPortSupported",HomeGuardAdb.portSupported(context)).put("adbPort",HomeGuardAdb.port(context)).toString());
                setResultCode(Activity.RESULT_OK);return;
            }
            if(!state.supported() || !HomeGuardState.unlocked(context))throw new IllegalStateException("系统档位不支持或尚未解锁");
            int adbPort=intent.getIntExtra("adb_port",0);
            if(intent.hasExtra("adb_port") && (!intent.getBooleanExtra("keep_adb",false)
                    || !HomeGuardPolicy.keepAdbPort(HomeGuardAdb.portSupported(context),Build.VERSION.SDK_INT,adbPort)))
                throw new IllegalStateException("仅在明确保持 ADB 时保存已确认的传统 TCP 端口");
            state=new HomeGuardState(context);
            if(intent.getBooleanExtra("pause",false)){
                state.pause("电脑暂停中转");setResultData(new DesktopRoutes(context).snapshot().toString());if(!state.preferences.getBoolean("proxyPausePending",false))setResultCode(Activity.RESULT_OK);return;
            }
            if(!HomeGuardRecovery.writeAllowed(context))throw new IllegalStateException("请先通过电脑授予写安全设置权限");
            if(intent.getBooleanExtra("adb_only",false)){
                if(!intent.hasExtra("keep_adb") || intent.getBooleanExtra("enable",false) || intent.hasExtra("home") || intent.hasExtra("direct_home") || intent.hasExtra("native_observer"))
                    throw new IllegalStateException("独立 ADB 配置不能同时修改桌面路线");
                if(intent.hasExtra("adb_port") && !HomeGuardAdb.setPort(context,adbPort))throw new IllegalStateException("ADB 恢复端口未保存");
                boolean keep=intent.getBooleanExtra("keep_adb",false);
                if(!HomeGuardAdb.setEnabled(context,keep))throw new IllegalStateException("调试恢复选项未保存");
                boolean restored=!keep || HomeGuardAdb.restoreSetting(context);
                setResultData(new JSONObject().put("keepAdb",HomeGuardAdb.enabled(context)).put("adb",HomeGuardAdb.snapshot(context))
                    .put("adbPortSupported",HomeGuardAdb.portSupported(context)).put("adbPort",HomeGuardAdb.port(context)).toString());
                if(restored)setResultCode(Activity.RESULT_OK);
                return;
            }
            if(!intent.getBooleanExtra("enable",false))throw new IllegalStateException("未明确请求启用守护");
            boolean direct=intent.getBooleanExtra("direct_home",false);
            boolean nativeObserver=intent.getBooleanExtra("native_observer",false);
            if("OFF".equals(state.preferences.getString("mode","AUTO")) && !intent.getBooleanExtra("resume",false))throw new IllegalStateException("守护已暂停，需要明确恢复");
            if(nativeObserver && (direct || !state.nativeObserverAvailable()))throw new IllegalStateException("当前路线不适用直接 HOME 原桌面观察");
            String home=intent.getStringExtra("home");
            if(direct){
                if(home!=null || !state.directHomeAvailable())throw new IllegalStateException("当前设备或系统 HOME 不适用直接按键补偿");
            }else{
                // Original-window observation still requires a real, installed stock HOME.
                if(home!=null){
                    ComponentName selected=ComponentName.unflattenFromString(home);boolean found=false;
                    for(HomeGuardState.Candidate candidate:state.candidates())if(candidate.component.equals(selected)){found=true;break;}
                    if(!found)throw new IllegalStateException("原主页不是本机有效候选");
                    state.select(selected);
                }else state.configure();
                if(!state.validSelection())throw new IllegalStateException("请在电视选择原桌面，或指定本机检测到的 home 组件");
                if(state.helperActive())throw new IllegalStateException("请先暂停独立中转助手");
            }
            if(intent.hasExtra("match_package"))state.preferences.edit().putBoolean("matchPackage",intent.getBooleanExtra("match_package",false)).apply();
            if(intent.hasExtra("adb_port") && !HomeGuardAdb.setPort(context,adbPort))throw new IllegalStateException("ADB 恢复端口未保存");
            if(direct){state.preferences.edit().putString("mode","AUTO").apply();new DesktopRoutes(context).direct();}
            else if(nativeObserver)new DesktopRoutes(context).nativeObserver();
            else state.enable();
            HomeGuardRecovery.configureGranted(context);
            if(intent.hasExtra("keep_adb") && !HomeGuardAdb.setEnabled(context,intent.getBooleanExtra("keep_adb",false)))throw new IllegalStateException("调试恢复选项未保存");
            String problem=HomeGuardRecovery.configurationProblem(context);
            if(intent.getBooleanExtra("keep_adb",false) && !HomeGuardAdb.restoreSetting(context))problem="ADB 调试开关恢复未确认";
            JSONObject result=new JSONObject();
            result.put("configured",problem.isEmpty());result.put("enabled",state.enabled());
            result.put("physicalHomeVerified",false);result.put("directHomeConfigured",state.directHomeConfigured());
            result.put("nativeObserverConfigured",state.nativeObserverConfigured());
            result.put("accessibilityAllowed",state.serviceEnabled());result.put("accessibilityBound",HomeGuardService.connected());
            result.put("usageRequired",HomeGuardService.usageRequired(context));result.put("usageAllowed",HomeGuardService.usageAllowed(context));
            result.put("notificationSupported",HomeGuardRecovery.notificationSupported(context));
            result.put("syncRecoveryReady",HomeGuardSync.ready(context));
            result.put("notificationAllowed",HomeGuardRecovery.notificationAllowed(context));result.put("notificationBound",HomeGuardRevivalListener.connected());
            result.put("syncSupported",HomeGuardSync.supported(context));result.put("syncReady",HomeGuardSync.ready(context));result.put("syncStatus",HomeGuardSync.summary(context));result.put("keepAdb",HomeGuardAdb.enabled(context));
            result.put("adbPortSupported",HomeGuardAdb.portSupported(context));result.put("adbPort",HomeGuardAdb.port(context));
            result.put("adb",HomeGuardAdb.snapshot(context));
            result.put("overlayAllowed",Build.VERSION.SDK_INT<23 || Settings.canDrawOverlays(context));
            result.put("problem",problem);
            result.put("permissions",HomeGuardRecovery.permissions(context));
            result.put("desktopRoutes",new DesktopRoutes(context).snapshot());setResultData(result.toString());
            if(problem.isEmpty())setResultCode(Activity.RESULT_OK);
            DiagnosticLog.info("home_guard.computer_setup",problem.isEmpty()?"权限已配置，接管待验证":"部分权限未配置");
        }catch(Exception failure){setResultData("配置未完成："+failure.getMessage());}
    }
    // The legacy receiver exposes only the independent ADB setting path, never modern HOME APIs.
    private void legacyAdb(Context context,Intent intent)throws Exception {
        if(!intent.getBooleanExtra("inspect",false)){
            if(!intent.getBooleanExtra("adb_only",false) || !intent.hasExtra("keep_adb")
                    || intent.hasExtra("adb_port") || intent.hasExtra("home") || intent.hasExtra("direct_home")
                    || intent.hasExtra("native_observer") || intent.hasExtra("enable") || intent.hasExtra("pause") || intent.hasExtra("resume"))
                throw new IllegalStateException("安卓4仅支持独立恢复调试开关，不支持修改桌面路线或恢复端口");
            if(!HomeGuardAdb.setEnabled(context,intent.getBooleanExtra("keep_adb",false)))
                throw new IllegalStateException("需要系统实际授予写安全设置权限；普通 ADB 连接不等于拥有此权限");
        }
        boolean restored=!HomeGuardAdb.enabled(context) || intent.getBooleanExtra("inspect",false) || HomeGuardAdb.restoreSetting(context);
        setResultData(new JSONObject().put("schemaVersion",1).put("package",context.getPackageName())
                .put("supported",false).put("adbOnlySupported",HomeGuardAdb.supported(context))
                .put("keepAdb",HomeGuardAdb.enabled(context)).put("adb",HomeGuardAdb.snapshot(context))
                .put("adbPortSupported",false).put("physicalHomeVerified",false).toString());
        if(restored)setResultCode(Activity.RESULT_OK);
    }

}
