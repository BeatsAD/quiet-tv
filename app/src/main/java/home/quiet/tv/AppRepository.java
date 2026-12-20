package home.quiet.tv;

import home.quiet.tv.core.QuietExecutors;

import android.content.Context;
import android.content.pm.*;
import android.graphics.drawable.Drawable;
import java.io.File;
import java.util.*;

/** PackageManager provides metadata; the connected shell is authoritative for current-user state. */
final class AppRepository {
    static final class App {
        String pkg,label,originalName,version="未知";
        long versionCode=-1,updatedAt=-1;
        ApplicationInfo applicationInfo;
        Drawable icon;
        boolean system,installed,enabled,recoverable,verified,metadataKnown,genericIcon;
        int enabledSetting=-1;
        long apkSizeBytes=-1;
        ShellCapabilities commands=ShellCapabilities.NONE;
        String state(){return !installed?(recoverable?"可恢复安装":"未安装"):enabled?"已启用":"已禁用";}
        String summary(){return (system?"预装应用":"用户应用")+"  "+state();}
        App copy(){App a=new App();a.pkg=pkg;a.label=label;a.originalName=originalName;a.version=version;a.versionCode=versionCode;a.updatedAt=updatedAt;a.applicationInfo=applicationInfo;a.icon=icon;a.system=system;a.installed=installed;a.enabled=enabled;a.recoverable=recoverable;a.verified=verified;a.metadataKnown=metadataKnown;a.genericIcon=genericIcon;a.enabledSetting=enabledSetting;a.apkSizeBytes=apkSizeBytes;a.commands=commands;return a;}
        boolean same(App a){return a!=null&&pkg.equals(a.pkg)&&label.equals(a.label)&&originalName.equals(a.originalName)&&version.equals(a.version)&&versionCode==a.versionCode&&updatedAt==a.updatedAt&&icon==a.icon&&system==a.system&&installed==a.installed&&enabled==a.enabled&&recoverable==a.recoverable&&verified==a.verified&&metadataKnown==a.metadataKnown&&genericIcon==a.genericIcon&&enabledSetting==a.enabledSetting&&apkSizeBytes==a.apkSizeBytes&&commands==a.commands;}
    }
    private final Context context;
    AppRepository(Context context){this.context=context.getApplicationContext();}
    private long apkSize(ApplicationInfo info){
        if(info.sourceDir==null)return -1;
        long size=new File(info.sourceDir).length();if(size<=0)return -1;
        if(android.os.Build.VERSION.SDK_INT>=21 && info.splitSourceDirs!=null)for(String path:info.splitSourceDirs){
            long splitSize=new File(path).length();if(splitSize<=0)return -1;size+=splitSize;
        }
        return size;
    }
    static Set<String> parsePackages(String output){
        LinkedHashSet<String> result=new LinkedHashSet<>();
        for(String line:output.split("\\r?\\n"))if(line.startsWith("package:")){
            String pkg=line.substring(8).trim();if(AppCoverStore.packageName(pkg)||pkg.equals("android"))result.add(pkg);
        }
        return result;
    }
    List<App> load() throws Exception {return load(null);}
    App find(String pkg) throws Exception {return find(null,pkg);}
    List<App> load(AdbController adb) throws Exception {return load(adb,Collections.emptyList(),true);}
    List<App> load(AdbController adb,List<App> previous) throws Exception {return load(adb,previous,true);}
    List<App> load(AdbController adb,List<App> previous,boolean loadIcons) throws Exception {
        PackageManager pm=context.getPackageManager();
        Map<String,App> cached=new HashMap<>();for(App app:previous)cached.put(app.pkg,app);
        Map<String,PackageInfo> metadata=new HashMap<>();
        for(PackageInfo info:pm.getInstalledPackages(HomeController.METADATA))metadata.put(info.packageName,info);
        boolean online=adb!=null && adb.connected();
        if(online)adb.validateUser();
        Set<String> all,installed=new HashSet<>(),disabled=new HashSet<>(),system=new HashSet<>();
        if(online){
            String user=" --user "+adb.user;
            all=parsePackages(adb.shell("pm list packages -u"+user));
            installed=parsePackages(adb.shell("pm list packages"+user));
            disabled=parsePackages(adb.shell("pm list packages -d"+user));
            system=parsePackages(adb.shell("pm list packages -s -u"+user));
            if(!all.contains(context.getPackageName()) || !installed.contains(context.getPackageName()))throw new java.io.IOException("应用列表查询不完整，未确认任何卸载结果");
        }else all=metadata.keySet();
        ArrayList<String> allList=new ArrayList<>(all);
        AppNameStore names=new AppNameStore(context);
        App[] built=new App[allList.size()];
        ShellCapabilities caps=online?adb.capabilities:ShellCapabilities.NONE;
        Set<String> userInstalled=installed,userDisabled=disabled,userSystem=system;
        QuietExecutors.forEachIndex(loadIcons||allList.size()<16?null:METADATA,allList.size(),idx->{
            String pkg=allList.get(idx);
            built[idx]=loadOne(pm,names,pkg,metadata.get(pkg),cached.get(pkg),loadIcons,online,caps,userInstalled,userDisabled,userSystem);
        });
        ArrayList<App> apps=new ArrayList<>(built.length);
        for(App app:built)if(app!=null)apps.add(app);
        if(online)adb.validateUser();
        sortAppsByLabel(apps);return apps;
    }
    private App loadOne(PackageManager pm,AppNameStore names,String pkg,PackageInfo info,App old,boolean loadIcons,boolean online,ShellCapabilities commands,Set<String> installed,Set<String> disabled,Set<String> system){
        App app=buildApp(pm,names,pkg,info,old,loadIcons,online,commands);
        if(online){app.installed=installed.contains(pkg);app.enabled=app.installed && !disabled.contains(pkg);app.system=system.contains(pkg);}
        // Only retained system APKs are candidates; operation always rechecks before install-existing.
        if(app.system && !app.installed && info!=null && info.applicationInfo!=null){String source=info.applicationInfo.sourceDir;app.recoverable=source!=null && new java.io.File(source).isFile();}
        return app;
    }
    private static void sortAppsByLabel(List<App> apps){
        if(apps.size()<2)return;
        java.text.Collator collator=java.text.Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
        final Map<App,java.text.CollationKey> keys=new IdentityHashMap<>(apps.size());
        for(App app:apps)keys.put(app,collator.getCollationKey(app.label));
        Collections.sort(apps,(a,b)->keys.get(a).compareTo(keys.get(b)));
    }
    private static final java.util.concurrent.ThreadPoolExecutor METADATA=QuietExecutors.foregroundPool("quiet-app-metadata");

