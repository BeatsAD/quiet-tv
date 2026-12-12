package home.quiet.tv;

import java.util.concurrent.*;

/** Process-owned connection; checks and management commands share one queue. */
final class AdbConnectionKeeper {
    interface Client {
        boolean available(boolean existing);
        boolean connected();
        int prepare();
        void connect(int attempt,boolean requestAuthorization) throws Exception;
        void check() throws Exception;
        void disconnect();
        boolean retryable();
    }
    enum State { DISCONNECTED, CONNECTING, CONNECTED }
    private final Client client;
    private final ScheduledExecutorService worker;
    private final Runnable changed;
    private ScheduledFuture<?> next;
    private boolean running,connecting,settingsPending,authorizationPending;
    private volatile boolean paused,screenInteractive=true;
    private int generation,bootPortFailures;
    private volatile State state=State.DISCONNECTED;
    private volatile String detail="";
    private volatile long lastFailureElapsed;
    AdbConnectionKeeper(Client client,ScheduledExecutorService worker,Runnable changed){this.client=client;this.worker=worker;this.changed=changed;}
    static long retryDelayMs(boolean failed,int portFailures,long uptimeMs){
        if(!failed||uptimeMs<0||uptimeMs>=60000L)return 30000L;
        if(portFailures<=1)return 2000L;
        if(portFailures==2)return 4000L;
        if(portFailures==3)return 8000L;
        if(portFailures==4)return 15000L;
        return 30000L;
    }
    private static long uptimeMs(){
        try{return android.os.SystemClock.elapsedRealtime();}
        catch(RuntimeException|LinkageError unavailable){return -1L;}
    }
    State state(){return state==State.CONNECTED && !client.connected()?State.DISCONNECTED:state;}
    String detail(){return detail;}
    void request(){request("lifecycle");}
    void request(String trigger){requestConnection(false,trigger);}
    /** Settings observers may flip at daemon-restart pace; a recent failed attempt backs off instead of restorming. */
    synchronized void requestFromSettings(){
        if(paused)return;
        if(running){settingsPending=true;return;}
        long failed=lastFailureElapsed;
        long remaining=failed<=0?0:30000-(uptimeMs()-failed);
        if(remaining<=0){request("settings_observer");return;}
        if(next!=null)return;
        DiagnosticLog.info("adb.connection.deferred","trigger=settings_observer delayMs="+remaining);
        next=worker.schedule(()->request("settings_backoff_elapsed"),remaining,TimeUnit.MILLISECONDS);
    }
    void requestAuthorization(){
        synchronized(this){
            paused=false;
            if(running){authorizationPending=true;return;}
            requestConnection(true,"user_authorization");
        }
    }
    boolean paused(){return paused;}
    synchronized void setScreenInteractive(boolean interactive){
        if(screenInteractive==interactive)return;
        screenInteractive=interactive;
        if(!interactive){
            if(next!=null){next.cancel(false);next=null;}
        }else if(!paused&&!running&&next==null){
            next=worker.schedule(()->request("screen_on"),500L,TimeUnit.MILLISECONDS);
        }
    }
    synchronized void pause(){paused=true;disconnect();}
    synchronized void checkConnected(){if(client.connected())requestConnection(false,"connected_check");}
    private synchronized void requestConnection(boolean requestAuthorization,String trigger){
        if(paused || running)return;
        if(next!=null){next.cancel(false);next=null;}
        running=true;int request=++generation;
        DiagnosticLog.info("adb.connection.request","trigger="+trigger+" generation="+request+" authorizationRequested="+requestAuthorization);
        if(!client.connected()){state=State.CONNECTING;detail="正在连接本机 ADB";changed.run();}
        worker.execute(()->check(request,requestAuthorization));
    }
    synchronized void disconnect(){
        if(next!=null){next.cancel(false);next=null;}
        DiagnosticLog.info("adb.connection.disconnect","reason="+(paused?"paused":"requested"));
        generation++;running=false;settingsPending=false;authorizationPending=false;bootPortFailures=0;state=State.DISCONNECTED;detail="";
        // A handshake must not block its own cancellation. Package writes keep deferred release.
        if(connecting)client.disconnect();else worker.execute(client::disconnect);
        changed.run();
    }
    private void check(int request,boolean requestAuthorization){
        synchronized(this){if(request!=generation)return;}
        State before=state;String previousDetail=detail;boolean retry=false,failed=false;
        State result;String explanation;boolean connected=client.connected();
        String action=connected?"verify_existing":"connect";
        try{
            if(!client.available(connected)){
                action="unavailable";
                client.disconnect();result=State.DISCONNECTED;explanation="系统 ADB 未开启或用户尚未解锁";
            }else{
                int attempt;
                synchronized(this){
                    if(request!=generation)return;
                    attempt=connected?0:client.prepare();connecting=!connected;
                }
                // Preparation and cancellation share the lock; a cancelled token cannot reopen a transport.
                if(connected)client.check();else client.connect(attempt,requestAuthorization);
                lastFailureElapsed=0;result=State.CONNECTED;explanation="已核对本机与当前用户";retry=true;
            }
        }catch(Exception failure){
            action+="_failed_"+failure.getClass().getSimpleName();
            failed=true;retry=client.retryable();
            // A lost live transport can recover on the next enabled notification.
            // Keep the existing backoff for failed new connections and identity rejection.
            lastFailureElapsed=connected && retry?0:uptimeMs();
            client.disconnect();result=State.DISCONNECTED;
            explanation=failure.getMessage()==null?"ADB 连接未完成":failure.getMessage();
        }finally{synchronized(this){connecting=false;}}
        boolean recheck,authorize;
        long delay=0;
        synchronized(this){
            if(request!=generation){client.disconnect();return;}
            if(!failed||!retry)bootPortFailures=0;
            else bootPortFailures++;
            authorize=authorizationPending && result!=State.CONNECTED;
            authorizationPending=false;
            running=false;state=result;detail=explanation;
            recheck=!authorize && settingsPending && (!failed || retry);
            settingsPending=false;
            if(authorize){
                requestConnection(true,"user_authorization_pending");
            }else if(retry&&screenInteractive){
                delay=retryDelayMs(failed,bootPortFailures,uptimeMs());
                next=worker.schedule(()->request("periodic_retry"),delay,TimeUnit.MILLISECONDS);
            }
        }
        DiagnosticLog.info("adb.connection.result","generation="+request+" state="+result+" action="+action+" nextRetryMs="+delay);
        if(state!=before || !detail.equals(previousDetail))changed.run();
        if(recheck)synchronized(this){if(request==generation)requestFromSettings();}
    }
}
