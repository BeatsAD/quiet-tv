package home.quiet.tv;

import android.content.*;
import android.database.ContentObserver;
import android.os.*;
import android.provider.Settings;
import java.net.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Opt-in setting recovery, with one bounded boot probe. Never pairs or opens an ADB session. */
final class HomeGuardAdb {
    private static final ExecutorService worker=new ThreadPoolExecutor(0,1,5,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
    private static final AtomicBoolean pending=new AtomicBoolean(),again=new AtomicBoolean();
    private static final AdbRestoreLimit limit=new AdbRestoreLimit();
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static Runnable recheck;
    private static boolean watching,probed;
    private static String observedSettings;
    private static int observedSettingsEpoch=-1;
    static boolean supported(Context c){return legacy() || HomeGuardPolicy.supported(Build.MANUFACTURER,Build.BRAND,Build.VERSION.SDK_INT,BuildConfig.LEGACY_19);}
    private static boolean legacy(){return BuildConfig.LEGACY_19 && Build.VERSION.SDK_INT<21;}
    static boolean enabled(Context c){return new HomeGuardState(c,false).preferences.getBoolean("keepAdb",false);}
    static boolean portSupported(Context c){return HomeGuardPolicy.keepAdbPort(HomeGuardPolicy.xiaomiRecovery(Build.MANUFACTURER,Build.BRAND,Build.VERSION.SDK_INT,BuildConfig.LEGACY_19),Build.VERSION.SDK_INT,1);}
    static int port(Context c){return c.getSharedPreferences("adb",0).getInt("port",0);}
    @android.annotation.SuppressLint("ApplySharedPref")
    static boolean setPort(Context c,int port){return HomeGuardPolicy.keepAdbPort(portSupported(c),Build.VERSION.SDK_INT,port)
        && c.getSharedPreferences("adb",0).edit().putInt("port",port).commit();}
    // The opt-in/out must survive a firmware kill immediately after the click.
    @android.annotation.SuppressLint("ApplySharedPref")
    static boolean setEnabled(Context c,boolean enabled){
        if(enabled && (!supported(c) || legacy() && !HomeGuardRecovery.writeAllowed(c)))return false;
        boolean saved=new HomeGuardState(c).preferences.edit().putBoolean("keepAdb",enabled).commit();
        if(saved && !enabled)synchronized(limit){limit.reset();schedule(c,0);notifyStatus();}
        if(saved){if(legacy())LegacyAdbHomeGuard.updateBootReceiver(c);HomeGuardSync.refresh(c);if(enabled){watch(c);ensure(c,"user_enable");}observeSettings(c,"guard_preference");}return saved;
    }
    static void watch(Context c){
        if(!supported(c) || watching)return;
        Context app=c.getApplicationContext();
        try{
            app.getContentResolver().registerContentObserver(Build.VERSION.SDK_INT>=17?Api17.uri():Settings.Secure.getUriFor("adb_enabled"),false,new ContentObserver(new Handler(Looper.getMainLooper())){
                @Override public void onChange(boolean self){observeSettings(app,"adb_enabled_observer");ensure(app,"settings_observer");}
            });watching=true;
        }catch(SecurityException unavailable){DiagnosticLog.info("home_guard.adb.observer_unavailable","setting_observer_denied");}
        if(watching&&Build.VERSION.SDK_INT>=30)try{
            app.getContentResolver().registerContentObserver(Api17.wifiUri(),false,new ContentObserver(new Handler(Looper.getMainLooper())){
                @Override public void onChange(boolean self){observeSettings(app,"adb_wifi_enabled_observer");}
            });
        }catch(SecurityException unavailable){DiagnosticLog.info("adb.settings.observer_unavailable","setting=adb_wifi_enabled");}
        observeSettings(app,"watch_start");
        ensure(app,"watch_start");
    }
    static synchronized void observeSettings(Context c,String trigger){
        if(!DiagnosticLog.recording())return;
        int epoch=DiagnosticLog.recordingEpoch();
        if(observedSettingsEpoch!=epoch){observedSettingsEpoch=epoch;observedSettings=null;}
        int usb=-1,wifi=-1;
        try{usb=Build.VERSION.SDK_INT>=17?Api17.raw(c,"adb_enabled"):Settings.Secure.getInt(c.getContentResolver(),"adb_enabled",-1);}
        catch(SecurityException|IllegalStateException ignored){}
        if(Build.VERSION.SDK_INT>=30)try{wifi=Api17.raw(c,"adb_wifi_enabled");}
        catch(SecurityException|IllegalStateException ignored){}
        String paused="unknown";
        if(HomeGuardState.unlocked(c))try{paused=String.valueOf(c.getSharedPreferences("adb",0).getBoolean("managementPaused",false));}
        catch(IllegalStateException ignored){}
        String state="usb:"+flag(usb)+",wireless:"+flag(wifi)+",keep:"+enabled(c)+",managementPaused:"+paused;
        if(state.equals(observedSettings)&&!trigger.equals("screen_on"))return;
        DiagnosticLog.info("adb.settings.observed","trigger="+trigger+" before="+(observedSettings==null?"unknown":observedSettings)
            +" after="+state+" writer=unknown");
        observedSettings=state;
    }
    private static String flag(int value){return value==1?"1":value==0?"0":"unknown";}
    private static String flag(Boolean value){return value==null?"unknown":value?"1":"0_or_unset";}
    static boolean ready(Context c){return HomeGuardPolicy.keepAdbReady(supported(c),enabled(c),HomeGuardRecovery.writeAllowed(c));}
    static Boolean settingEnabled(Context c){try{return (Build.VERSION.SDK_INT>=17?Api17.read(c):Settings.Secure.getInt(c.getContentResolver(),"adb_enabled",0))==1;}catch(SecurityException unavailable){return null;}}
    private static boolean writeSetting(Context c,int value){return Build.VERSION.SDK_INT>=17?Api17.write(c,value):Settings.Secure.putInt(c.getContentResolver(),"adb_enabled",value);}
    @android.annotation.TargetApi(17)
    private static final class Api17 {
        static int read(Context c){return Settings.Global.getInt(c.getContentResolver(),"adb_enabled",0);}
        static int raw(Context c,String key){return Settings.Global.getInt(c.getContentResolver(),key,-1);}
        static boolean write(Context c,int value){return Settings.Global.putInt(c.getContentResolver(),"adb_enabled",value);}
        static android.net.Uri uri(){return Settings.Global.getUriFor("adb_enabled");}
        static android.net.Uri wifiUri(){return Settings.Global.getUriFor("adb_wifi_enabled");}
    }
    static org.json.JSONObject snapshot(Context c) throws org.json.JSONException {
        Boolean actual=settingEnabled(c);
        return new org.json.JSONObject().put("supported",supported(c)).put("selected",enabled(c)).put("ready",ready(c))
            .put("permissionGranted",HomeGuardRecovery.writeAllowed(c))
            .put("restoreLimited",limited(c)).put("settingEnabled",actual==null?org.json.JSONObject.NULL:actual).put("rebootVerified",false);
    }
    static boolean limited(Context c){return limit.limited && enabled(c);}
    static final String WARNING="系统调试开关反复关闭，已降低恢复频率。请检查电视的调试设置。";
    private static void notifyStatus(){
        ManagementAdb management=ManagementAdb.existing();
        if(management!=null)management.refreshStatus();
    }
    private static void schedule(Context c,long delay){
        if(recheck!=null)main.removeCallbacks(recheck);
        recheck=null;
        if(delay<=0)return;
        Context app=c.getApplicationContext();
        recheck=()->ensure(app,"restore_recheck");
        main.postDelayed(recheck,delay);
    }
    static String summary(Context c){return !enabled(c)?"未开启":!supported(c)?"当前档位不支持":!HomeGuardRecovery.writeAllowed(c)?"缺少写安全设置权限":limited(c)?WARNING:Boolean.TRUE.equals(settingEnabled(c))?"调试开关已开启，重启后连接待验证":"调试开关恢复未确认";}
    // Run the bounded settings write before a boot broadcast or setup reply completes.
    // The preference is device-protected; HOME pause and user unlock do not gate ADB recovery.
    static boolean restoreSetting(Context c){return restoreSetting(c,"direct");}
    private static boolean restoreSetting(Context c,String trigger){
        synchronized(limit){return restoreLocked(c,trigger);}
    }
    private static boolean restoreLocked(Context c,String trigger){
        if(!ready(c))return false;
        try{
            Boolean before=settingEnabled(c);
            long started=SystemClock.elapsedRealtime();
            boolean wasLimited=limit.limited;
            if(Boolean.TRUE.equals(before)){
                schedule(c,limit.enabled(started));
                if(wasLimited && !limit.limited){DiagnosticLog.info("home_guard.adb.stable","restore_limit=cleared");notifyStatus();}
                return true;
            }
            long delay=limit.delayBeforeWrite(started);
            if(!wasLimited && limit.limited){
                if(DiagnosticLog.recording())DiagnosticLog.info("home_guard.adb.limited","trigger="+trigger+" retryMs="+delay+" writer=unknown adbd="+DiagnosticDeviceSnapshot.adbService());
                notifyStatus();
            }
            if(delay>0){schedule(c,delay);return false;}
            boolean written=writeSetting(c,1);
            Boolean after=settingEnabled(c);
            boolean confirmed=Boolean.TRUE.equals(after);
            if(written || limit.limited)limit.wrote(started);
            if(limit.limited)schedule(c,confirmed?limit.enabled(SystemClock.elapsedRealtime()):AdbRestoreLimit.RETRY_MS);
            DiagnosticLog.info("home_guard.adb.restore","written="+written+" readback="+confirmed+" trigger="+trigger
                +" startedElapsedMs="+started+" before="+flag(before)+" requested=1 after="+flag(after));
            return written && confirmed;
        }catch(SecurityException|IllegalStateException failure){DiagnosticLog.error("home_guard.adb.restore_failed",failure);return false;}
    }
    static void ensure(Context c){ensure(c,"lifecycle");}
    static void ensure(Context c,String trigger){
        if(!ready(c))return;
        again.set(true);if(!pending.compareAndSet(false,true))return;
        Context app=c.getApplicationContext();worker.execute(()->{again.set(false);try{restore(app,trigger);}finally{pending.set(false);if(again.getAndSet(false))ensure(app,"coalesced");}});
    }
    private static void restore(Context c,String trigger){
        if(!ready(c))return;
        try{
            if(!restoreSetting(c,trigger))return;
            // An observed/configured TCP port is required; USB-only and modern wireless ADB stay alone.
            if(limit.limited || !portSupported(c) || !HomeGuardState.unlocked(c))return;
            int port=port(c);
            if(probed || Build.VERSION.SDK_INT>=30 || SystemClock.elapsedRealtime()>=HomeGuardPolicy.BOOT_WINDOW_MS || port<=0 || port>65535)return;
            probed=true;
            try(Socket socket=new Socket()){socket.connect(new InetSocketAddress("127.0.0.1",port),400);return;}
            catch(java.io.IOException closed){/* Configured port did not answer. */}
            if(!ready(c))return;
            if(!writeSetting(c,0))return;
            try{Thread.sleep(1000);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            finally{writeSetting(c,1);}
            DiagnosticLog.info("home_guard.adb.restart","attempted=true once_per_process=true");
        }catch(SecurityException failure){DiagnosticLog.error("home_guard.adb.restore_failed",failure);}
    }
}
