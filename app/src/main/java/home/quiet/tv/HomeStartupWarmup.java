package home.quiet.tv;

import android.content.Context;
import android.os.Process;
import android.util.DisplayMetrics;
import java.util.concurrent.atomic.AtomicBoolean;

/** One-shot background warmup of thread-safe startup stores and the small backdrop placeholder. */
final class HomeStartupWarmup {
    private static final AtomicBoolean scheduled=new AtomicBoolean();

    private HomeStartupWarmup(){}

    static void schedule(Context supplied){
        Context app=supplied.getApplicationContext();
        if(!HomeGuardState.unlocked(app) || !scheduled.compareAndSet(false,true))return;
        Thread worker=new Thread(()->{
            Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE);
            run(app);
        },"quiet-home-warmup");
        worker.setDaemon(true);
        worker.start();
    }

    private static void run(Context app){
        if(!HomeGuardState.unlocked(app))return;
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
