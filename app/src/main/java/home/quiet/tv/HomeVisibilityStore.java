package home.quiet.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.*;
import org.json.*;
import java.util.*;

/** Ordinary hiding is independent of parental rules; Dock membership changes atomically. */
final class HomeVisibilityStore {
    private final Context context;
    private final SharedPreferences preferences;
    HomeVisibilityStore(Context context){this.context=context;preferences=context.getSharedPreferences("dock",0);}
    String signature(){return preferences.getString("hidden-apps","{}");}
    static String hideProblem(String ownPkg,String pkg,boolean installed,boolean enabled,boolean launchable,boolean childHidden){
        if(pkg==null||pkg.isEmpty()||pkg.startsWith("quiet:"))return "桌面内置入口请在桌面设置中调整";
        if(pkg.equals(ownPkg)||"home.quiet.tv.test".equals(pkg))return "Quiet TV 与管理验证组件不可隐藏";
        if(childHidden)return "请先在儿童模式中恢复此应用";
        if(!installed||!enabled||!launchable)return "此应用当前未在桌面显示";
        return "";
    }
    static boolean canHide(String ownPkg,String pkg,boolean installed,boolean enabled,boolean launchable,boolean childHidden){
        return hideProblem(ownPkg,pkg,installed,enabled,launchable,childHidden).isEmpty();
    }
    String hideProblem(String pkg,boolean installed,boolean enabled,boolean launchable,boolean childHidden){
        return hideProblem(context.getPackageName(),pkg,installed,enabled,launchable,childHidden);
    }
    boolean canHide(String pkg,boolean installed,boolean enabled,boolean launchable,boolean childHidden){
        return canHide(context.getPackageName(),pkg,installed,enabled,launchable,childHidden);
    }
    String hideProblem(String pkg){
        if(pkg==null||pkg.isEmpty()||pkg.startsWith("quiet:")||pkg.equals(context.getPackageName())||"home.quiet.tv.test".equals(pkg)){
            return hideProblem(context.getPackageName(),pkg,false,false,false,false);
        }
        PackageManager pm=context.getPackageManager();
        boolean installed=false,enabled=false;
        try{
            ApplicationInfo info=pm.getApplicationInfo(pkg,0);
            installed=AppAvailability.installed(pm,info);
            enabled=info.enabled;
        }catch(PackageManager.NameNotFoundException|SecurityException ignored){
            return hideProblem(context.getPackageName(),pkg,false,false,false,false);
        }
        return hideProblem(context.getPackageName(),pkg,installed,enabled,new HomeAppCatalog(context).find(pkg)!=null,new ChildModeStore(context).hidden(pkg));
    }
    boolean canHide(String pkg){return hideProblem(pkg).isEmpty();}
    private JSONObject hidden(){try{return new JSONObject(signature());}catch(JSONException e){throw new IllegalStateException("无法读取隐藏应用",e);}}
    boolean hidden(String pkg){return hidden().has(pkg);}
    Set<String> hiddenPackages(){JSONObject values=hidden();Set<String> result=new HashSet<>();for(Iterator<String> ids=values.keys();ids.hasNext();)result.add(ids.next());return result;}
    boolean hide(String pkg){synchronized(DesktopSettingsStore.MUTATIONS){
        ArrayList<String> dock=new DockStore(context).load();JSONObject values=hidden();
        try{if(!values.has(pkg))values.put(pkg,dock.indexOf(pkg));}catch(JSONException e){throw new IllegalStateException(e);}
        dock.remove(pkg);return save(values,dock);
    }}
    boolean restore(String pkg){synchronized(DesktopSettingsStore.MUTATIONS){
        JSONObject values=hidden();if(!values.has(pkg))return true;
        ArrayList<String> dock=new DockStore(context).loadAvailable();int index=values.optInt(pkg,-1);values.remove(pkg);
        if(index>=0&&dock.size()<new DockStore(context).capacity()&&!dock.contains(pkg))dock.add(Math.min(index,dock.size()),pkg);
        return save(values,dock);
    }}
    boolean wasPinned(String pkg){return hidden().optInt(pkg,-1)>=0;}
    void remove(String pkg){JSONObject values=hidden();if(values.has(pkg)){values.remove(pkg);preferences.edit().putString("hidden-apps",values.toString()).apply();}}
    private boolean save(JSONObject hidden,List<String> dock){
        String oldHidden=signature(),oldDock=preferences.getString("packages","[]");
        if(preferences.edit().putString("hidden-apps",hidden.toString()).putString("packages",new JSONArray(dock).toString()).commit())return true;
        preferences.edit().putString("hidden-apps",oldHidden).putString("packages",oldDock).apply();return false;
    }
}
