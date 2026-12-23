package home.quiet.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import android.view.KeyEvent;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;

/** Immediate exact-home handover, with a separate finite boot/wake recovery path. */
public final class HomeGuardService extends AccessibilityService implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static volatile HomeGuardService instance;
    private static volatile boolean homeResumed;
    private static long savedInputUntil;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService usageWorker=SerialWorker.daemon("quiet-guard-usage",30);
    private final HomeGuardPolicy policy=new HomeGuardPolicy();
    private final HomeKeyPolicy homeKeys=new HomeKeyPolicy();
    private final GoogleHomeGuard google=new GoogleHomeGuard();
    private Runnable coverCheck;
    // Assistant launches can pass through HomeActivity just before the requested app opens.
    private final Runnable googleRedirect=this::redirectGoogleHome;
    @android.annotation.SuppressLint("ObsoleteSdkInt") // Shared source is also built for API 14 and 19.
    private void redirectGoogleHome(){
        if(Build.VERSION.SDK_INT<21 || instance!=this || homeResumed || allowStock || inputTransition()
                || !usable() || !HomeGuardState.canShow(this) || !GoogleHomeGuard.selected(state.selected())
                || google.protectedAt(lastActivityAt))return;
        long now=System.currentTimeMillis();
        java.util.Set<String> homes=state.eventHomes();
        if(now-lastActivityAt>HomeGuardPolicy.MAX_AGE_MS
                || !HomeGuardPolicy.recheckTarget(homes,lastActivity,lastActivityAt,now,wakeAt))return;
        // The app requested by voice can become foreground before its accessibility event arrives.
        UsageEvents.Event latest=latestUsage(this,HomeGuardPolicy.MAX_AGE_MS);
        if(latest!=null && latest.getTimeStamp()>=lastActivityAt
                && (!foreground(latest) || !HomeGuardPolicy.matches(homes,latest.getPackageName(),latest.getClassName())))return;
        HomeGuardRecovery.launch(this,"Google TV 原主页事件");
    }
    private void cancelCover(){
        handler.removeCallbacks(googleRedirect);
        if(coverCheck!=null)handler.removeCallbacks(coverCheck);
        coverCheck=null;
    }
    static void checkCoverAfterVisible(String selected){
        HomeGuardService service=instance;
        if(service==null || Build.VERSION.SDK_INT<21)return;
        service.cancelCover();
        long visible=service.lastActivityAt;
        service.coverCheck=()->service.checkCover(selected,visible);
        service.handler.postDelayed(service.coverCheck,HomeGuardPolicy.COVER_CHECK_MS);
    }
    @androidx.annotation.RequiresApi(21)
    private void checkCover(String selected,long visible){
        coverCheck=null;
        if(instance!=this || homeResumed || allowStock || inputTransition() || !usable()
                || !selected.equals(state.selected()) || !HomeGuardState.canShow(this)
                || HomeGuardRecovery.handoverPending() || HomeGuardRecovery.bindingBlocked(this))return;
        String front=lastActivity;long at=lastActivityAt;
        UsageEvents.Event latest=latestUsage(this,HomeGuardPolicy.MAX_AGE_MS);
        if(latest!=null && latest.getTimeStamp()>=at){
            if(!foreground(latest))return;
            String pkg=latest.getPackageName(),cls=latest.getClassName();
            front=new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString();
            at=latest.getTimeStamp();
        }
        boolean googleRoute=GoogleHomeGuard.selected(selected);
        boolean matched=HomeGuardPolicy.matchesComponent(state.eventHomes(),front,state.matchPackage());
        if((!googleRoute || !google.protectedAt(at)) && GoogleHomeGuard.covered(visible,at,System.currentTimeMillis(),matched)){
            HomeGuardRecovery.observed(googleRoute?"google":"cover",front,"covered_after_visible",System.currentTimeMillis()-at);
            HomeGuardRecovery.launch(this,googleRoute?"Google TV 原主页再次覆盖":"原主页再次覆盖",true);
        }
    }
    private HomeGuardState state;
    private HomeInputDevices inputDevices;
    private BootSourcePolicy bootSource;
    private boolean registered,allowStock,sawActivityEvent,bootRechecksScheduled,keyFiltering,homeActionPending,patchwallRecoveryPending,settlingPending;
    private void allowStock(boolean allow){allowStock=allow;if(state!=null)state.originalVisit(allow);}
    private long wakeAt;
    private String lastActivity="";
    private long lastActivityAt;
    private long incompleteWindowUptime=-1,incompleteWindowElapsed=-1;
    private long transitionUntil;
    private int filteredHomeCode=KeyEvent.KEYCODE_HOME;
    private String lastPackage="",settleReason="",homeObservation="",broadcastObservation="",keyFilterReason="service_not_ready";
    private boolean defaultHome(){
        ResolveInfo resolved=getPackageManager().resolveActivity(HomeController.homeIntent(),PackageManager.MATCH_DEFAULT_ONLY);
        return resolved!=null && resolved.activityInfo!=null && getPackageName().equals(resolved.activityInfo.packageName)
                && HomeActivity.class.getName().equals(resolved.activityInfo.name);
    }
    private boolean inputFilterSafe(){
        boolean front=homeResumed || state!=null && HomeGuardPolicy.matchesComponent(state.eventHomes(),lastActivity,state.matchPackage());
        return inputDevices!=null && HomeInputDevices.safe(inputDevices.known,HomeGuardPolicy.xiaomi(Build.MANUFACTURER,Build.BRAND),inputDevices.mouse,inputDevices.gamepad,front);
    }
    private boolean filterHome(){
        if(!homeActionUsable() || !HomeGuardState.canShow(this) || !keyFilterCapable() || !inputFilterSafe())return false;
        boolean direct=state.directHomeReady(),nativeHome=defaultHome();
        if(nativeHome && !direct)return false;
        org.json.JSONObject rule=state.observationRules();
        boolean verified=rule!=null && rule.optBoolean("filterHome") && Build.VERSION.SDK_INT<=30;
        return verified || HomeGuardPolicy.filterHome(HomeGuardPolicy.xiaomi(Build.MANUFACTURER,Build.BRAND),true,true,Build.VERSION.SDK_INT,nativeHome,homeResumed,direct);
    }
    private void updateKeyFilter(){
        if(Build.VERSION.SDK_INT<21)return;
        AccessibilityServiceInfo info=getServiceInfo();if(info==null)return;
        int flag=AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS,previousFlags=info.flags;
        boolean observe=observeBootSource();
        RemoteKeyMap remote=new RemoteKeyMap(this);
        boolean wanted=HomeGuardState.canShow(this) && (homeKeys.pressed() || inputFilterSafe() && keyFilterCapable() && (filterHome() || observe || remote.observingFor()>0
            || state!=null && state.ready() && (bootSourceDevice() || remote.customHome())));int flags=wanted?info.flags|flag:info.flags&~flag;
        int events=observe?info.eventTypes|AccessibilityEvent.TYPE_VIEW_CLICKED:info.eventTypes&~AccessibilityEvent.TYPE_VIEW_CLICKED;
        String inputReason=inputDevices==null?"input_topology_unknown":HomeInputDevices.blockedReason(inputDevices.known,HomeGuardPolicy.xiaomi(Build.MANUFACTURER,Build.BRAND),inputDevices.mouse,inputDevices.gamepad,homeResumed || state!=null && HomeGuardPolicy.matchesComponent(state.eventHomes(),lastActivity,state.matchPackage()));
        String reason=wanted?(homeKeys.pressed()?"finish_pressed_home":"eligible"):!HomeGuardState.canShow(this)?"screen_or_unlock_unavailable"
                :!homeActionUsable()?(state==null?"service_not_ready":state.homeActionProblem()):!keyFilterCapable()?"filter_capability_unavailable"
                :!inputReason.isEmpty()?inputReason:defaultHome() && !state.directHomeReady()?"native_home":"route_not_eligible";
        if(flags!=info.flags || events!=info.eventTypes){info.flags=flags;info.eventTypes=events;setServiceInfo(info);}
        if(!reason.equals(keyFilterReason)||previousFlags!=flags){
            String actual="unknown";
            try{AccessibilityServiceInfo readback=getServiceInfo();if(readback!=null)actual=Integer.toString(readback.flags);}catch(RuntimeException unavailable){}
            DiagnosticLog.info("home_guard.key_filter","enabled="+wanted+" previousFlags="+previousFlags+" requestedFlags="+flags+" actualFlags="+actual+" bootObserve="+observe+" reason="+reason);keyFilterReason=reason;
        }
        keyFiltering=wanted;
        if(!wanted)homeKeys.reset();
    }
    @Override protected boolean onKeyEvent(KeyEvent event){
        return InputDiagnostics.accessibility(event,keyFiltering,lastActivity,()->handleObservedKey(event));
    }
    private boolean handleObservedKey(KeyEvent event){
        RemoteKeyMap.observe(this,event,"accessibility");
        DiagnosticLog.navigationKey("existing_accessibility_callback",event);
        String remoteAction=new RemoteKeyMap(this).action(event);
        if(event.getAction()==KeyEvent.ACTION_DOWN && (navigationKey(event.getKeyCode()) || !remoteAction.isEmpty() && !"system".equals(remoteAction))){cancelCover();HomeGuardRecovery.cancelRetry();HomeGuardWake.cancel(this);stopBootSource("remote_navigation");}
        if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0){
            if(event.getKeyCode()==KeyEvent.KEYCODE_TV_INPUT || "inputs".equals(remoteAction))inputSelected(this);
            if(event.getKeyCode()==KeyEvent.KEYCODE_HOME || "home".equals(remoteAction)){google.clear();cancelInputTransition();}
        }
        // Every other key passes through, including volume, directions and power.
        boolean mappedHome="home".equals(remoteAction);
        if(event.getKeyCode()!=KeyEvent.KEYCODE_HOME && !mappedHome && !(homeKeys.pressed() && event.getKeyCode()==filteredHomeCode))return false;
        boolean eligible=event.getKeyCode()==KeyEvent.KEYCODE_HOME?filterHome():mappedHome && homeActionUsable() && HomeGuardState.canShow(this) && inputFilterSafe() && keyFilterCapable();
        if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0)homeObservation=DiagnosticOperation.nextId(System.currentTimeMillis());
        if(event.getRepeatCount()==0 || event.getAction()==KeyEvent.ACTION_UP){
            String problem=state==null?"service_unavailable":state.homeActionProblem();
            if(!HomeGuardState.canShow(this))problem="screen_or_unlock_unavailable";
            else if(problem.isEmpty() && !eligible)problem="system_handles_home";
            DiagnosticLog.info("home_guard.key_observed","observation="+homeObservation+" source=accessibility keyCode="+event.getKeyCode()
                +" scanCode="+event.getScanCode()+" action="+event.getAction()+" repeat="+event.getRepeatCount()+" cancelled="+event.isCanceled()
                +" uptimeMs="+SystemClock.uptimeMillis()+" filterRequested="+keyFiltering+" eligible="+eligible+" reason="+(problem.isEmpty()?"eligible":problem));
        }
        if(event.getAction()==KeyEvent.ACTION_DOWN && homeKeys.passed(event.getDownTime()))return false;
        if(!homeKeys.pressed() && !eligible){if(event.getAction()==KeyEvent.ACTION_DOWN)homeKeys.pass(event.getDownTime());return false;}
        if(event.getAction()==KeyEvent.ACTION_DOWN){filteredHomeCode=event.getKeyCode();homeKeys.down(event.getDownTime());return true;}
        if(event.getAction()!=KeyEvent.ACTION_UP)return homeKeys.pressed();
        if(!homeKeys.pressed())return false;
        int action=homeKeys.up(event.getEventTime(),event.isCanceled() || !eligible || !homeActionUsable() || !HomeGuardState.canShow(this),
                ViewConfiguration.getLongPressTimeout(),ViewConfiguration.getDoubleTapTimeout());
        updateKeyFilter();
        if(action==HomeKeyPolicy.RECENTS && Build.VERSION.SDK_INT>=21){cancel();boolean accepted=performGlobalAction(GLOBAL_ACTION_RECENTS);DiagnosticLog.info("home_guard.recents","observation="+homeObservation+" accepted="+accepted);}
        else if(action==HomeKeyPolicy.HOME){
            allowStock(false);cancel();policy.clear();transitionUntil=0;
            DiagnosticLog.info("home_guard.home_key","source=filter shortPress=true");HomeGuardRecovery.launchHomeAction(this,"HOME 按键",homeObservation);
        }
        return true;
    }
    private final BroadcastReceiver packageChanges=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            BootHomeActivity.reconcile(context);
            if(state!=null){cancel();policy.clear();lastActivity="";lastActivityAt=0;refreshUsageWatch();updateKeyFilter();}
        }
    };
    private final Runnable remoteKeysExpiry=this::updateKeyFilter;
    static void remoteKeysChanged(){HomeGuardService service=instance;if(service==null)return;
        service.handler.post(()->{service.handler.removeCallbacks(service.remoteKeysExpiry);service.updateKeyFilter();
            long delay=new RemoteKeyMap(service).refreshFor();if(delay>0)service.handler.postDelayed(service.remoteKeysExpiry,delay);});
    }
    private static boolean bootSourceDevice(){return BootSourcePolicy.supported(Build.MANUFACTURER,Build.MODEL,Build.DEVICE,Build.FINGERPRINT,Build.VERSION.SDK_INT,BuildConfig.LEGACY_19);}
    private void restoreBootSource(){
        if(!bootSourceDevice() || !state.ready() || !HomeGuardPolicy.bootRecheck(SystemClock.elapsedRealtime()))return;
        if(!TvInputController.canOpen(this,ComponentName.unflattenFromString(BootSourcePolicy.PLAYER)))return;
        String boot=new BootAppStore(this).bootId();
        bootSource=new BootSourcePolicy(boot,state.preferences.getString("sourceBoot",""),state.preferences.getInt("sourceBootAttempts",0),state.preferences.getBoolean("sourceBootStopped",false),"9S63_H6".equals(Build.MODEL));
        saveBootSource();
    }
    @android.annotation.SuppressLint("ApplySharedPref")
    private void saveBootSource(){
        if(bootSource==null)return;
        if(!state.preferences.edit().putString("sourceBoot",bootSource.boot).putInt("sourceBootAttempts",bootSource.attempts()).putBoolean("sourceBootStopped",bootSource.stopped()).commit())bootSource.stop();
    }
    private boolean observeBootSource(){
        if(Build.VERSION.SDK_INT<21)return false;
        if(bootSource==null || !bootSource.active(SystemClock.elapsedRealtime()) || !state.ready())return false;
        AccessibilityServiceInfo info=getServiceInfo();
        return info!=null && (info.getCapabilities()&AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS)!=0;
    }
    private final Runnable bootSourceCheck=()->{
        if(!observeBootSource() || !keyFiltering || !HomeGuardState.canShow(this) || allowStock || homeResumed
                || policy.incompleteWindow() || HomeGuardRecovery.handoverPending())return;
        // Never replace an observed settings/app window with a guess about the input player.
        if(!bootSource.take(SystemClock.elapsedRealtime(),lastActivity))return;
        saveBootSource();
        if(!bootSource.stopped()){
            DiagnosticLog.info("home_guard.boot_source","decision=handover attempt="+bootSource.attempts()+" foreground="+(lastActivity.isEmpty()?"unknown":"input_player"));
            HomeGuardRecovery.launch(this,"开机信号源恢复");
        }
        updateKeyFilter();
    };
    private final Runnable bootSourceExpiry=()->{handler.removeCallbacks(bootSourceCheck);updateKeyFilter();};
    private void scheduleBootSource(){
        if(!observeBootSource())return;
        handler.removeCallbacks(bootSourceCheck);handler.postDelayed(bootSourceCheck,HomeGuardPolicy.SETTLE_MS);
        handler.removeCallbacks(bootSourceExpiry);handler.postDelayed(bootSourceExpiry,Math.max(0,HomeGuardPolicy.BOOT_WINDOW_MS-SystemClock.elapsedRealtime()));
    }
    private void stopBootSource(String reason){
        if(HomeGuardState.unlocked(this) && !"desktop_navigation".equals(reason)){
            new BootAppStore(this).userAction(reason);cancel();lastActivity="";lastActivityAt=System.currentTimeMillis();
            policy.ignoreUsageThrough(lastActivityAt);
        }
        if(bootSource==null || bootSource.stopped())return;
        bootSource.stop();saveBootSource();cancel();cancelRecoveryChecks();
        DiagnosticLog.info("home_guard.boot_source","decision=stop reason="+reason);updateKeyFilter();
    }
    static boolean navigationKey(int key){
        return key!=KeyEvent.KEYCODE_UNKNOWN && key!=KeyEvent.KEYCODE_POWER && key!=KeyEvent.KEYCODE_SLEEP && key!=KeyEvent.KEYCODE_WAKEUP
            && key!=KeyEvent.KEYCODE_VOLUME_UP && key!=KeyEvent.KEYCODE_VOLUME_DOWN && key!=KeyEvent.KEYCODE_VOLUME_MUTE;
    }
    @android.annotation.SuppressLint("ApplySharedPref")
    static void bootSourceUserAction(Context c){
        bootSourceUserAction(c,"desktop_navigation");
    }
    @android.annotation.SuppressLint("ApplySharedPref")
    static void bootSourceUserAction(Context c,String reason){
        if(instance!=null)instance.cancelCover();
        HomeGuardRecovery.cancelRetry();
        if(!"screen_off".equals(reason))HomeGuardWake.cancel(c);
        if(HomeGuardState.unlocked(c) && !"desktop_navigation".equals(reason)){
            new BootAppStore(c).userAction(reason);
            if(instance!=null){instance.stopBootSource(reason);return;}
        }
        if(!bootSourceDevice() || !HomeGuardState.unlocked(c) || !HomeGuardPolicy.bootRecheck(SystemClock.elapsedRealtime()))return;
        HomeGuardService service=instance;
        if(service!=null && service.bootSource!=null){service.stopBootSource(reason);return;}
        // A click may arrive while the system is rebinding accessibility; retain it for this boot.
        String boot=new BootAppStore(c).bootId();if(boot.isEmpty())return;
        new HomeGuardState(c,false).preferences.edit().putString("sourceBoot",boot).putBoolean("sourceBootStopped",true).commit();
    }
    static void inputSelected(Context c){inputSelected(c,false);}
    static void inputSelected(Context c,boolean automatic){
        InputTransitionEvidence.selected(automatic?"automatic_input_callback":"input_callback");
        LegacyWindowHomeGuardService.inputSelected();
        if(!automatic)bootSourceUserAction(c,"input_selection");
        // The vendor source transition can briefly pass through its original HOME.
        HomeGuardService service=instance;
        if(service!=null){service.policy.inputSelected(SystemClock.uptimeMillis());service.cancel();}
        HomeGuardRecovery.cancelHandover();
    }
    static void savedInputSelected(Context c){savedInputSelected(c,false);}
    static void savedInputSelected(Context c,boolean automatic){
        InputTransitionEvidence.selected(automatic?"automatic_saved_input":"saved_input");
        LegacyWindowHomeGuardService.inputSelected();
        savedInputUntil=SystemClock.uptimeMillis()+HomeGuardPolicy.INPUT_TRANSITION_MS;
        if(!automatic)bootSourceUserAction(c,"saved_input_selection");
        HomeGuardService service=instance;if(service!=null){service.policy.inputSelected(SystemClock.uptimeMillis());service.cancel();}
        HomeGuardRecovery.cancelHandover();
    }
    static boolean inputTransition(){long now=SystemClock.uptimeMillis();HomeGuardService service=instance;return now<savedInputUntil || service!=null && service.policy.inputTransition(now);}
    static String diagnosticInputState(){long now=SystemClock.uptimeMillis();HomeGuardService service=instance;return "savedInputRemainingMs="+Math.max(0,savedInputUntil-now)+" guardInputRemainingMs="+(service==null?"unknown":service.policy.inputDelay(now))+" guardSettleRemainingMs="+(service==null?"unknown":Math.max(0,service.transitionUntil-now));}
    static void cancelInputTransition(){InputTransitionEvidence.cancelled();boolean transition=inputTransition();savedInputUntil=0;HomeGuardService service=instance;if(service!=null){service.policy.cancelInput();service.transitionUntil=0;if(transition)service.cancel();}}
    // Aerial 1.49: a vendor boot page may cover the first successful takeover much later.
    @android.annotation.SuppressLint("InlinedApi")
    private final Runnable bootRecheck=()->{
        if(!HomeGuardPolicy.bootRecheck(SystemClock.elapsedRealtime()) || !usable() || !HomeGuardState.canShow(this) || allowStock)return;
        String front=lastActivity;long at=lastActivityAt;
        if(usageAllowed(this))try{
            UsageEvents.Event latest=latestUsage(this,HomeGuardPolicy.BOOT_WINDOW_MS);
            if(latest!=null && latest.getTimeStamp()>=wakeAt && latest.getTimeStamp()>=at && latest.getPackageName()!=null && latest.getClassName()!=null){
                front=foreground(latest)?new ComponentName(latest.getPackageName(),latest.getClassName().startsWith(".")?latest.getPackageName()+latest.getClassName():latest.getClassName()).flattenToString():"";at=latest.getTimeStamp();
            }
        }catch(SecurityException|IllegalStateException ignored){}
        // An unknown/other foreground is never converted into a stock-home observation.
        if(at<wakeAt || google.protectedAt(at))return;
        boolean take=HomeGuardPolicy.recheckTarget(state.eventHomes(),front,at,System.currentTimeMillis(),0,state.matchPackage());
        DiagnosticLog.info("home_guard.boot_recheck","decision="+(take?"handover":"foreground_not_stock"));
        if(!bootForeground(front,at) && take)HomeGuardRecovery.launch(this,"开机后原主页复查");
        scheduleBootSource();
    };
    private final Runnable bootHoldCheck=()->bootRecheck.run();
    private boolean bootForeground(String front,long at){
        if(front.isEmpty() || !HomeGuardPolicy.bootRecheck(SystemClock.elapsedRealtime()) || !usable() || !HomeGuardState.canShow(this) || allowStock)return false;
        boolean normal=HomeGuardPolicy.matchesComponent(state.eventHomes(),front,state.matchPackage()),boot=state.bootHomes().contains(front);
        BootAppStore store=new BootAppStore(this);
        store.foreground(front,normal || boot,front.equals(new ComponentName(this,HomeActivity.class).flattenToString()),at);
        if(!normal && !boot){handler.removeCallbacks(bootHoldCheck);return false;}
        if(!HomeGuardPolicy.recheckTarget(java.util.Collections.singleton(front),front,at,System.currentTimeMillis()))return false;
        if(inputTransition()){handler.removeCallbacks(bootHoldCheck);handler.postDelayed(bootHoldCheck,HomeGuardPolicy.INPUT_TRANSITION_MS);return true;}
        long hold=store.stockHoldRemaining(state.bootStockMs());
        if(hold>0){handler.removeCallbacks(handover);handler.removeCallbacks(bootHoldCheck);handler.postDelayed(bootHoldCheck,hold);return true;}
        if(store.covered(at)){
            HomeGuardRecovery.observed("boot",front,"confirmed_stock_cover",System.currentTimeMillis()-at);
            DiagnosticLog.info("home.autostart.cover","event=confirmed_stock_cover retry=once");
            HomeGuardRecovery.launch(this,"开机目标被原桌面覆盖");return true;
        }
        if(boot){HomeGuardRecovery.observed("boot",front,"handover",System.currentTimeMillis()-at);HomeGuardRecovery.launch(this,"已确认的厂商开机页面");return true;}
        return false;
    }
    private final Runnable silentCheck=()->{
        if(sawActivityEvent || state!=null && state.directHomeSelected() || !usable() || !HomeGuardState.canShow(this) || allowStock)return;
        if(!HomeGuardPolicy.xiaomiRecovery(Build.MANUFACTURER,Build.BRAND,Build.VERSION.SDK_INT,BuildConfig.LEGACY_19)
                || !HomeGuardRecovery.restartSilentAccessibility(this))HomeGuardRecovery.rebindIfSilent(this);
    };
    private void scheduleSilentCheck(){
        handler.removeCallbacks(silentCheck);
        if(Build.VERSION.SDK_INT<=23 && state!=null && state.enabled() && !sawActivityEvent)handler.postDelayed(silentCheck,HomeGuardPolicy.DEAF_CHECK_MS);
    }
    private void cancelRecoveryChecks(){handler.removeCallbacks(bootRecheck);handler.removeCallbacks(silentCheck);handler.removeCallbacks(bootSourceCheck);handler.removeCallbacks(bootSourceExpiry);handler.removeCallbacks(bootHoldCheck);handler.removeCallbacks(wakeRecheck);bootRechecksScheduled=false;}
    private final Runnable wakeRecheck=()->{
        if(Build.VERSION.SDK_INT<21 || wakeAt==0 || HomeGuardWake.pending(this)!=wakeAt || !usable() || !HomeGuardState.canShow(this) || allowStock || inputTransition())return;
        HomeGuardWake.cancel(this);
        String front=lastActivity;long at=lastActivityAt;
        UsageEvents.Event latest=latestUsage(this,HomeGuardPolicy.USAGE_LOOKBACK_MS);
        if(latest!=null && latest.getTimeStamp()>=at && latest.getPackageName()!=null && latest.getClassName()!=null){
            front=foreground(latest)?new ComponentName(latest.getPackageName(),latest.getClassName().startsWith(".")?latest.getPackageName()+latest.getClassName():latest.getClassName()).flattenToString():"";
            at=latest.getTimeStamp();
        }
        boolean take=!google.protectedAt(at) && HomeGuardPolicy.recheckTarget(state.recoveryHomes(),front,at,System.currentTimeMillis(),wakeAt,state.matchPackage());
        DiagnosticLog.info("home_guard.wake_recheck","decision="+(take?"handover":"no_current_stock_evidence"));
        if(take)HomeGuardRecovery.launch(this,"待机唤醒原主页复查");
    };
    private boolean restoreWake(){
        long floor=HomeGuardWake.pending(this);if(floor==0 || wakeAt==floor)return false;
        wakeAt=floor;handler.removeCallbacks(wakeRecheck);
        handler.postDelayed(wakeRecheck,Math.min(5000,HomeGuardWake.remaining(this)));
        return true;
    }
    private void scheduleBootRechecks(){
        if(bootRechecksScheduled || state==null || !state.enabled() || !HomeGuardPolicy.bootRecheck(SystemClock.elapsedRealtime()))return;
        bootRechecksScheduled=true;long now=SystemClock.elapsedRealtime();
        for(long point:new long[]{HomeGuardPolicy.BOOT_RECHECK_FIRST_MS,HomeGuardPolicy.BOOT_RECHECK_SECOND_MS})if(now<point)handler.postDelayed(bootRecheck,point-now);
        if(now>=HomeGuardPolicy.BOOT_RECHECK_SECOND_MS)handler.postDelayed(bootRecheck,HomeGuardPolicy.SETTLE_MS);
    }
    private final Runnable usageCheck=new Runnable(){
        // Shared with API19; the usage service exists on API21, before its public constant in API22.
        @android.annotation.SuppressLint({"ObsoleteSdkInt","InlinedApi"})
        @Override public void run(){
            if(Build.VERSION.SDK_INT<21 || !watchUsage())return;
            handler.postDelayed(this,HomeGuardPolicy.USAGE_POLL_MS);
            if(homeResumed||!HomeGuardState.canShow(HomeGuardService.this)||!usable())return;
            usageWorker.execute(()->{
                if(homeResumed||!HomeGuardState.canShow(HomeGuardService.this)||!usable())return;
                UsageEvents.Event latest=latestUsage(HomeGuardService.this,HomeGuardPolicy.USAGE_LOOKBACK_MS);
                if(!foreground(latest)||latest.getTimeStamp()<wakeAt)return;
                handler.post(()->handleUsageEvent(latest));
            });
        }
    };
    @android.annotation.SuppressLint({"ObsoleteSdkInt","InlinedApi"})
    private void handleUsageEvent(UsageEvents.Event latest){
        if(Build.VERSION.SDK_INT<21 || homeResumed || !watchUsage() || !HomeGuardState.canShow(this) || !usable())return;
        // A result queued before standby or the next foreground window can arrive after it.
        if(!HomeGuardPolicy.currentUsage(latest.getTimeStamp(),wakeAt,lastActivityAt))return;
        long now=System.currentTimeMillis();
        String pkg=latest.getPackageName(),cls=latest.getClassName();
        if(pkg==null || cls==null || google.protectedAt(latest.getTimeStamp()))return;
        if(bootForeground(new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),latest.getTimeStamp()))return;
        if(allowStock && !state.observedPackage(pkg) && !pkg.equals(getPackageName()))allowStock(false);
        boolean matchPkg=state.matchPackage();
        if(allowStock){if(HomeGuardPolicy.matches(state.eventHomes(),pkg,cls,matchPkg))HomeGuardRecovery.observed("usage",new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),"allow_original",now-latest.getTimeStamp());return;}
        String previous=lastPackage;lastPackage=pkg;
        if(!HomeGuardPolicy.matches(state.eventHomes(),pkg,cls,matchPkg))return;
        if("com.tianci.tv".equals(previous))transitionUntil=SystemClock.uptimeMillis()+HomeGuardPolicy.SETTLE_MS;
        if(SystemClock.uptimeMillis()<transitionUntil){HomeGuardRecovery.observed("usage",new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),"settling",now-latest.getTimeStamp());return;}
        if(policy.consumeUsage(state.eventHomes(),pkg,cls,latest.getTimeStamp(),now,matchPkg)){
            HomeGuardRecovery.observed("usage",new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),"handover",now-latest.getTimeStamp());
            DiagnosticLog.info("home_guard.usage_takeover","原主页");HomeGuardRecovery.launchObserved(HomeGuardService.this,"用量统计原主页",-1,latest.getTimeStamp());
        }else HomeGuardRecovery.observed("usage",new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),"stale_or_consumed",now-latest.getTimeStamp());
    }
    @android.annotation.SuppressLint({"ObsoleteSdkInt","InlinedApi"})
    private UsageEvents.Event latestUsage(){return latestUsage(this,HomeGuardPolicy.bootRecheck(SystemClock.elapsedRealtime())?HomeGuardPolicy.BOOT_WINDOW_MS:HomeGuardPolicy.USAGE_LOOKBACK_MS);}
    @android.annotation.SuppressLint({"ObsoleteSdkInt","InlinedApi"})
    static UsageEvents.Event latestUsage(Context context,long lookback){
        if(Build.VERSION.SDK_INT<21 || !usageAllowed(context))return null;
        long now=System.currentTimeMillis();UsageEvents.Event latest=null;
        HomeGuardService observer=instance;
        long incompleteAt=observer==null?-1:observer.incompleteWindowElapsed;
        // UsageEvents use wall time, so convert the monotonic boundary at query time.
        long after=incompleteAt<0?Long.MIN_VALUE:now-(SystemClock.elapsedRealtime()-incompleteAt);
        try{
            UsageStatsManager manager=(UsageStatsManager)context.getSystemService(Context.USAGE_STATS_SERVICE);
            UsageEvents events=manager==null?null:manager.queryEvents(now-lookback,now);
            if(events==null)return null;
            UsageEvents.Event event=new UsageEvents.Event();UsageForeground front=new UsageForeground();
            while(events.hasNextEvent()){
                events.getNextEvent(event);
                if(event.getTimeStamp()>after && front.accept(event.getPackageName(),event.getClassName(),event.getEventType(),event.getTimeStamp(),now)){latest=event;event=new UsageEvents.Event();}
            }
        }catch(SecurityException|IllegalStateException failure){return null;}
        return latest;
    }
    static boolean foreground(UsageEvents.Event event){return Build.VERSION.SDK_INT>=21 && event!=null && event.getEventType()==UsageEvents.Event.MOVE_TO_FOREGROUND;}
    static boolean usageRequired(Context c){return new HomeGuardState(c,false).supported() && !new HomeGuardState(c,false).directHomeReady();}
    static boolean usageAllowed(Context c){
        if(Build.VERSION.SDK_INT<21)return false;
        if(!usageRequired(c))return false;
        AppOpsManager manager=(AppOpsManager)c.getSystemService(Context.APP_OPS_SERVICE);
        try{return manager!=null && manager.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),c.getPackageName())==AppOpsManager.MODE_ALLOWED;}
        catch(SecurityException failure){return false;}
    }
    private boolean watchUsage(){return state!=null && state.enabled() && HomeGuardState.canShow(this)
            && (HomeGuardPolicy.usageFallback(Build.VERSION.SDK_INT,BuildConfig.LEGACY_19,state.selected())
                || state.observationRules()!=null && state.observationRules().optBoolean("silentUsage")) && usageAllowed(this);}
    static boolean bootHomeObserved(Context context){
        if(Build.VERSION.SDK_INT<21)return false;
        HomeGuardState state=new HomeGuardState(context,false);UsageEvents.Event latest=latestUsage(context,HomeGuardPolicy.BOOT_WINDOW_MS);
        return foreground(latest) && latest.getTimeStamp()>=HomeGuardWake.pending(context)
                && HomeGuardPolicy.matches(state.eventHomes(),latest.getPackageName(),latest.getClassName(),state.matchPackage());
    }
    private void refreshUsageWatch(){handler.removeCallbacks(usageCheck);if(watchUsage())handler.post(usageCheck);}
    static void homeRequested(){HomeGuardService service=instance;if(service!=null)service.policy.ignoreUsageThrough(System.currentTimeMillis());}
    private final Runnable homeKeyHandover=()->{
        homeActionPending=false;
        if(!homeActionUsable() || !HomeGuardState.canShow(this) || allowStock){
            DiagnosticLog.info("home_guard.home_action_end","observation="+broadcastObservation+" result=conditions_changed");return;
        }
        // An explicit HOME action must not depend on the OEM emitting another window/usage event.
        HomeGuardRecovery.launchHomeAction(this,"HOME 动作",broadcastObservation);
    };
    private final Runnable handover=()->{
        settlingPending=false;boolean patchwallRecovery=patchwallRecoveryPending;patchwallRecoveryPending=false;
        if(Build.VERSION.SDK_INT<21 || !usable() || !HomeGuardState.canShow(this) || allowStock){DiagnosticLog.info("home_guard.settle","source="+settleReason+" decision=conditions_unavailable allowOriginal="+allowStock);return;}
        if(patchwallRecovery){
            String front=lastActivity;long at=lastActivityAt;
            UsageEvents.Event latest=latestUsage(this,HomeGuardPolicy.BOOT_WINDOW_MS);
            if(latest!=null && latest.getTimeStamp()>=at){
                at=latest.getTimeStamp();front=foreground(latest) && latest.getPackageName()!=null && latest.getClassName()!=null
                    ?new ComponentName(latest.getPackageName(),latest.getClassName().startsWith(".")?latest.getPackageName()+latest.getClassName():latest.getClassName()).flattenToString():"";
            }
            boolean take=HomeGuardPolicy.recheckTarget(state.recoveryHomes(),front,at,System.currentTimeMillis(),wakeAt);
            DiagnosticLog.info("home_guard.patchwall_recovery","source="+settleReason+" decision="+(take?"handover":"foreground_not_stock"));
            if(take)HomeGuardRecovery.launch(this,settleReason);
            return;
        }
        UsageEvents.Event latest=latestUsage();
        if(latest!=null && latest.getTimeStamp()<wakeAt)latest=null;
        boolean fresh=latest!=null && latest.getTimeStamp()>=lastActivityAt && latest.getPackageName()!=null && latest.getClassName()!=null;
        boolean matchPkg=state.matchPackage();
        if(google.protectedAt(fresh?latest.getTimeStamp():lastActivityAt))return;
        if(fresh && foreground(latest)){
            String pkg=latest.getPackageName(),cls=latest.getClassName();
            if(bootForeground(new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),latest.getTimeStamp()))return;
            policy.observe(state.eventHomes(),latest.getPackageName(),latest.getClassName(),SystemClock.uptimeMillis(),matchPkg);
        }
        boolean other=fresh && (!foreground(latest) || !HomeGuardPolicy.matches(state.eventHomes(),latest.getPackageName(),latest.getClassName(),matchPkg));
        boolean unknown=HomeGuardPolicy.xiaomi(Build.MANUFACTURER,Build.BRAND) && latest==null && policy.unknown();
        boolean accepted=!other && !unknown && policy.settle(state.eventHomes(),wakeAt==0 && HomeGuardRecovery.unknownAllowed(this),matchPkg);
        DiagnosticLog.info("home_guard.settle","source="+settleReason+" decision="+(accepted?"handover":"policy_skip")+" windowUnknown="+policy.unknown());
        if(accepted)HomeGuardRecovery.launch(this,settleReason);
    };
    private final BroadcastReceiver lifecycle=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            String action=intent.getAction();
            HomeGuardWake.screen(context,action);
            if(!Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(action))DiagnosticLog.info("home_guard.lifecycle","action="+action+" elapsedRealtimeMs="+SystemClock.elapsedRealtime());
            if(Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(action)){
                if(!"homekey".equals(intent.getStringExtra("reason")))return;
                google.clear();cancelInputTransition();
                boolean available=homeActionUsable() && HomeGuardState.canShow(HomeGuardService.this);
                String observation=DiagnosticOperation.nextId(System.currentTimeMillis());
                String problem=HomeGuardState.canShow(HomeGuardService.this)?state.homeActionProblem():"screen_or_unlock_unavailable";
                DiagnosticLog.info("home_guard.home_action","observation="+observation+" received=true conditionsAvailable="+available+" reason="+(problem.isEmpty()?"eligible":problem)+" physicalKeyVerified=false");
                if(!available)return;
                bootSourceUserAction(context,"home_action");
                allowStock(false);cancel();policy.clear();transitionUntil=0;
                broadcastObservation=observation;homeActionPending=true;
                // Let Android dispatch HOME first. A foreground or pending Home is deduplicated centrally.
                handler.postDelayed(homeKeyHandover,250);
                return;
            }
            if(Intent.ACTION_SCREEN_OFF.equals(action)){google.clear();wakeAt=0;stopBootSource("screen_off");handler.removeCallbacks(usageCheck);cancel();cancelRecoveryChecks();HomeGuardRecovery.cancelHandover();policy.clear();lastPackage="";lastActivity="";lastActivityAt=0;updateKeyFilter();return;}
            boolean awakened=restoreWake();
            if(Intent.ACTION_USER_UNLOCKED.equals(action)){state=new HomeGuardState(HomeGuardService.this);BootAppLifecycle.observe(HomeGuardService.this);restoreBootSource();}
            HomeGuardRecovery.ensureBinding(context,"屏幕或解锁");
            if(state.patchwallRecovery())scheduleRecovery("亮屏或解锁");
            else if(awakened || Intent.ACTION_USER_UNLOCKED.equals(action) && HomeGuardPolicy.bootRecheck(SystemClock.elapsedRealtime()))schedule("亮屏或解锁");
            refreshUsageWatch();scheduleBootRechecks();scheduleSilentCheck();updateKeyFilter();
        }
    };
    @Override protected void onServiceConnected(){
        super.onServiceConnected();DiagnosticLog.info("home_guard.service","connected");setConnected(true);state=new HomeGuardState(this);allowStock=state.originalVisit();HomeGuardForceStopDetector.recordConnected(state);
        BootAppLifecycle.observe(this);HomeGuardAdb.watch(this);
        state.preferences.registerOnSharedPreferenceChangeListener(this);
        if(!registered){IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);filter.addAction(Intent.ACTION_USER_PRESENT);filter.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
            if(Build.VERSION.SDK_INT>=24)filter.addAction(Intent.ACTION_USER_UNLOCKED);androidx.core.content.ContextCompat.registerReceiver(this,lifecycle,filter,androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
            IntentFilter packages=new IntentFilter(Intent.ACTION_PACKAGE_CHANGED);packages.addAction(Intent.ACTION_PACKAGE_REPLACED);packages.addAction(Intent.ACTION_PACKAGE_REMOVED);packages.addAction(Intent.ACTION_PACKAGE_ADDED);packages.addDataScheme("package");
            androidx.core.content.ContextCompat.registerReceiver(this,packageChanges,packages,androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);registered=true;}
        if(Build.VERSION.SDK_INT>=21){if(inputDevices==null)inputDevices=new HomeInputDevices(this,this::updateKeyFilter);inputDevices.start(handler);}
        restoreWake();restoreBootSource();refreshUsageWatch();scheduleBootRechecks();updateKeyFilter();
        remoteKeysChanged();HomeGuardRecovery.bindingConnected(this);
        scheduleSilentCheck();
        if(state.enabled())state.status(state.directHomeReady()?"HOME 按键补偿已连接，实体效果待验证":"守护已连接，等待原主页");
        if(state.patchwallRecovery())scheduleRecovery("服务恢复后原桌面复查");
        else if(SystemClock.elapsedRealtime()<HomeGuardPolicy.BOOT_WINDOW_MS || HomeGuardRecovery.unknownAllowed(this))schedule("服务连接");
    }
    private void setConnected(boolean connected){
        if(!connected && instance!=this)return;
        instance=connected?this:null;
        DesktopSwitch.guardConnectionChanged();
    }
    static boolean connected(){return instance!=null;}
    @androidx.annotation.ChecksSdkIntAtLeast(api=28)
    static boolean supportsStandby(){return !BuildConfig.LEGACY_19 && Build.VERSION.SDK_INT>=28;}
    static boolean requestStandby(){
        HomeGuardService service=instance;
        if(service==null || !supportsStandby())return false;
        try{return service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);}
        catch(RuntimeException unavailable){return false;}
    }
    static void dreamChanged(){HomeGuardService service=instance;if(service!=null){service.stopBootSource("dream_changed");service.cancel();service.policy.ignoreUsageThrough(System.currentTimeMillis());service.updateKeyFilter();service.refreshUsageWatch();}}
    static boolean keyFiltering(){HomeGuardService service=instance;return service!=null && service.keyFiltering;}
    static String keyFilterReason(){return instance==null?"service_disconnected":instance.keyFilterReason;}
    static boolean keyFilterCapable(){
        if(Build.VERSION.SDK_INT<21)return false;
        HomeGuardService service=instance;AccessibilityServiceInfo info=service==null?null:service.getServiceInfo();
        return info!=null && (info.getCapabilities()&AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS)!=0;
    }
    static boolean homeResumed(){return homeResumed;}
    static boolean retryAllowed(boolean explicit,long requestedWall){
        HomeGuardService service=instance;
        if(Build.VERSION.SDK_INT<21 || service==null || !(explicit?service.homeActionUsable():service.usable()) || !HomeGuardState.canShow(service)
                || service.allowStock || inputTransition() || homeResumed || HomeGuardRecovery.bindingBlocked(service))return false;
        String front=service.lastActivity;long at=service.lastActivityAt;
        UsageEvents.Event latest=latestUsage(service,HomeGuardPolicy.USAGE_LOOKBACK_MS);
        if(Build.VERSION.SDK_INT>=21 && latest!=null && latest.getTimeStamp()>=at){
            at=latest.getTimeStamp();front=foreground(latest)?new ComponentName(latest.getPackageName(),latest.getClassName().startsWith(".")?latest.getPackageName()+latest.getClassName():latest.getClassName()).flattenToString():"";
        }
        // An explicit action remains valid without a new window, until navigation or newer foreground evidence.
        if(explicit && at<=requestedWall)return true;
        if(service.google.protectedAt(at))return false;
        long now=System.currentTimeMillis();
        return at>=service.wakeAt && at>0 && now>=at && now-at<=HomeGuardPolicy.USAGE_LOOKBACK_MS && HomeGuardPolicy.matchesComponent(service.state.recoveryHomes(),front,service.state.matchPackage());
    }
    static void homeResumed(boolean value){
        homeResumed=value;HomeGuardService service=instance;
        if(service!=null){if(value)service.cancel();service.updateKeyFilter();}
    }
    static void cancelPending(){HomeGuardService service=instance;if(service!=null){Runnable cancel=()->{service.cancel();service.cancelRecoveryChecks();};if(Looper.myLooper()==Looper.getMainLooper())cancel.run();else service.handler.post(cancel);}}
    static void bootCompleted(){HomeGuardService service=instance;if(service!=null){service.schedule("开机完成");service.refreshUsageWatch();service.scheduleBootRechecks();service.scheduleSilentCheck();}}
    static void allowOriginal(){HomeGuardRecovery.cancelHandover();LegacyWindowHomeGuardService.allowOriginal();HomeGuardUsageService.allowOriginal();HomeGuardService service=instance;if(service!=null){HomeGuardWake.cancel(service);service.allowStock(true);service.cancel();}}
    static void homeVisible(){HomeGuardUsageService.visible();HomeGuardService service=instance;if(service!=null){service.allowStock(false);service.lastActivity=new ComponentName(service,HomeActivity.class).flattenToString();service.lastActivityAt=System.currentTimeMillis();service.policy.confirmed();service.cancelLaunch();}}
    private void cancelObservation(){handler.removeCallbacks(googleRedirect);settlingPending=false;handler.removeCallbacks(handover);handler.removeCallbacks(bootHoldCheck);patchwallRecoveryPending=false;}
    private void cancel(){
        cancelCover();cancelLaunch();
    }
    private void cancelLaunch(){
        cancelObservation();handler.removeCallbacks(homeKeyHandover);
        if(homeActionPending)DiagnosticLog.info("home_guard.home_action_end","observation="+broadcastObservation+" result=cancelled_by_state_or_home");
        homeActionPending=false;
    }
    private void schedule(String reason){
        cancelObservation();if(state==null || !state.enabled())return;
        long delay=Math.max(HomeGuardPolicy.SETTLE_MS,policy.inputDelay(SystemClock.uptimeMillis()));
        settlingPending=true;settleReason=reason;transitionUntil=SystemClock.uptimeMillis()+delay;handler.postDelayed(handover,delay);
        scheduleBootSource();
    }
    private void scheduleRecovery(String reason){schedule(reason);patchwallRecoveryPending=state!=null && state.enabled() && state.patchwallRecovery();}
    @Override public void onSharedPreferenceChanged(SharedPreferences preferences,String key){
        if("mode".equals(key) || "home".equals(key) || "firmware".equals(key) || "configured".equals(key) || "observeHome".equals(key) || "directHomeKeys".equals(key) || "routeHome".equals(key) || "routeRevision".equals(key) || "observationRulesRevision".equals(key)){
            HomeGuardRecovery.cancelHandover();HomeGuardRecovery.bindingChanged();
            HomeGuardWake.cancel(this);
            if(HomeGuardState.unlocked(this))new BootAppStore(this).userAction("guard_configuration");
            google.clear();cancel();cancelRecoveryChecks();policy.clear();lastPackage="";allowStock(false);
            if(state.enabled()){schedule("配置恢复");scheduleBootRechecks();scheduleSilentCheck();}refreshUsageWatch();updateKeyFilter();
        }
    }
    private boolean homeActionUsable(){return state!=null && HomeGuardState.unlocked(this) && state.homeActionReady();}
    private boolean usable(){
        if(state==null || !state.enabled())return false;
        if(!HomeGuardState.unlocked(this))return false;
        if(!state.validSelection()){state.status("原主页不可用，请重新配置");return false;}
        if(state.helperActive()){state.status("独立中转助手正在接管");return false;}return true;
    }
    private boolean activity(String pkg,String cls){
        try{getPackageManager().getActivityInfo(new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls),0);return true;}
        catch(PackageManager.NameNotFoundException|SecurityException ignored){return false;}
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event){
        if(event!=null && event.getEventType()==AccessibilityEvent.TYPE_VIEW_CLICKED){cancelCover();HomeGuardRecovery.cancelRetry();HomeGuardWake.cancel(this);stopBootSource("view_click");return;}
        if(event==null || event.getEventType()!=AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || state==null)return;
        if(!state.enabled() || !HomeGuardState.canShow(this)){cancel();return;}
        String pkg=event.getPackageName()==null?null:event.getPackageName().toString(),cls=event.getClassName()==null?null:event.getClassName().toString();
        boolean complete=pkg!=null && !pkg.isEmpty() && cls!=null && !cls.isEmpty();
        if(complete && DesktopFirstSetup.RESOLVER.equals(pkg+"/"+cls))DesktopSwitch.get(this).checkLock();
        boolean googleRoute=GoogleHomeGuard.selected(state.selected());
        if(complete && !(googleRoute && GoogleHomeGuard.gateway(pkg,cls)) && !activity(pkg,cls)){
            if(googleRoute && !getPackageName().equals(pkg) && !HomeTakeoverPlan.GOOGLE.equals(pkg))cancelCover();
            return;
        }
        long now=SystemClock.uptimeMillis(),eventTime=event.getEventTime(),age=now-eventTime;
        if(age<0 || age>HomeGuardPolicy.MAX_AGE_MS){if(complete && HomeGuardPolicy.matches(state.eventHomes(),pkg,cls,state.matchPackage()))HomeGuardRecovery.observed("accessibility",new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),"stale_event",age);return;}
        long wallNow=System.currentTimeMillis(),observedAt=wallNow-age;
        if(observedAt<wakeAt || eventTime<incompleteWindowUptime)return;
        if(!complete){
            if(observedAt<lastActivityAt && lastActivityAt<=wallNow)return;
            // An incomplete window invalidates passive evidence without cancelling an explicit HOME action.
            incompleteWindowUptime=eventTime;incompleteWindowElapsed=SystemClock.elapsedRealtime()-age;lastActivity="";
            cancelCover();policy.invalidateWindow();cancelObservation();updateKeyFilter();return;
        }
        if(googleRoute && observedAt<lastActivityAt && lastActivityAt<=wallNow)return;
        sawActivityEvent=true;lastActivity=new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString();lastActivityAt=observedAt;
        updateKeyFilter();
        if(googleRoute){
            boolean stock=state.eventHomes().contains(lastActivity);
            boolean search=google.observe(pkg,cls,stock,observedAt);
            if(search || !stock && !pkg.equals(getPackageName())){
                cancelCover();cancelObservation();HomeGuardRecovery.cancelRetry();
                policy.ignoreUsageThrough(observedAt);
                if(search){policy.invalidateWindow();return;}
            }
            // Let the single pending check own this cover; a duplicate window cannot re-arm it.
            if(stock && coverCheck!=null)return;
        }
        if(patchwallRecoveryPending && state.recoveryHomes().contains(lastActivity))return;
        if(bootForeground(lastActivity,lastActivityAt))return;
        if(BootSourcePolicy.PLAYER.equals(lastActivity))scheduleBootSource();
        // A delayed usage event must not override a newer settings/player accessibility event.
        policy.ignoreUsageThrough(observedAt);
        boolean matchPkg=state.matchPackage();
        BootAppLifecycle.foreground(this,(pkg.equals(getPackageName()) && cls.equals(HomeActivity.class.getName()))
            || (state.validSelection() && HomeGuardPolicy.matches(state.eventHomes(),pkg,cls,matchPkg)));
        String previous=lastPackage;lastPackage=pkg;
        if(bootSourceDevice() && BootSourcePolicy.PLAYER.equals(lastActivity) && !pkg.equals(previous)
                && (bootSource==null || !bootSource.active(SystemClock.elapsedRealtime())))inputSelected(this);
        if(allowStock && !state.observedPackage(pkg) && !pkg.equals(getPackageName()))allowStock(false);
        if(!HomeGuardPolicy.matches(state.eventHomes(),pkg,cls,matchPkg)){
            if(!googleRoute && settlingPending && HomeGuardPolicy.matchesPackage(state.eventHomes(),pkg))return;
            if(!pkg.equals(getPackageName()))cancelCover();
            policy.observe(state.eventHomes(),pkg,cls,now,matchPkg);
            cancelObservation();if(!pkg.equals(getPackageName()))state.preferences.edit().putBoolean("homeInFront",false).apply();return;
        }
        boolean target=policy.observe(state.eventHomes(),pkg,cls,now,matchPkg);
        if(!usable() || allowStock || !target){
            if(usable() && !allowStock && !target && !googleRoute && HomeGuardRecovery.handoverPending())
                HomeGuardRecovery.stockCoverObserved(this,"原主页重复覆盖",eventTime,observedAt);
            HomeGuardRecovery.observed("accessibility",new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),allowStock?"allow_original":!target?"duplicate_window":"configuration_unavailable",age);return;
        }
        if(policy.inputTransition(now)){HomeGuardRecovery.observed("accessibility",new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),"input_transition",age);schedule("信号源切换");return;}
        // Skyworth's source service may briefly show Home before the actual input player.
        if("com.tianci.tv".equals(previous) || "com.tianci.tv".equals(pkg) || bootSourceDevice() && "com.skyworth.tv".equals(previous) || now<transitionUntil){HomeGuardRecovery.observed("accessibility",new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),"settling",age);schedule("主页稳定期");return;}
        if(policy.consume(state.eventHomes(),now,true,true,true,matchPkg)){
            HomeGuardRecovery.observed("accessibility",lastActivity,googleRoute?"settling":"handover",age);
            if(googleRoute)handler.postDelayed(googleRedirect,150);
            else HomeGuardRecovery.launchObserved(this,"原主页事件",eventTime,observedAt);
        }
        else HomeGuardRecovery.observed("accessibility",new ComponentName(pkg,cls.startsWith(".")?pkg+cls:cls).flattenToString(),"stale_or_consumed",age);
    }
    @Override public void onInterrupt(){DiagnosticLog.info("home_guard.service","interrupted");HomeGuardRecovery.cancelRetry();cancel();cancelRecoveryChecks();}
    @Override public boolean onUnbind(Intent intent){
        if(instance==this)HomeGuardRecovery.cancelRetry();
        handler.removeCallbacks(remoteKeysExpiry);if(inputDevices!=null)inputDevices.stop();homeKeys.reset();
        DiagnosticLog.info("home_guard.service","unbound");
        cancel();cancelRecoveryChecks();handler.removeCallbacks(usageCheck);setConnected(false);
        if(state!=null && state.enabled())state.status("无障碍已断开，等待系统恢复");
        return super.onUnbind(intent);
    }
    @Override public void onDestroy(){
        if(instance==this)HomeGuardRecovery.cancelRetry();
        handler.removeCallbacks(remoteKeysExpiry);if(inputDevices!=null)inputDevices.stop();homeKeys.reset();
        cancel();cancelRecoveryChecks();handler.removeCallbacks(usageCheck);setConnected(false);
        if(state!=null)state.preferences.unregisterOnSharedPreferenceChangeListener(this);
        if(registered){unregisterReceiver(lifecycle);unregisterReceiver(packageChanges);}super.onDestroy();
    }
}
