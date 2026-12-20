package home.quiet.tv;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** One-shot background warmup of thread-safe startup stores, catalog snapshot, and backdrop placeholder. */
final class HomeStartupWarmup {
    static final class StartupSnapshot {
        final HashMap<String,Long> updateTimes;
        final LinkedHashMap<String,ResolveInfo> launchable;
        final long capturedAtMs;
        StartupSnapshot(HashMap<String,Long> updateTimes,LinkedHashMap<String,ResolveInfo> launchable,long capturedAtMs){
            this.updateTimes=updateTimes;
            this.launchable=launchable;
            this.capturedAtMs=capturedAtMs;
        }
    }

    private static final long SNAPSHOT_MAX_AGE_MS=5000L;
    private static final long SNAPSHOT_WAIT_MS=1500L;
    private static final AtomicBoolean scheduled=new AtomicBoolean();
    private static final AtomicBoolean catalogInvalidated=new AtomicBoolean();
    private static final AtomicReference<FutureTask<StartupSnapshot>> pending=new AtomicReference<>();

    private HomeStartupWarmup(){}

    static void schedule(Context supplied){
        Context app=supplied.getApplicationContext();
        if(!HomeGuardState.unlocked(app) || !scheduled.compareAndSet(false,true))return;
        FutureTask<StartupSnapshot> task=new FutureTask<>(()->{
            if(catalogInvalidated.get()||!HomeGuardState.unlocked(app))return null;
            return readCatalog(app);
        });
        pending.set(task);
        Thread catalogWorker=new Thread(()->{
            Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE);
            task.run();
        },"quiet-home-catalog-warmup");
        catalogWorker.setDaemon(true);
        catalogWorker.start();
        Thread worker=new Thread(()->{
            Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE);
            run(app);
        },"quiet-home-warmup");
        worker.setDaemon(true);
        worker.start();
    }

    static void invalidateCatalogSnapshot(){
        catalogInvalidated.set(true);
        pending.set(null);
    }

    static StartupSnapshot catalog(Context context,boolean initial){
        FutureTask<StartupSnapshot> task=initial?pending.getAndSet(null):null;
        if(task!=null&&!catalogInvalidated.get()){
            try{
                StartupSnapshot snapshot=task.get(SNAPSHOT_WAIT_MS,TimeUnit.MILLISECONDS);
                if(snapshot!=null&&!catalogInvalidated.get()){
                    long age=SystemClock.uptimeMillis()-snapshot.capturedAtMs;
                    if(age>=0&&age<=SNAPSHOT_MAX_AGE_MS)return snapshot;
                }
            }catch(InterruptedException e){
                Thread.currentThread().interrupt();
            }catch(ExecutionException|TimeoutException e){
                DiagnosticLog.info("home.warmup.catalog_skipped",e.getClass().getSimpleName());
            }
        }
        return readCatalog(context);
    }

    private static StartupSnapshot readCatalog(Context context){
        LinkedHashMap<String,ResolveInfo> launchable=new HomeAppCatalog(context).launchable();
        HashMap<String,Long> updateTimes=new HashMap<>();
        // For small default lists buildApp already reads the few timestamps it needs.
        // Custom order also needs the complete set of installed (including hidden) apps.
        if(launchable.size()>32||new HomeOrderStore(context).custom()){
            try{
                for(PackageInfo info:context.getPackageManager().getInstalledPackages(0)){
                    if(info!=null&&info.packageName!=null)updateTimes.put(info.packageName,info.lastUpdateTime);
                }
            }catch(RuntimeException ignored){updateTimes.clear();}
        }
        return new StartupSnapshot(updateTimes,launchable,SystemClock.uptimeMillis());
    }

    private static void run(Context app){
        if(!HomeGuardState.unlocked(app))return;
        try{HomeAppCatalog.defaults(app);}
        catch(RuntimeException failure){DiagnosticLog.info("home.warmup.defaults_skipped",failure.getClass().getSimpleName());}
        // Queue preference reads before HOME waits for its first snapshot.
        for(String name:new String[]{"desktop-settings","dock","home-order","child-mode","boot-app","weather"})
            app.getSharedPreferences(name,Context.MODE_PRIVATE);
        try{SetupPresets.legacy(app);}
        catch(RuntimeException failure){DiagnosticLog.info("home.warmup.presets_skipped",failure.getClass().getSimpleName());}
        if(LegacyIconRecovery.supported()){
            try{LegacyIconRecovery.get(app).prepare();}
            catch(RuntimeException failure){DiagnosticLog.info("home.warmup.legacy_icons_skipped",failure.getClass().getSimpleName());}
        }
        try{
            WallpaperStore store=WallpaperStore.get(app);
            String id=store.currentId();
            if(WallpaperCatalog.DEFAULT.equals(id))return;
            DisplayMetrics screen=app.getResources().getDisplayMetrics();
            if(screen.widthPixels<=0 || screen.heightPixels<=0)return;
            String key=WallpaperBackdropCache.key(store,id,screen.widthPixels,screen.heightPixels);
            if(WallpaperBackdropCache.prepared(key)!=null)return;
            WallpaperBackdropCache.Picture cached=new WallpaperBackdropCache(app).read(key,GlassStyle.get(app).rendering());
            if(cached!=null)WallpaperBackdropCache.prepare(key,cached.image,cached.blur,false);
        }catch(RuntimeException|OutOfMemoryError failure){
            DiagnosticLog.info("home.warmup.wallpaper_skipped",failure.getClass().getSimpleName());
        }
    }
}
