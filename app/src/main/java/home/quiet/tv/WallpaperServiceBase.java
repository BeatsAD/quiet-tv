package home.quiet.tv;

import android.app.Service;
import android.content.Intent;
import android.os.*;

/** Shared IPC protocol, diagnostic forwarding, and process lifecycle for remote wallpaper services. */
public abstract class WallpaperServiceBase extends Service {
    static final int OPEN=1,VOLUME=2,PAUSE=3,RELEASE=4,SWITCH=6;
    static final int PREPARED=11,FRAME=12,SIZE=13,FAILED=14,RELEASED=15,NOTE=16,LOG=17,SOFTWARE_AVAILABLE=18,RETRY_SOFTWARE=19,LOOP=20,REPORT_LOOP=5;
    static final long OPERATION_TIMEOUT_MS=2500;
    @android.annotation.SuppressLint("StaticFieldLeak") // Retains application context only, once per process.
    private static DiagnosticSession diagnosticSession;
    protected final Handler main=new Handler(Looper.getMainLooper());
    protected Handler worker;
    protected HandlerThread thread;
    private Messenger endpoint;
    protected volatile Messenger reply;
    protected volatile int session;
    protected boolean releasing,terminating,destroyed;

    protected abstract String codecThreadName();
    protected abstract void receive(Message message);

    @Override public void onCreate(){
        super.onCreate();
        if(diagnosticSession==null)diagnosticSession=new DiagnosticSession(this,false);
        thread=new HandlerThread(codecThreadName());
        thread.start();
        worker=new Handler(thread.getLooper());
        endpoint=new Messenger(new Handler(Looper.getMainLooper()){@Override public void handleMessage(Message message){receive(message);}});
    }
    @Override public IBinder onBind(Intent intent){return endpoint.getBinder();}
    protected void diagnostic(boolean error,String event,String detail){diagnostic(session,error,event,detail);}
    protected void diagnostic(int expected,boolean error,String event,String detail){
        Bundle data=new Bundle();data.putBoolean("error",error);data.putString("event",event);data.putString("detail",detail);send(expected,LOG,0,data);
    }
    protected void send(int what,int reason,Bundle data){send(session,what,reason,data);}
    protected void send(int expected,int what,int reason,Bundle data){
        if(expected!=session)return;
        if(data==null)data=new Bundle();
        if(diagnosticSession!=null)data.putString("diagnosticOrigin",diagnosticSession.forwardedOrigin());
        Messenger callback=reply;if(callback==null)return;
        Message message=Message.obtain(null,what,expected,reason);message.setData(data);
        try{callback.send(message);}catch(RemoteException e){main.post(()->terminateProcess("client_died"));}
    }
    protected void terminateProcess(String reason){
        if(terminating)return;terminating=true;
        Bundle data=new Bundle();data.putString("phase",reason);send(NOTE,0,data);
        // Only this manifest-private playback process is terminated. The HOME process stays alive.
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