    Drawable loadIcon(App app){
        if(app.icon!=null)return app.icon;
        PackageManager pm=context.getPackageManager();
        ApplicationInfo ai=app.applicationInfo;
        if(ai==null)try{ai=pm.getApplicationInfo(app.pkg,HomeController.METADATA);}catch(PackageManager.NameNotFoundException|SecurityException ignored){}
        if(ai!=null&&ai.icon!=0){
            Drawable loaded=ai.loadIcon(pm);
            if(loaded!=null)return loaded;
        }
        return new QuickControlIcon("app-window");
    }
    App find(AdbController adb,String pkg) throws Exception {
        if(pkg==null||pkg.isEmpty())return null;
        PackageManager pm=context.getPackageManager();
        PackageInfo info=null;
        try{info=pm.getPackageInfo(pkg,HomeController.METADATA);}catch(PackageManager.NameNotFoundException ignored){}
        boolean online=adb!=null&&adb.connected();
        if(!online){
            if(info==null||info.applicationInfo==null)return null;
            return buildApp(pm,new AppNameStore(context),pkg,info,null,false,false,null);
        }
        if(info==null||info.applicationInfo==null){
            for(App app:load(adb,Collections.emptyList(),false))if(app.pkg.equals(pkg)){
                AppPackageState state=AppPackageState.parse(adb.shell("dumpsys package "+pkg),adb.user);
                if(state.version!=app.versionCode || state.installed!=app.installed || state.enabled!=app.enabledSetting)throw new java.io.IOException("系统包状态与列表不一致，请刷新");
                return app;
            }
            return null;
        }
        adb.validateUser();
        App app=buildApp(pm,new AppNameStore(context),pkg,info,null,false,true,adb.capabilities);
        AppPackageState state=AppPackageState.parse(adb.shell("dumpsys package "+pkg),adb.user);
        if(state.version!=app.versionCode || state.enabled!=app.enabledSetting)throw new java.io.IOException("系统包状态与列表不一致，请刷新");
        app.installed=state.installed;
        app.enabled=state.installed && state.enabled!=2 && state.enabled!=3 && state.enabled!=4;
        if(app.system && !app.installed && info.applicationInfo.sourceDir!=null)app.recoverable=new java.io.File(info.applicationInfo.sourceDir).isFile();
        adb.validateUser();
        return app;
    }
    private App buildApp(PackageManager pm,AppNameStore names,String pkg,PackageInfo info,App old,boolean loadIcons,boolean verified,ShellCapabilities commands){
        App app=new App();app.pkg=pkg;app.label=pkg;app.verified=verified;if(verified&&commands!=null)app.commands=commands;
        if(info!=null&&info.applicationInfo!=null){
            ApplicationInfo ai=info.applicationInfo;app.applicationInfo=ai;app.updatedAt=info.lastUpdateTime;app.versionCode=android.os.Build.VERSION.SDK_INT>=28?info.getLongVersionCode():info.versionCode;
            boolean reusable=old!=null&&old.metadataKnown&&old.versionCode==app.versionCode&&old.updatedAt==app.updatedAt;
            app.label=reusable?old.originalName:ai.loadLabel(pm).toString();app.genericIcon=ai.icon==0;
            if(loadIcons)app.icon=reusable&&old.icon!=null?old.icon:app.genericIcon?new QuickControlIcon("app-window"):ai.loadIcon(pm);
            app.version=info.versionName==null?String.valueOf(app.versionCode):info.versionName;
            app.metadataKnown=true;app.apkSizeBytes=reusable?old.apkSizeBytes:apkSize(ai);
            app.system=(ai.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;app.installed=AppAvailability.installed(pm,ai);app.enabled=ai.enabled;
            try{app.enabledSetting=pm.getApplicationEnabledSetting(app.pkg);}catch(IllegalArgumentException ignored){}
            app.recoverable=app.system && !app.installed && ai.sourceDir!=null && new java.io.File(ai.sourceDir).isFile();
        }
        app.originalName=app.label;app.label=names.display(pkg,app.originalName);
        if(loadIcons&&app.icon==null){app.genericIcon=true;app.icon=new QuickControlIcon("app-window");}
        return app;
    }
}
