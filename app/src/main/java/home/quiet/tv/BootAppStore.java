package home.quiet.tv;

import android.content.*;
import android.content.pm.ResolveInfo;
import android.net.*;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import java.io.*;

/** One foreground attempt per boot or observed wake, durable across process recreation. */
final class BootAppStore {
    static final String TAG="QuietTVBootApp";
    static final long WAKE_WINDOW_MS=10000;
    static final long NETWORK_WAIT_TIMEOUT_MS=15000;
    static final long NETWORK_SETTLE_MS=1500;
    static final long DEFERRED_WAKE_MAX_MS=WAKE_WINDOW_MS+NETWORK_WAIT_TIMEOUT_MS+15000;
    static final int[] DELAY_OPTIONS={0,3,5,10};
    static final String HDMI="quiet:hdmi";
    private static final String WAKE_MARKER="autostart-wake";
    static final class Pending {
        static final Pending EMPTY=new Pending("",false,false,false,0);
        final String target;
        final boolean cover,reboot,wake;
        final long wakeGeneration;
        Pending(String target,boolean cover,boolean reboot,boolean wake,long wakeGeneration){
            this.target=target;this.cover=cover;this.reboot=reboot;this.wake=wake;this.wakeGeneration=wakeGeneration;
        }
        boolean empty(){return target.isEmpty();}
    }
    private final Context context;
    private final SharedPreferences preferences;
    BootAppStore(Context context){this.context=context;preferences=context.getSharedPreferences("boot-app",0);}
    String target(){return preferences.getString("package","");}
    String label(){return hdmiBoot()?watchLabel():new AppNameStore(context).display(target(),systemLabel());}
    private String systemLabel(){try{return context.getPackageManager().getApplicationInfo(target(),0).loadLabel(context.getPackageManager()).toString();}catch(android.content.pm.PackageManager.NameNotFoundException e){return preferences.getString("label",target());}}
    boolean hdmiBoot(){return preferences.getBoolean("hdmi-boot",false);}
    boolean enabled(){return hdmiBoot()||!target().isEmpty();}
    boolean appBoot(){return !hdmiBoot()&&!target().isEmpty();}
    boolean wakeEnabled(){return preferences.getBoolean("wake-enabled",true);}
    void wakeEnabled(boolean enabled) throws IOException {synchronized(BootAppStore.class){
        SharedPreferences.Editor editor=preferences.edit().putBoolean("wake-enabled",enabled);
        if(!enabled)editor.putBoolean("sleeping",false).putLong("wake-at",-1)
            .putLong("handled-wake",preferences.getLong("wake-generation",0));
        commit(preferences,editor);
        if(!enabled)deleteWakeMarker();
    }}
    boolean waitNetwork(){return preferences.getBoolean("wait-network",true);}
    int delaySeconds(){return normalizeDelay(preferences.getInt("delay-seconds",0));}
    void waitNetwork(boolean enabled) throws IOException {synchronized(BootAppStore.class){
        commit(preferences,preferences.edit().putBoolean("wait-network",enabled));
    }}
    void delaySeconds(int seconds) throws IOException {synchronized(BootAppStore.class){
        if(!validDelay(seconds))throw new IOException("启动延迟设置无效");
        commit(preferences,preferences.edit().putInt("delay-seconds",seconds));
    }}
    static boolean validDelay(int seconds){
        for(int option:DELAY_OPTIONS)if(option==seconds)return true;
        return false;
    }
    static int normalizeDelay(int seconds){return validDelay(seconds)?seconds:0;}
    static int nextDelay(int seconds){
        for(int i=0;i<DELAY_OPTIONS.length;i++)if(DELAY_OPTIONS[i]==seconds)return DELAY_OPTIONS[(i+1)%DELAY_OPTIONS.length];
        return DELAY_OPTIONS[0];
    }
    static String delayLabel(int seconds,boolean chinese){
        int value=normalizeDelay(seconds);
        if(value==0)return chinese?"立即":"Immediate";
        return chinese?value+" 秒":value+" s";
    }
    String policySummary(boolean chinese){
        boolean wait=waitNetwork();int delay=delaySeconds();
        if(wait&&delay>0)return chinese?"等待联网  延迟 "+delay+" 秒":"Wait network  Delay "+delay+" s";
        if(wait)return chinese?"等待联网后启动":"Wait for network";
        if(delay>0)return chinese?"延迟 "+delay+" 秒启动":"Delay "+delay+" s";
        return chinese?"立即启动":"Start immediately";
    }
    static boolean networkReady(Context context){
        ConnectivityManager cm=(ConnectivityManager)context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        if(cm==null)return false;
        if(Build.VERSION.SDK_INT>=23)return Api23Network.connected(cm);
        NetworkInfo active=cm.getActiveNetworkInfo();
        return active!=null && active.isConnected();
    }
    @android.annotation.TargetApi(23)
    private static final class Api23Network {
        static boolean connected(ConnectivityManager cm){
            Network active=cm.getActiveNetwork();
            NetworkCapabilities nc=active==null?null:cm.getNetworkCapabilities(active);
            if(nc==null || !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))return false;
            return nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                || nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                || nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        }
    }
    String watchTarget(){return preferences.getString("watch-hdmi","");}
    String watchLabel(){return preferences.getString("watch-label","HDMI");}
    String watchRevision(){return watchTarget();}
    boolean tested(){return !watchTarget().isEmpty()&&watchTarget().equals(preferences.getString("tested-hdmi",""));}
    String pendingTest(){return preferences.getString("test-hdmi","");}
    void testDispatched(String target) throws IOException {if(!target.isEmpty()&&!target.equals(watchTarget()))throw new IOException("目标已变化，请重新测试");save(preferences.edit().putString("test-hdmi",target).remove("tested-hdmi").putBoolean("hdmi-boot",false));}
    void confirmTest(boolean passed) throws IOException {
        String pending=pendingTest();if(pending.isEmpty()||!pending.equals(watchTarget()))throw new IOException("请先测试当前 HDMI");
        SharedPreferences.Editor editor=preferences.edit().remove("test-hdmi");
        if(passed)editor.putString("tested-hdmi",pending);else editor.remove("tested-hdmi").putBoolean("hdmi-boot",false);
        save(editor);
    }
    void hdmiBoot(boolean enabled) throws IOException {synchronized(BootAppStore.class){
        String boot=bootId();if(enabled&&(!tested()||boot.isEmpty()))throw new IOException("请先测试 HDMI 并确认画面和声音");
        SharedPreferences.Editor editor=preferences.edit().putBoolean("hdmi-boot",enabled).putString("handled-boot",boot);
        if(enabled)editor.putString("package","").putBoolean("sleeping",false).putLong("wake-at",-1);
        save(editor);
    }}
    private void save(SharedPreferences.Editor editor) throws IOException {
        editor.putBoolean("cover-pending",false).putBoolean("cover-armed",false).putBoolean("cover-stopped",true);
        commit(preferences,editor);
    }
    static void commit(SharedPreferences preferences,SharedPreferences.Editor editor) throws IOException {
        java.util.Map<String,?> before=preferences.getAll();
        if(editor.commit())return;
        SharedPreferences.Editor rollback=preferences.edit();
        // Restore only this store's snapshot after a failed commit changes its memory map.
        for(String key:preferences.getAll().keySet())if(!before.containsKey(key))rollback.remove(key);
        for(java.util.Map.Entry<String,?> item:before.entrySet()){
            Object value=item.getValue();if(value instanceof String)rollback.putString(item.getKey(),(String)value);
            else if(value instanceof Boolean)rollback.putBoolean(item.getKey(),(Boolean)value);
            else if(value instanceof Integer)rollback.putInt(item.getKey(),(Integer)value);
            else if(value instanceof Long)rollback.putLong(item.getKey(),(Long)value);
        }
        rollback.commit();throw new IOException("设置保存失败，请检查存储空间后重试");
    }
    void cancelHdmiBoot(){synchronized(BootAppStore.class){
        if(hdmiBoot()){String boot=bootId();if(!boot.isEmpty()&&!boot.equals(preferences.getString("handled-boot","")))preferences.edit().putString("handled-boot",boot).commit();}
    }}
    Intent launchIntent(String pkg){
        if(pkg.isEmpty() || pkg.equals(context.getPackageName()) || "home.quiet.tv.test".equals(pkg))return null;
        ResolveInfo info=new HomeAppCatalog(context).find(pkg);
        return info==null?null:new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(new ComponentName(pkg,info.activityInfo.name))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }
    // Saving consumes the current cycle; only a later boot or sleep/wake may launch it.
    void select(String pkg,String label) throws IOException {synchronized(BootAppStore.class){
        String boot=bootId();
        if(!pkg.isEmpty() && (boot.isEmpty() || launchIntent(pkg)==null))throw new IOException("此应用或当前系统暂不支持开机自启");
        boolean changed=!pkg.equals(target());
        SharedPreferences.Editor editor=preferences.edit().putBoolean("cover-pending",false).putBoolean("cover-armed",false).putBoolean("cover-stopped",true)
                .putBoolean("hdmi-boot",false).putString("package",pkg).putString("label",label).putString("handled-boot",boot)
                .putString("wake-boot",boot).putBoolean("sleeping",false).putLong("wake-at",-1)
                .putLong("handled-wake",preferences.getLong("wake-generation",0));
        if(pkg.isEmpty())editor.remove("wake-enabled");
        commit(preferences,editor);
        if(changed)deleteWakeMarker();
    }}
    private boolean syncBoot(String boot){
        if(boot.isEmpty())return false;
        if(boot.equals(preferences.getString("wake-boot","")))return true;
        return preferences.edit().putString("wake-boot",boot).putBoolean("sleeping",false).putLong("wake-at",-1)
            .putLong("handled-wake",preferences.getLong("wake-generation",0)).commit();
    }
    void screenOff(boolean homeEligible){synchronized(BootAppStore.class){
        if(!syncBoot(bootId()) || target().isEmpty())return;
        if(preferences.getBoolean("sleeping",false)==homeEligible && preferences.getLong("wake-at",-1)<0)return;
        if(preferences.edit().putBoolean("sleeping",homeEligible).putLong("wake-at",-1)
                .putLong("handled-wake",preferences.getLong("wake-generation",0)).commit())Log.i(TAG,homeEligible?"sleep recorded":"sleep outside home");
    }}
    void screenOn(){synchronized(BootAppStore.class){
        if(!syncBoot(bootId()) || !preferences.getBoolean("sleeping",false))return;
        long generation=preferences.getLong("wake-generation",0)+1;
        if(preferences.edit().putBoolean("sleeping",false).putLong("wake-generation",generation)
                .putLong("wake-at",SystemClock.elapsedRealtime()).commit())Log.i(TAG,"wake recorded cycle="+generation);
    }}
    void cancelWake(String reason){synchronized(BootAppStore.class){
        if(!preferences.getBoolean("sleeping",false) && preferences.getLong("wake-at",-1)<0)return;
        if(preferences.edit().putBoolean("sleeping",false).putLong("wake-at",-1)
                .putLong("handled-wake",preferences.getLong("wake-generation",0)).commit())Log.i(TAG,"wake cancelled: "+reason);
    }}
    void leftHome(){
        synchronized(BootAppStore.class){
            deleteWakeMarker();
            cancelWake("left home");
        }
    }
    private boolean pendingWake(){
        long at=preferences.getLong("wake-at",-1),now=SystemClock.elapsedRealtime();
        if(at<0 || preferences.getLong("wake-generation",0)==preferences.getLong("handled-wake",0))return false;
        if(now<at || now-at>WAKE_WINDOW_MS){cancelWake("expired");return false;}
        return true;
    }
    private String configuredTarget(){return hdmiBoot()?HDMI:target();}
    private boolean coverCurrent(){
        long at=preferences.getLong("cover-at",-1),now=SystemClock.elapsedRealtime();
        return at>=0 && now>=at && now-at<=60000 && HomeGuardPolicy.bootRecheck(now)
            && bootId().equals(preferences.getString("cover-boot","")) && configuredTarget().equals(preferences.getString("cover-target",""))
            && (!hdmiBoot() || tested() && watchRevision().equals(preferences.getString("cover-input","")));
    }
    void dispatched(String target,String foreground){synchronized(BootAppStore.class){
        if(foreground.isEmpty() || !target.equals(configuredTarget()) || !bootId().equals(preferences.getString("cover-boot",""))
                || preferences.getBoolean("cover-stopped",true) || preferences.getBoolean("cover-used",false))return;
        preferences.edit().putString("cover-foreground",foreground).putLong("cover-at",SystemClock.elapsedRealtime())
            .putLong("cover-wall",System.currentTimeMillis()).putBoolean("cover-armed",true).putBoolean("cover-seen",false).commit();
    }}
    void foreground(String component,boolean stock,boolean own,long at){synchronized(BootAppStore.class){
        if(!preferences.getBoolean("cover-armed",false) || !coverCurrent() || at<preferences.getLong("cover-wall",Long.MAX_VALUE))return;
        String expected=preferences.getString("cover-foreground","");
        if(component.equals(expected) || expected.endsWith("/") && component.startsWith(expected)){
            if(!preferences.getBoolean("cover-seen",false))preferences.edit().putBoolean("cover-seen",true).putLong("cover-seen-at",at).commit();
        }else if(!stock && !own)userAction("other_foreground");
    }}
    boolean covered(long at){synchronized(BootAppStore.class){
        if(!preferences.getBoolean("cover-armed",false) || !preferences.getBoolean("cover-seen",false)
                || preferences.getBoolean("cover-used",false) || !coverCurrent() || at<preferences.getLong("cover-seen-at",Long.MAX_VALUE))return false;
        return preferences.edit().putBoolean("cover-used",true).putBoolean("cover-pending",true).putBoolean("cover-armed",false).commit();
    }}
    void userAction(String reason){synchronized(BootAppStore.class){
        String boot=bootId();if(boot.isEmpty() || !HomeGuardPolicy.bootRecheck(SystemClock.elapsedRealtime()))return;
        if(boot.equals(preferences.getString("boot-user-cycle","")) && preferences.getBoolean("cover-stopped",true))return;
        preferences.edit().putString("boot-user-cycle",boot).putBoolean("cover-stopped",true).putBoolean("cover-armed",false).putBoolean("cover-pending",false).commit();
        DiagnosticLog.info("home.autostart.cover","event=user_cancel reason="+reason);
    }}
    boolean userNavigated(){String boot=bootId();return !boot.isEmpty() && boot.equals(preferences.getString("boot-user-cycle",""));}
    long stockHoldRemaining(long duration){synchronized(BootAppStore.class){
        long now=SystemClock.elapsedRealtime();String boot=bootId();
        if(duration<=0 || boot.isEmpty() || !HomeGuardPolicy.bootRecheck(now) || boot.equals(preferences.getString("boot-user-cycle","")))return 0;
        long at=preferences.getLong("stock-hold-at",now);
        if(!boot.equals(preferences.getString("stock-hold-boot",""))){at=now;if(!preferences.edit().putString("stock-hold-boot",boot).putLong("stock-hold-at",at).commit())return 0;}
        return now>=at?Math.max(0,Math.min(duration-(now-at),HomeGuardPolicy.BOOT_WINDOW_MS-now)):0;
    }}
    Pending peek(){
        synchronized(BootAppStore.class){
            if(!enabled())return Pending.EMPTY;
            if(preferences.getBoolean("cover-pending",false)&&coverCurrent()&&!preferences.getBoolean("cover-stopped",true))
                return new Pending(configuredTarget(),true,false,false,0);
            String boot=bootId();
            if(boot.isEmpty())return Pending.EMPTY;
            boolean reboot=!boot.equals(preferences.getString("handled-boot",""));
            if(hdmiBoot()){
                if(!reboot||SystemClock.elapsedRealtime()>=HomeGuardPolicy.BOOT_WINDOW_MS)return Pending.EMPTY;
                return new Pending(HDMI,false,true,false,0);
            }
            if(reboot)return new Pending(target(),false,true,false,0);
            restartWake(boot);
            if(!boot.equals(preferences.getString("wake-boot","")))return Pending.EMPTY;
            long at=preferences.getLong("wake-at",-1),now=SystemClock.elapsedRealtime();
            long generation=preferences.getLong("wake-generation",0);
            if(at<0||generation==preferences.getLong("handled-wake",0)||now<at||now-at>WAKE_WINDOW_MS)return Pending.EMPTY;
            return new Pending(target(),false,false,true,generation);
        }
    }
    String consumeDeferred(String expectedTarget,boolean expectedReboot,long expectedWakeGeneration){
        synchronized(BootAppStore.class){
            if(!appBoot()||!expectedTarget.equals(target()))return "";
            String boot=bootId();
            if(!syncBoot(boot))return "";
            if(expectedReboot){
                if(boot.equals(preferences.getString("handled-boot","")))return "";
            }else{
                long at=preferences.getLong("wake-at",-1),now=SystemClock.elapsedRealtime();
                long generation=preferences.getLong("wake-generation",0);
                if(generation!=expectedWakeGeneration||generation==preferences.getLong("handled-wake",0))return "";
                if(at<0||now<at||now-at>DEFERRED_WAKE_MAX_MS){cancelWake("deferred_expired");return "";}
            }
            if(!preferences.edit().putString("cover-boot",expectedReboot?boot:"").putString("cover-target",configuredTarget()).putString("cover-input",watchRevision())
                    .putBoolean("cover-stopped",boot.equals(preferences.getString("boot-user-cycle",""))).putBoolean("cover-used",false).putBoolean("cover-pending",false).putBoolean("cover-armed",false)
                    .putString("handled-boot",boot).putLong("wake-at",-1).putBoolean("sleeping",false)
                    .putLong("handled-wake",preferences.getLong("wake-generation",0)).commit())return "";
            Log.i(TAG,expectedReboot?"consumed deferred boot":"consumed deferred wake");
            return expectedTarget;
        }
    }
    void cancelPending(String reason){
        synchronized(BootAppStore.class){
            String boot=bootId();
            SharedPreferences.Editor editor=preferences.edit()
                .putBoolean("sleeping",false).putLong("wake-at",-1)
                .putLong("handled-wake",preferences.getLong("wake-generation",0))
                .putBoolean("cover-stopped",true).putBoolean("cover-armed",false).putBoolean("cover-pending",false);
            if(!boot.isEmpty()){
                editor.putString("handled-boot",boot).putString("wake-boot",boot);
                if(HomeGuardPolicy.bootRecheck(SystemClock.elapsedRealtime()))editor.putString("boot-user-cycle",boot);
            }
            editor.commit();
            DiagnosticLog.info("home.autostart.cancel","reason="+reason);
        }
    }
    String consume(){
        synchronized(BootAppStore.class){
            if(!enabled())return "";
            if(preferences.getBoolean("cover-pending",false)){
                boolean valid=coverCurrent() && !preferences.getBoolean("cover-stopped",true);
                if(!preferences.edit().putBoolean("cover-pending",false).commit())return "";
                if(valid)return configuredTarget();
            }
            String boot=bootId();
            if(!syncBoot(boot))return "";
            boolean reboot=!boot.equals(preferences.getString("handled-boot",""));
            if(hdmiBoot()&&(!reboot||SystemClock.elapsedRealtime()>=HomeGuardPolicy.BOOT_WINDOW_MS)){
                if(reboot)cancelHdmiBoot();return "";
            }
            if(!reboot && !pendingWake())return "";
            // Consume before starting, including unavailable/blocked targets, so Home remains recoverable.
            if(!preferences.edit().putString("cover-boot",reboot?boot:"").putString("cover-target",configuredTarget()).putString("cover-input",watchRevision())
                    .putBoolean("cover-stopped",boot.equals(preferences.getString("boot-user-cycle",""))).putBoolean("cover-used",false).putBoolean("cover-pending",false).putBoolean("cover-armed",false)
                    .putString("handled-boot",boot).putLong("wake-at",-1).putBoolean("sleeping",false)
                    .putLong("handled-wake",preferences.getLong("wake-generation",0)).commit())return "";
            if(!target().isEmpty())Log.i(TAG,reboot?"consumed boot":"consumed wake");
            return hdmiBoot()?HDMI:target();
        }
    }
    /** The vendor may replace HOME while the panel is off and omit both screen broadcasts. */
    void processStarting(){
        synchronized(BootAppStore.class){
            if(!appBoot() || !wakeEnabled() || HomeGuardState.interactive(context))return;
            String boot=bootId();
            if(boot.isEmpty() || !boot.equals(preferences.getString("wake-boot","")))return;
            File marker=new File(context.getFilesDir(),WAKE_MARKER);
            if(marker.exists())return;
            try(FileWriter out=new FileWriter(marker,false)){
                out.write(boot);
                Log.i(TAG,"sleep process recorded");
            }catch(IOException ignored){}
        }
    }
    private void restartWake(String boot){
        if(!wakeEnabled()){deleteWakeMarker();return;}
        File marker=new File(context.getFilesDir(),WAKE_MARKER);
        if(!marker.exists())return;
        String saved="";
        try(BufferedReader input=new BufferedReader(new FileReader(marker))){
            saved=input.readLine();
        }catch(IOException ignored){deleteWakeMarker();return;}
        if(!boot.equals(saved)){
            deleteWakeMarker();return;
        }
        if(!marker.delete())return;
        long generation=preferences.getLong("wake-generation",0)+1;
        if(preferences.edit().putString("wake-boot",boot).putBoolean("sleeping",false)
                .putLong("wake-generation",generation).putLong("wake-at",SystemClock.elapsedRealtime()).commit())
            Log.i(TAG,"wake recorded cycle="+generation+" source=sleep process");
    }
    private void deleteWakeMarker(){
        File marker=new File(context.getFilesDir(),WAKE_MARKER);
        if(marker.exists()&&marker.delete())Log.i(TAG,"wake marker discarded");
    }
    String bootId(){return bootId(context);}
    static String bootId(Context context){
        if(Build.VERSION.SDK_INT>=24){
            try{int count=Settings.Global.getInt(context.getContentResolver(),"boot_count",-1);if(count>=0)return "count:"+count;}
            catch(SecurityException ignored){}
        }
        // Android 4.4–6 has no public boot counter. The kernel UUID survives process death and sleep.
        try(BufferedReader input=new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))){
            String id=input.readLine();if(id!=null && id.matches("[0-9a-fA-F-]{36}"))return "id:"+id;
        }catch(IOException|SecurityException ignored){}
        return "";
    }
}
