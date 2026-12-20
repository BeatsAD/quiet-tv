package home.quiet.tv;

import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import java.util.*;

/** Device-local timestamps. Never overwrite the manual order or include history in backups. */
final class RecentApps {
    private static SharedPreferences history(Context c){return c.getSharedPreferences("recent-apps",0);}
    static long revision(Context c){return history(c).getLong(":revision",0);}
    static void opened(Context c,String pkg){
        if(new DesktopSettingsStore(c).recentApps())record(c,Collections.singletonMap(pkg,System.currentTimeMillis()));
    }
    static synchronized void remove(Context c,String pkg){
        if(history(c).contains(pkg))history(c).edit().remove(pkg).putLong(":revision",revision(c)+1).apply();
    }
    private static synchronized boolean record(Context c,Map<String,Long> times){
        SharedPreferences prefs=history(c);
        SharedPreferences.Editor edit=null;
        for(Map.Entry<String,Long> entry:times.entrySet()){
            if(entry.getValue()<=prefs.getLong(entry.getKey(),0))continue;
            if(edit==null)edit=prefs.edit();
            edit.putLong(entry.getKey(),entry.getValue());
        }
        if(edit==null)return false;
        edit.putLong(":revision",revision(c)+1).apply();
        return true;
    }
    static ArrayList<String> first(Context c,List<String> manual){
        return first(c,manual,new DesktopSettingsStore(c).recentApps());
    }
    static ArrayList<String> first(Context c,List<String> manual,boolean recent){
        if(!recent)return new ArrayList<>(manual);
        AppFolderStore.State folders=new AppFolderStore(c).read();
        Map<String,Long> times=new HashMap<>();
        for(Map.Entry<String,?> entry:history(c).getAll().entrySet()){
            String pkg=entry.getKey();
            if(pkg.startsWith(":"))continue;
            AppFolderStore.Folder folder=folders.enabled?folders.member(pkg):null;
            String id=folder==null?pkg:folder.id;
            long time=(Long)entry.getValue();
            if(!times.containsKey(id)||times.get(id)<time)times.put(id,time);
        }
        return ordered(manual,times);
    }
    static ArrayList<String> ordered(List<String> manual,Map<String,Long> times){
        LinkedHashSet<String> ids=new LinkedHashSet<>(manual);
        ids.addAll(times.keySet());
        ArrayList<String> result=new ArrayList<>(ids);
        Collections.sort(result,(a,b)->{
            Long left=times.get(a),right=times.get(b);
            return left==null?(right==null?0:1):right==null?-1:right.compareTo(left);
        });
        return result;
    }

    // Called on the catalog worker. No permission prompt or dependency on desktop guard.
    @android.annotation.TargetApi(21)
    static boolean importUsage(Context c){
        try{
            AppOpsManager ops=(AppOpsManager)c.getSystemService(Context.APP_OPS_SERVICE);
            if(ops==null||ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),c.getPackageName())!=AppOpsManager.MODE_ALLOWED)return false;
            UsageStatsManager manager=(UsageStatsManager)c.getSystemService(Context.USAGE_STATS_SERVICE);
            if(manager==null)return false;
            long now=System.currentTimeMillis();
            Map<String,UsageStats> usage=manager.queryAndAggregateUsageStats(now-7L*86400000,now);
            if(usage==null||usage.isEmpty())return false;
            Map<String,Long> times=new HashMap<>();
            for(String category:new String[]{Intent.CATEGORY_LAUNCHER,Intent.CATEGORY_LEANBACK_LAUNCHER}){
                for(ResolveInfo app:c.getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category),0)){
                    String pkg=app.activityInfo.packageName;
                    UsageStats stats=usage.get(pkg);
                    if(stats!=null&&!pkg.equals(c.getPackageName())&&stats.getLastTimeUsed()<=now)times.put(pkg,stats.getLastTimeUsed());
                }
            }
            return new DesktopSettingsStore(c).recentApps()&&record(c,times);
        }catch(SecurityException|IllegalStateException unavailable){return false;}
    }
}
