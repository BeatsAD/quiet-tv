package home.quiet.tv;

import android.content.*;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;

/** Observe real screen transitions while the process lives, with debounce for sleep-time pause races. */
final class BootAppLifecycle {
    private static final long LEFT_HOME_DELAY_MS=1500;
    private static boolean registered,homeEligible;
    private static volatile boolean dreaming;
    private static Context application;
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final Runnable discardWake=()->{
        homeEligible=false;
        Context context=application;
        if(context!=null && HomeGuardState.unlocked(context))new BootAppStore(context).leftHome();
    };
    static boolean dreaming(){return dreaming;}
    private static WeakReference<HomeActivity> home=new WeakReference<>(null);
    static void observe(Context supplied){
        if(registered || !HomeGuardState.unlocked(supplied))return;
        Context context=supplied.getApplicationContext();
        application=context;
        BroadcastReceiver receiver=new BroadcastReceiver(){
            @Override public void onReceive(Context c,Intent intent){
                BootAppStore store=new BootAppStore(c);String action=intent.getAction();
                if(Intent.ACTION_DREAMING_STARTED.equals(action) || Intent.ACTION_DREAMING_STOPPED.equals(action)){
                    dreaming=Intent.ACTION_DREAMING_STARTED.equals(action);HomeGuardRecovery.cancelHandover();HomeGuardService.dreamChanged();HomeGuardUsageService.dreamChanged();return;
                }
                if(Intent.ACTION_SCREEN_OFF.equals(action)){
                    main.removeCallbacks(discardWake);
                    HomeGuardService.bootSourceUserAction(c,"screen_off");
                    store.screenOff(homeEligible);
                    return;
                }
                if(Intent.ACTION_SCREEN_ON.equals(action))store.screenOn();
                HomeActivity activity=home.get();if(activity!=null)activity.checkBootApp();
            }
        };
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_DREAMING_STARTED);filter.addAction(Intent.ACTION_DREAMING_STOPPED);
        if(Build.VERSION.SDK_INT>=24)filter.addAction(Intent.ACTION_USER_UNLOCKED);
        androidx.core.content.ContextCompat.registerReceiver(context,receiver,filter,androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        registered=true;
    }
    static void visible(HomeActivity activity){
        main.removeCallbacks(discardWake);
        observe(activity);home=new WeakReference<>(activity);homeEligible=true;
        if(HomeGuardState.unlocked(activity))new BootAppStore(activity).homeVisible();
    }
    static void left(HomeActivity activity){
        if(home.get()!=activity)return;
        if(HomeGuardState.interactive(activity)){
            application=activity.getApplicationContext();
            main.removeCallbacks(discardWake);
            main.postDelayed(discardWake,LEFT_HOME_DELAY_MS);
        }
    }
    static void destroyed(HomeActivity activity){if(home.get()==activity)home.clear();}
    static void foreground(Context context,boolean eligible){
        if(!HomeGuardState.interactive(context))return;
        main.removeCallbacks(discardWake);
        homeEligible=eligible;
        if(!HomeGuardState.unlocked(context))return;
        if(eligible)new BootAppStore(context).homeVisible();
        else new BootAppStore(context).leftHome();
    }
    private BootAppLifecycle(){}
}
