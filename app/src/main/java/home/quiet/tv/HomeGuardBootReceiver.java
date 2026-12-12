package home.quiet.tv;

import android.content.*;
import android.os.*;
import java.util.concurrent.*;

/** Boot and package replacement resume existing recovery; they never grant permissions. */
public final class HomeGuardBootReceiver extends BroadcastReceiver {
    private static final ExecutorService worker=createWorker();
    private static String lastAction="";
    private static long lastAt=0L;
    private static ExecutorService createWorker(){
        ThreadPoolExecutor pool=new ThreadPoolExecutor(0,1,15L,TimeUnit.SECONDS,new LinkedBlockingQueue<>(),r->new Thread(r,"quiet-boot-guard"));
        pool.allowCoreThreadTimeOut(true);return pool;
    }
    @Override public void onReceive(Context supplied,Intent intent){
        String action=intent==null?null:intent.getAction();
        boolean updated=Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        if(!updated && !Intent.ACTION_BOOT_COMPLETED.equals(action) && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action))return;
        long now=SystemClock.uptimeMillis();
        synchronized(HomeGuardBootReceiver.class){
            if(action.equals(lastAction)&&now-lastAt<3000L)return;
            lastAction=action;lastAt=now;
        }
        DiagnosticLog.info(updated?"home_guard.package_replaced":"home_guard.boot","action="+action+" elapsedRealtimeMs="+SystemClock.elapsedRealtime());
        Context c=supplied.getApplicationContext();
        PendingResult pending=goAsync();
        worker.execute(()->{
            boolean asyncBoot=false;
            try{
                BootHomeActivity.reconcile(c);HomeGuardAdb.restoreSetting(c);HomeGuardSync.refresh(c);HomeGuardAdb.ensure(c);HomeGuardRecovery.ensureBinding(c,updated?"应用升级":"开机");
                DesktopSwitch.get(c).checkLock();
                if(updated||!Intent.ACTION_BOOT_COMPLETED.equals(action))return;
                if(HomeGuardState.unlocked(c) && new DesktopLock(c).enabled())ManagementAdb.get(c).request("boot");
                if(!new HomeGuardState(c).ready())return;
                asyncBoot=true;
                HomeGuardRecovery.bootCompleted(c,pending::finish);
            }catch(Throwable failure){
                DiagnosticLog.error("home_guard.boot_error",failure);
            }finally{
                if(!asyncBoot)try{pending.finish();}catch(RuntimeException ignored){}
            }
        });
    }
}
