package home.quiet.tv;

import home.quiet.proxy.ProxyContract;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** First setup never changes the stock package. A chooser is evidence of no fixed HOME,
 * not a launcher that can be restored or observed. */
final class DesktopFirstSetup {
    static final String RESOLVER="android/com.android.internal.app.ResolverActivity";
    private static final String PROMPT_DISMISSED="firstPromptDismissed";

    static boolean shouldPromptOnHome(boolean unlocked,boolean dismissed,boolean homeOwn,
                                      boolean guardConfigured,boolean guardPaused,
                                      boolean lockActive,boolean helperActive,boolean proxySelected){
        return unlocked&&!dismissed&&!homeOwn&&!guardConfigured&&!guardPaused
                &&!lockActive&&!helperActive&&!proxySelected;
    }

    static boolean shouldPromptOnHome(Context context){
        if(!HomeGuardState.unlocked(context))return false;
        HomeGuardState guard=new HomeGuardState(context,false);
        if(guard.preferences.getBoolean(PROMPT_DISMISSED,false))return false;
        try{
            HomeController.State home=new HomeController(context).inspect();
            boolean guardConfigured=guard.preferences.getBoolean("configured",false)
                    ||LegacyWindowHomeGuard.configured(context)
                    ||LegacyAdbHomeGuard.configured(context);
            boolean guardPaused="OFF".equals(guard.preferences.getString("mode","AUTO"));
            return shouldPromptOnHome(true,false,home.isOwn(context),guardConfigured,guardPaused,
                    new DesktopLock(context).enabled(),guard.helperActive(),new DesktopRoutes(context,false).proxySelected());
        }catch(Exception unavailable){
            return false;
        }
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    static void dismissHomePrompt(Context context){
        if(!HomeGuardState.unlocked(context))return;
        new HomeGuardState(context,false).preferences.edit().putBoolean(PROMPT_DISMISSED,true).commit();
    }

    static boolean isChooser(String component){
        return RESOLVER.equals(component)
                ||"android/com.android.internal.app.ChooserActivity".equals(component)
                ||"com.android.intentresolver/com.android.intentresolver.ChooserActivity".equals(component)
                ||"com.android.intentresolver/.ChooserActivity".equals(component);
    }

    static boolean chooser(HomeController.State home){
        return !home.known && isChooser(home.resolved);
    }

    static boolean systemAction(String id){
        return "setup-system".equals(id)||"setup-system-settings".equals(id);
    }

    static List<HomeGuardState.Candidate> candidates(Context context,HomeGuardState guard,HomeController.State home){
        List<HomeGuardState.Candidate> result=new ArrayList<>();
        HomeController controller=new HomeController(context);
        for(HomeGuardState.Candidate candidate:guard.candidates()){
            String name=candidate.component.flattenToString();
            if(controller.component(name,true) && !ProxyContract.isPackage(candidate.component.getPackageName())
                    && (chooser(home)||home.isOwn(context)||name.equals(home.actual)))result.add(candidate);
        }
        String preferred=guard.preferredPrivateHome();
        if(!preferred.isEmpty()){
            for(int i=0;i<result.size();i++){
                if(preferred.equals(result.get(i).component.flattenToString())){
                    if(i>0)result.add(0,result.remove(i));
                    break;
                }
            }
        }
        return result;
    }

    private static void add(JSONArray actions,String id,String title,String explanation,String original)throws Exception{
        actions.put(DesktopManagementState.action("setup-"+id,title,"",explanation,"setup").put("original",original));
    }

    static JSONObject options(Context context,HomeGuardState guard,HomeController.State home,String recorded,
                              boolean system,boolean connected,boolean writable)throws Exception{
        if(!HomeGuardState.unlocked(context)||!home.ownUsable||guard.helperActive()||home.isProxy(context)
                ||(!home.known&&!chooser(home))||!Build.FINGERPRINT.equals(guard.preferences.getString("firmware",Build.FINGERPRINT)))return null;
        boolean own=home.isOwn(context);
        JSONArray choices=new JSONArray();
        for(HomeGuardState.Candidate candidate:candidates(context,guard,home)){
            String name=candidate.component.flattenToString();
            PackageInfo pkg=context.getPackageManager().getPackageInfo(candidate.component.getPackageName(),0);
            choices.put(new JSONObject().put("component",name).put("label",candidate.label)
                    .put("version",Build.VERSION.SDK_INT>=28?pkg.getLongVersionCode():pkg.versionCode));
        }
        boolean systemFallback=MaintenanceHelpActivity.hasFallbackHomeSettings(context);
        boolean stockDisabled=choices.length()==0 && guard.hasDisabledSystemHome();
        return plan(home.resolved,own,recorded,choices,BuildConfig.DECLARES_HOME,system,systemFallback,connected,writable,stockDisabled,guard.preferredPrivateHome());
    }

    static JSONObject plan(String resolved,boolean own,String recorded,JSONArray choices,boolean declaresHome,
                           boolean system,boolean connected,boolean writable)throws Exception{
        return plan(resolved,own,recorded,choices,declaresHome,system,false,connected,writable,false,"");
    }

    static JSONObject plan(String resolved,boolean own,String recorded,JSONArray choices,boolean declaresHome,
                           boolean system,boolean systemFallback,boolean connected,boolean writable,boolean stockDisabled)throws Exception{
        return plan(resolved,own,recorded,choices,declaresHome,system,systemFallback,connected,writable,stockDisabled,"");
    }

    static JSONObject plan(String resolved,boolean own,String recorded,JSONArray choices,boolean declaresHome,
                           boolean system,boolean systemFallback,boolean connected,boolean writable,boolean stockDisabled,
                           String preferredPrivateHome)throws Exception{
        JSONArray actions=new JSONArray();
        String selected="",label="";
        boolean preferredInChoices=false;
        for(int i=0;i<choices.length();i++){
            JSONObject choice=choices.getJSONObject(i);
            String name=choice.getString("component");
            if(name.equals(preferredPrivateHome))preferredInChoices=true;
            if(name.equals(recorded)||recorded.isEmpty()&&name.equals(resolved)){
                selected=name;label=choice.getString("label");
            }
        }
        if(!recorded.isEmpty()&&selected.isEmpty())return null;
        boolean choose=selected.isEmpty()&&choices.length()>0;
        if(!own&&declaresHome&&(!choose||choices.length()==1)){
            String target=choose?choices.getJSONObject(0).getString("component"):selected;
            String note=choose?"记录 "+choices.getJSONObject(0).getString("label")+" 为电视原桌面。":
                    target.isEmpty()?(stockDisabled?"检测到电视原桌面已被禁用，请保留现状或先恢复原桌面。":"未识别到可恢复的原桌面，请保留现有桌面。"):"保留电视原桌面。";
            system=system||isChooser(resolved);
            if(system)add(actions,"system","设为默认桌面",note+"在电视系统中选择 Quiet TV，返回后核对结果。",target);
            if(systemFallback)add(actions,"system-settings","打开系统默认应用设置",note+"在电视的默认应用设置中选择 Quiet TV。返回后自动核对结果。",target);
            if(!target.isEmpty()&&(!connected||writable)){
                add(actions,connected?"adb":"connect",system?"通过 ADB 设置默认桌面":"设为默认桌面",
                        note+(connected?"通过已授权的本机 ADB 设置 Quiet TV，并读回系统默认桌面。":
                        "请在电视上允许本机 ADB 调试，连接后将自动设置并核对默认桌面。"),target);
            }
        }
        if(choose){
            for(int i=0;i<choices.length();i++){
                JSONObject c=choices.getJSONObject(i);
                String name=c.getString("component"),title=c.getString("label");
                add(actions,"original-"+i,"确认原桌面  "+title+(choices.length()>1?"  "+name:""),
                        "将 "+title+" 记录为电视原桌面，供守护和恢复使用。",name);
            }
        }
        JSONObject result=new JSONObject().put("resolved",resolved).put("chooser",isChooser(resolved))
                .put("recorded",recorded).put("original",selected).put("label",label).put("choices",choices)
                .put("actions",actions).put("connected",connected).put("writable",writable).put("stockDisabled",stockDisabled);
        if(preferredInChoices)result.put("preferredOriginal",preferredPrivateHome);
        return result.put("revision",PhoneSettingsState.revision(result));
    }
}
