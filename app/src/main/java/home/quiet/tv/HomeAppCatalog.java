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
    private static volatile JSONObject cachedLauncherConfig;
    private static JSONObject launcherConfig(Context context){
        JSONObject current=cachedLauncherConfig;
        if(current!=null)return current;
        synchronized(HomeAppCatalog.class){
            if(cachedLauncherConfig!=null)return cachedLauncherConfig;
            try(InputStream input=context.getAssets().open("launcher.json");ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int n;while((n=input.read(buffer))!=-1)out.write(buffer,0,n);
                cachedLauncherConfig=new JSONObject(out.toString("UTF-8"));
                return cachedLauncherConfig;
            }catch(IOException|JSONException e){throw new IllegalStateException("Invalid bundled launcher configuration",e);}
        }
    }
    ArrayList<Entry> load(List<String> pinned,boolean hiddenApps){
        JSONObject config=launcherConfig(context);
        HashSet<String> hidden=new HashSet<>();JSONArray values=config.optJSONArray("hidden");
        if(values!=null)for(int i=0;i<values.length();i++)hidden.add(values.optString(i));
        PackageManager pm=context.getPackageManager();LinkedHashMap<String,ResolveInfo> choices=launchable();
        Set<String> childHidden=new ChildModeStore(context).hiddenPackages(choices.keySet()),ordinaryHidden=new HomeVisibilityStore(context).hiddenPackages();
        for(Iterator<String> ids=choices.keySet().iterator();ids.hasNext();){String id=ids.next();if(childHidden.contains(id) || ordinaryHidden.contains(id)!=hiddenApps || !hiddenApps&&hidden.contains(id)&&!pinned.contains(id))ids.remove();}
        ArrayList<Entry> result=new ArrayList<>();
        AppNameStore names=new AppNameStore(context);
        for(Map.Entry<String,ResolveInfo> choice:choices.entrySet())result.add(new Entry(choice.getKey(),names.display(choice.getKey(),choice.getValue().loadLabel(pm).toString()),choice.getValue()));
        Collator collator=Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
        Collections.sort(result,(a,b)->{int compared=collator.compare(a.label,b.label);return compared!=0?compared:a.id.compareTo(b.id);});
        boolean chinese=!"en".equals(config.optString("language","zh"));
        if(!hiddenApps){
            if(new DesktopSettingsStore(context).showWatchTv())result.add(0,new Entry(WATCH_TV,chinese?"看电视":"Watch TV",null));
        }
        return result;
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
                if(usable(pm,info.activityInfo,vendor) && !result.containsKey(info.activityInfo.packageName))result.put(info.activityInfo.packageName,info);
            }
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
        for(String id:pinned)if(available.contains(id)&&!result.contains(id))result.add(id);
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
