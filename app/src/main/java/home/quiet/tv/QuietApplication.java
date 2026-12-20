package home.quiet.tv;

import android.app.*;
import android.content.*;
import android.os.*;
import home.quiet.tv.core.QuietMemory;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Process startup, rather than opening the export dialog, starts recording. */
public class QuietApplication extends Application {
    private static final QuietMemory.Trimmable DIAGNOSTIC_TRIM = DiagnosticLog::trim;
    private static final QuietMemory.Trimmable APP_LIST_TRIM = level -> AppListCache.trimMemory(level < 0 ? ComponentCallbacks2.TRIM_MEMORY_COMPLETE : level);
    private static final QuietMemory.Trimmable PREVIEW_TRIM = level -> {
        if (level < 0) PhoneSettingsPreview.clearCache();
        else PhoneSettingsPreview.trimMemory(level);
    };
    private static final QuietMemory.Trimmable SAVER_TRIM = level -> {
        if (level < 0) SaverLibrary.clearCache();
        else SaverLibrary.trimMemory(level);
    };
    private static final QuietMemory.Trimmable ICON_TRIM = level -> IconLibraryRepository.trimMemory(level < 0 ? ComponentCallbacks2.TRIM_MEMORY_COMPLETE : level);
    private static final AtomicBoolean tier2Started=new AtomicBoolean();
    private static volatile QuietApplication appInstance;
    private final Handler mainHandler=new Handler(Looper.getMainLooper());
    private final ExecutorService startupWorker=SerialWorker.daemon("quiet-app-startup",15);
    static void notifyHomeFirstDraw(Context context){
        QuietApplication app=appInstance;
        if(app!=null)app.scheduleTier2(0L);
        else if(context!=null){
            Context application=context.getApplicationContext();
            if(application instanceof QuietApplication)((QuietApplication)application).scheduleTier2(0L);
        }
    }
    private void scheduleTier2(long delayMs){
        if(tier2Started.get())return;
        Runnable task=()->{
            if(!tier2Started.compareAndSet(false,true))return;
            startupWorker.execute(()->{
                if(HomeGuardState.unlocked(this)){
                    KeySounds.prepare(this);
                    ManagementAdb.get(this).request("process_start");
                    PhoneSettingsSession.get(this).restore();
                    DesktopBackups.get(this).checkUpgradeCapture();
                }
                DesktopSwitch.get(this).checkLock();
            });
        };
        if(delayMs<=0L)mainHandler.post(task);
        else mainHandler.postDelayed(task,delayMs);
    }
    @Override public void onLowMemory(){super.onLowMemory();if(!playbackProcess())QuietMemory.dispatchLowMemory();}
    protected boolean playbackProcess(){
        // Do not start HOME recovery, ADB, or the shared log writer in the codec process.
        try(java.io.FileInputStream input=new java.io.FileInputStream("/proc/self/cmdline")){
            byte[] name=new byte[256];int count=input.read(name),end=0;
            while(end<count&&name[end]!=0)end++;
            return new String(name,0,end,"UTF-8").equals(getPackageName()+":wallpaper");
        }catch(java.io.IOException|SecurityException e){
            android.app.ActivityManager manager=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);
            java.util.List<android.app.ActivityManager.RunningAppProcessInfo> processes=manager==null?null:manager.getRunningAppProcesses();
            if(processes!=null)for(android.app.ActivityManager.RunningAppProcessInfo process:processes)
                if(process.pid==android.os.Process.myPid())return (getPackageName()+":wallpaper").equals(process.processName);
            return false;
        }
    }
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(!playbackProcess())QuietMemory.dispatchTrim(level);}
    @Override public void onCreate(){
        super.onCreate();if(playbackProcess())return;
        appInstance=this;
        QuietMemory.register(DIAGNOSTIC_TRIM);
        QuietMemory.register(APP_LIST_TRIM);
        QuietMemory.register(PREVIEW_TRIM);
        QuietMemory.register(SAVER_TRIM);
        QuietMemory.register(ICON_TRIM);
        DiagnosticLog.init(this);
        if(HomeGuardState.unlocked(this)){
            DesktopBackups.initializeFast(this);
            HomeStartupWarmup.schedule(this);
        }
        PowerTimerNotice timerNotice=new PowerTimerNotice(mainHandler);
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks(){
            public void onActivityCreated(Activity activity,Bundle state){DiagnosticLog.info("page.create",activity.getClass().getSimpleName());if(HomeGuardState.unlocked(activity)){KeyFeedback.attach(activity.getWindow().getDecorView());DesktopBackups.redirect(activity);}}
            public void onActivityResumed(Activity activity){if(DesktopBackups.resumed(activity))return;timerNotice.resume(activity);SettingsPageCapture.returned(activity);DiagnosticLog.info("page.resume",activity.getClass().getSimpleName());if(activity instanceof HomeActivity)HomeGuardService.homeResumed(((HomeActivity)activity).desktopInitialized());}
            public void onActivityPaused(Activity activity){timerNotice.pause(activity);DesktopBackups.paused(activity);DiagnosticLog.info("page.pause",activity.getClass().getSimpleName());if(activity instanceof HomeActivity)HomeGuardService.homeResumed(false);}
            public void onActivityStarted(Activity activity){}
            public void onActivityStopped(Activity activity){}
            public void onActivitySaveInstanceState(Activity activity,Bundle state){}
            public void onActivityDestroyed(Activity activity){}
        });
        startupWorker.execute(()->{
            BluetoothDiagnostics.init(this);
            SystemDiagnosticTimeline.init(this);
            if(HomeGuardState.unlocked(this)){
                new BootAppStore(this).processStarting();
                WeatherStore.initializeFallback(this);
                new DesktopRoutes(this).restoreAfterUpgrade();
            }
            BootHomeActivity.reconcile(this);
            HomeGuardRecovery.ensureBinding(this,"进程启动");
            HomeGuardSync.refresh(this);
            HomeGuardAdb.watch(this);
            LegacyAdbHomeGuard.refresh(this);
        });
        scheduleTier2(2500L);
        DesktopSwitch desktop=DesktopSwitch.get(this);
        BroadcastReceiver homeChange=new BroadcastReceiver(){
            @Override public void onReceive(Context context,Intent intent){desktop.checkLock();}
        };
        IntentFilter packages=new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        androidx.core.content.ContextCompat.registerReceiver(this,homeChange,packages,androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        androidx.core.content.ContextCompat.registerReceiver(this,homeChange,new IntentFilter("android.intent.action.ACTION_PREFERRED_ACTIVITY_CHANGED"),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        BroadcastReceiver screen=new BroadcastReceiver(){@Override public void onReceive(Context context,Intent intent){
            if(Intent.ACTION_SHUTDOWN.equals(intent.getAction())){PhonePowerReceiver.systemShuttingDown(context);return;}
            boolean screenOn=Intent.ACTION_SCREEN_ON.equals(intent.getAction());
            boolean screenOff=Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
            String trigger=screenOn?"screen_on":screenOff?"screen_off":"user_unlocked";
            DiagnosticLog.info("screen",intent.getAction()+" uptimeMs="+android.os.SystemClock.uptimeMillis()+" evidence=broadcast_received_not_panel");
            if(!screenOff)desktop.checkLock();
            if(screenOn)DiagnosticProbe.screenOn();
            if(screenOff)DiagnosticProbe.screenOff();
            HomeGuardAdb.observeSettings(context,trigger);
            HomeGuardWake.screen(context,intent.getAction());
            if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction())){if(HomeGuardState.unlocked(context))ManagementAdb.get(context).setScreenInteractive(false);HomeGuardRecovery.cancelHandover();KeySounds.stop();SettingsPageCapture.stopCurrent("screen_off");InputSourceObservation.stop("screen_off");SourcePairing pairing=SourcePairing.existing();if(pairing!=null)pairing.cancel("tv",true);}
            if(Intent.ACTION_USER_UNLOCKED.equals(intent.getAction())){WeatherStore.initializeFallback(context);DesktopBackups.initialize(context);KeySounds.prepare(context);HomeStartupWarmup.schedule(context);PhoneSettingsSession.get(context).restore();}
            if(!Intent.ACTION_SCREEN_OFF.equals(intent.getAction())){if(HomeGuardState.unlocked(context))ManagementAdb.get(context).setScreenInteractive(true);if(HomeGuardState.unlocked(context))new DesktopRoutes(context).restoreAfterUpgrade(true);BootHomeActivity.reconcile(context);}
            if(!screenOff){HomeGuardSync.refresh(context);HomeGuardAdb.ensure(context,trigger);HomeGuardRecovery.ensureBinding(context,"亮屏或解锁恢复");if(HomeGuardState.unlocked(context))ManagementAdb.get(context).request(trigger);}
        }};
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_ON);filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SHUTDOWN);
        if(android.os.Build.VERSION.SDK_INT>=24)filter.addAction(Intent.ACTION_USER_UNLOCKED);
        androidx.core.content.ContextCompat.registerReceiver(this,screen,filter,androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
    }
}
