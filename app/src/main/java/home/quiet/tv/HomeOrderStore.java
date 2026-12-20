package home.quiet.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.*;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.*;

/** Only explicit saves change the user's order; unavailable entries retain their slots. */
final class HomeOrderStore {
    private static final Object LOCK=new Object();
    private final Context context;
    private final SharedPreferences preferences;
    HomeOrderStore(Context context){this.context=context;preferences=context.getSharedPreferences("home-order",0);}
    String signature(){return preferences.getString("packages","");}
    String displaySignature(){return signature()+(new DesktopSettingsStore(context).recentApps()?":recent:"+RecentApps.revision(context):"");}
    ArrayList<String> displayOrder(){return RecentApps.first(context,load());}
    boolean custom(){return preferences.contains("packages");}
    ArrayList<String> load(){
        synchronized(LOCK){
            if(!custom())return new ArrayList<>();
            Set<String> ids=new LinkedHashSet<>();
            try{JSONArray values=new JSONArray(signature());for(int i=0;i<values.length();i++)ids.add(values.getString(i));}
            catch(JSONException e){throw new IllegalStateException("Invalid saved home order",e);}
            ArrayList<String> result=new ArrayList<>(ids);
            ArrayList<String> unified=HomeAppCatalog.unifiedSettingsEntries(result);if(!unified.equals(result))preferences.edit().putString("packages",new JSONArray(unified).toString()).apply();return unified;
        }
    }
    ArrayList<String> order(List<String> defaults){
        return order(defaults,null);
    }
    ArrayList<String> order(List<String> defaults,Set<String> installedPackages){
        synchronized(LOCK){
            if(new DesktopSettingsStore(context).recentApps())return project(displayOrder(),defaults);
            if(!custom())return new ArrayList<>(defaults);
            ArrayList<String> saved=load(),known=new ArrayList<>(saved);
            AppFolderStore.State folders=null;
            for(Iterator<String> items=known.iterator();items.hasNext();){
                String id=items.next();
                if(AppFolderStore.isFolder(id)){
                    if(folders==null)folders=new AppFolderStore(context).read();
                    if(!folders.folders.containsKey(id))items.remove();
                    continue;
                }
                if(id.startsWith("quiet:"))continue;
                // The saved order may include an installation newer than the snapshot.
                if(installedPackages!=null&&installedPackages.contains(id))continue;
                try{if(!AppAvailability.installed(context.getPackageManager(),context.getPackageManager().getApplicationInfo(id,0)))items.remove();}
                catch(PackageManager.NameNotFoundException e){items.remove();}
                catch(SecurityException denied){/* Restricted visibility does not establish removal. */}
            }
            addNewEntries(known,defaults);
            // Remember newly visible apps so a later installation cannot sort ahead of them.
            if(!known.equals(saved))preferences.edit().putString("packages",new JSONArray(known).toString()).apply();
            return project(known,defaults);
        }
    }
    boolean save(List<String> visible,List<String> defaults,boolean reset){synchronized(DesktopSettingsStore.MUTATIONS){
        if(new DesktopSettingsStore(context).recentApps())return false;
        Set<String> ids=new HashSet<>(visible);
        if(visible.size()!=ids.size() || !ids.equals(new HashSet<>(defaults)))throw new IllegalArgumentException("Home order must contain every visible entry once");
        synchronized(LOCK){
            SharedPreferences.Editor editor=preferences.edit();
            String previous=signature();boolean wasCustom=custom();
            if(reset)editor.remove("packages");
            else editor.putString("packages",new JSONArray(merge(load(),visible)).toString());
            if(editor.commit()){DiagnosticLog.info("home.order.saved","reset="+reset+" count="+visible.size());return true;}
            DiagnosticLog.info("home.order.failed","preferences write failed");
            // A failed disk write still changes the SharedPreferences memory snapshot.
            SharedPreferences.Editor rollback=preferences.edit();if(wasCustom)rollback.putString("packages",previous);else rollback.remove("packages");rollback.apply();return false;
        }
    }}
    void remove(String id){
        RecentApps.remove(context,id);
        synchronized(LOCK){ArrayList<String> saved=load();if(saved.remove(id))preferences.edit().putString("packages",new JSONArray(saved).toString()).apply();}
    }
    static ArrayList<String> project(List<String> order,List<String> visible){
        Set<String> remaining=new HashSet<>(visible);
        ArrayList<String> result=new ArrayList<>(remaining.size());
        for(String id:order)if(remaining.remove(id))result.add(id);
        if(!remaining.isEmpty())for(String id:visible)if(remaining.remove(id))result.add(id);
        return result;
    }
    static void addNewEntries(List<String> known,List<String> defaults){
        Set<String> seen=new HashSet<>(known);
        for(String id:defaults)if(seen.add(id)){
            if(HomeAppCatalog.DESKTOP_SETTINGS.equals(id) && seen.contains(HomeAppCatalog.WALLPAPER))known.add(known.indexOf(HomeAppCatalog.WALLPAPER)+1,id);
            else known.add(id);
        }
    }
    static ArrayList<String> merge(List<String> saved,List<String> visible){
        Set<String> active=new HashSet<>(visible),hidden=new HashSet<>();ArrayList<String> result=new ArrayList<>();int next=0;
        for(String id:saved){if(active.contains(id)){if(next<visible.size())result.add(visible.get(next++));}else if(hidden.add(id))result.add(id);}
        while(next<visible.size())result.add(visible.get(next++));
        return result;
    }
    static int target(int index,int count,int columns,int dx,int dy){
        if(count<=0||columns<=0||index<0||index>=count)return index;
        long row=index/columns+(long)dy,column=index%columns+(long)dx;
        if(row<0 || row>(count-1)/columns || column<0 || column>=columns)return index;
        return (int)Math.min(row*columns+column,count-1);
    }
    static int moveTarget(int index,int count,int columns,int dx,int dy){
        if(count<=0)return index;
        return dy==0?(int)Math.max(0,Math.min(count-1,index+(long)dx)):target(index,count,columns,dx,dy);
    }
    static <T> void move(List<T> order,int from,int to){if(from!=to)order.add(to,order.remove(from));}
}
