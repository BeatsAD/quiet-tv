package home.quiet.tv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.*;
import org.json.*;
import java.io.*;
import java.text.Collator;
import java.util.*;

/** The home and its editor must enumerate the same launchable packages and built-in entries. */
final class HomeAppCatalog {
    static final String WATCH_TV="quiet:watch-tv";
    static final String WALLPAPER="quiet:wallpapers",DESKTOP_SETTINGS="quiet:desktop-settings",MANAGEMENT="quiet:management";
    static final class Entry {
        final String id,label;final ResolveInfo info;
        Entry(String id,String label,ResolveInfo info){this.id=id;this.label=label;this.info=info;}
    }
    private final Context context;
    HomeAppCatalog(Context context){this.context=context;}
    ArrayList<Entry> desktop(List<String> pinned){
        AppFolderStore.State folders=new AppFolderStore(context).read();
        return folders.project(load(folders.catalogPins(pinned)));
    }
    ArrayList<Entry> load(List<String> pinned){
        return load(pinned,false);
    }
    ArrayList<DockStore.Candidate> initialDockCandidates(List<String> preferred){
        PackageManager pm=context.getPackageManager();
        HashSet<String> leanback=new HashSet<>();
        for(ResolveInfo info:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),0)){
            if(info.activityInfo!=null)leanback.add(info.activityInfo.packageName);
        }
        ArrayList<DockStore.Candidate> result=new ArrayList<>();
        for(Entry entry:load(preferred,false)){
            if(entry.info==null||entry.info.activityInfo==null)continue;
            boolean system=(entry.info.activityInfo.applicationInfo.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
            result.add(new DockStore.Candidate(entry.id,leanback.contains(entry.id),system));
        }
        return result;
    }
    /** Read once per installed APK. No activity references or mutable user settings. */
    static final class Defaults {
        final boolean chinese,fixedGreeting;
        final Set<String> hidden;
        private final JSONObject config;
        Defaults(JSONObject config){
            this.config=config;
            chinese=!"en".equals(config.optString("language","zh"));
            fixedGreeting="home".equals(config.optString("greeting"));
            Set<String> excluded=new HashSet<>();
            JSONArray values=config.optJSONArray("hidden");
            if(values!=null)for(int i=0;i<values.length();i++)excluded.add(values.optString(i));
            hidden=Collections.unmodifiableSet(excluded);
        }
        List<String> dock()throws JSONException{
            JSONArray values=config.getJSONArray("dock");
            List<String> preferred=new ArrayList<>();
            for(int i=0;i<values.length();i++)preferred.add(values.getString(i));
            return preferred;
        }
    }
    private static Defaults bundled;
    static synchronized Defaults defaults(Context context){
        if(bundled==null)try(InputStream input=context.getAssets().open("launcher.json")){
            bundled=new Defaults(new JSONObject(Charsets.readUtf8(input)));
        }catch(IOException|JSONException e){throw new IllegalStateException("Invalid bundled launcher configuration",e);}
        return bundled;
    }
    ArrayList<Entry> load(List<String> pinned,boolean hiddenApps){
        return load(pinned,hiddenApps,null);
    }
    ArrayList<Entry> load(List<String> pinned,boolean hiddenApps,LinkedHashMap<String,ResolveInfo> preloadedLaunchable){
        Defaults config=defaults(context);
        PackageManager pm=context.getPackageManager();
        LinkedHashMap<String,ResolveInfo> choices=preloadedLaunchable!=null?new LinkedHashMap<>(preloadedLaunchable):launchable();
        Set<String> childHidden=new ChildModeStore(context).hiddenPackages(choices.keySet()),ordinaryHidden=new HomeVisibilityStore(context).hiddenPackages();
        for(Iterator<String> ids=choices.keySet().iterator();ids.hasNext();){String id=ids.next();if(childHidden.contains(id) || ordinaryHidden.contains(id)!=hiddenApps || !hiddenApps&&config.hidden.contains(id)&&!pinned.contains(id))ids.remove();}
        ArrayList<Entry> result=new ArrayList<>(choices.size()+1);
        AppNameStore names=new AppNameStore(context);
        for(Map.Entry<String,ResolveInfo> choice:choices.entrySet())result.add(new Entry(choice.getKey(),names.display(choice.getKey(),choice.getValue().loadLabel(pm).toString()),choice.getValue()));
        sortEntriesByLabel(result);
        if(!hiddenApps){
            if(new DesktopSettingsStore(context).showWatchTv())result.add(0,new Entry(WATCH_TV,config.chinese?"看电视":"Watch TV",null));
        }
        return result;
    }
    static void sortEntriesByLabel(List<Entry> entries){
        if(entries.size()<2)return;
        Collator collator=Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
        final Map<Entry,java.text.CollationKey> keys=new IdentityHashMap<>(entries.size());
        for(Entry entry:entries)keys.put(entry,collator.getCollationKey(entry.label));
        Collections.sort(entries,(a,b)->{int compared=keys.get(a).compareTo(keys.get(b));return compared!=0?compared:a.id.compareTo(b.id);});
    }
    /** Replace the retired management entry once and retain the first saved position. */
    static ArrayList<String> unifiedSettingsEntries(List<String> entries){
        ArrayList<String> result=new ArrayList<>();
        for(String entry:entries){String id=MANAGEMENT.equals(entry)?DESKTOP_SETTINGS:entry;if(!DESKTOP_SETTINGS.equals(id)||!result.contains(id))result.add(id);}

        return result;
    }
    /** Same launchable apps for Home, its editor and the Dock; TV entries win. */
    LinkedHashMap<String,ResolveInfo> launchable(){
        return launchable(null);
    }
    ResolveInfo find(String pkg){return launchable(pkg).get(pkg);}
    private LinkedHashMap<String,ResolveInfo> launchable(String pkg){
        PackageManager pm=context.getPackageManager();LinkedHashMap<String,ResolveInfo> result=new LinkedHashMap<>();
        for(String category:new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER,"android.intent.category.APPSTORE_LAUNCHER"}){
            Intent query=new Intent(Intent.ACTION_MAIN).addCategory(category);if(pkg!=null)query.setPackage(pkg);
            for(ResolveInfo info:pm.queryIntentActivities(query,0)){
                boolean vendor="android.intent.category.APPSTORE_LAUNCHER".equals(category);
                if(info.activityInfo!=null && !result.containsKey(info.activityInfo.packageName) && usable(pm,info.activityInfo,vendor))result.put(info.activityInfo.packageName,info);
            }
            if(pkg!=null&&result.containsKey(pkg))return result;
        }
        // Firmware entries reported by Aerial; each must be an installed, callable system activity.
        String[] components={"com.xiaomi.mitv.mediaexplorer/com.xiaomi.mitv.mediaexplorer.NewScraperMainEntryActivity",
            "com.xiaomi.smarthome.tv/com.xiaomi.smarthome.tv.ui.MainActivity"};
        for(String value:components){
            android.content.ComponentName component=android.content.ComponentName.unflattenFromString(value);
            if(pkg!=null&&!pkg.equals(component.getPackageName()))continue;
            try{ActivityInfo activity=pm.getActivityInfo(component,0);
                if(usable(pm,activity,true) && !result.containsKey(activity.packageName)){ResolveInfo info=new ResolveInfo();info.activityInfo=activity;result.put(activity.packageName,info);}
            }catch(PackageManager.NameNotFoundException|SecurityException ignored){}
        }
        return result;
    }
    private boolean usable(PackageManager pm,ActivityInfo activity,boolean systemOnly){
        if(activity==null || !activity.exported || activity.packageName.equals(context.getPackageName())
                || systemOnly && (activity.applicationInfo.flags&ApplicationInfo.FLAG_SYSTEM)==0)return false;
        int app=pm.getApplicationEnabledSetting(activity.packageName);
        int component=pm.getComponentEnabledSetting(new android.content.ComponentName(activity.packageName,activity.name));
        return (app==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT?activity.applicationInfo.enabled:app==PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            && (component==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT?activity.enabled:component==PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            && (activity.permission==null || pm.checkPermission(activity.permission,context.getPackageName())==PackageManager.PERMISSION_GRANTED);
    }
    /** Project saved positions onto the same available entries used to draw HOME. */
    static ArrayList<String> pinnedIds(List<Entry> entries,List<String> pinned){
        HashSet<String> available=new HashSet<>();for(Entry entry:entries)available.add(entry.id);
        ArrayList<String> result=new ArrayList<>();
        for(String id:pinned)if(available.remove(id))result.add(id);
        return result;
    }
    static ArrayList<String> gridIds(List<Entry> entries){
        ArrayList<String> ids=new ArrayList<>();for(Entry entry:entries)ids.add(entry.id);return ids;
    }
    /** Filter the displayed Dock only; keep the complete saved grid order intact. */
    static ArrayList<String> gridIds(List<String> ordered,List<String> pinned,int dockLimit,boolean homeApps,boolean hideHomeApps){
        ArrayList<String> ids=new ArrayList<>(ordered);
        if(homeApps&&hideHomeApps){
            int displayed=0;
            for(String id:pinned)if(ids.remove(id)&&++displayed>=dockLimit)break;
        }
        return ids;
    }
}
