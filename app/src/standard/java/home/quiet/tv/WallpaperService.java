package home.quiet.tv;

import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.*;
import android.view.Surface;
import java.io.IOException;

/** Bound-only Media3 process. Its main Looper can retire a blocked codec without stopping HOME. */
public class WallpaperService extends Service {
    static final int OPEN=1,VOLUME=2,PAUSE=3,RELEASE=4,SWITCH=6;
    static final int PREPARED=11,FRAME=12,SIZE=13,FAILED=14,RELEASED=15,NOTE=16,LOG=17,SOFTWARE_AVAILABLE=18,RETRY_SOFTWARE=19,LOOP=20,REPORT_LOOP=5;
    static final long OPERATION_TIMEOUT_MS=2500;
    static boolean localPlayback(int sdk,String manufacturer,String model,String device){
        // 1.3.2 rendered in HOME on this device; 1.3.3 fails before its first remote frame.
        // Keep the exception model/API scoped; the evidence does not isolate one firmware.
        return sdk==22&&"xiaomi".equalsIgnoreCase(manufacturer)&&"MiTV-ANTL0".equals(model)
            &&"starwars".equals(device);
    }
    static WallpaperPlayback.LocalPlayer localPlayer(android.content.Context source,Handler worker,Surface surface,Uri uri,int rotation,String context,boolean softwareOnly,VideoWallpaperPlayer.PlaybackEvents events){
        if(!localPlayback(Build.VERSION.SDK_INT,Build.MANUFACTURER,Build.MODEL,Build.DEVICE))return null;
        return new WallpaperEngine(source,worker,surface,uri,rotation,context,softwareOnly,events,(error,event,detail)->{
            if(error)DiagnosticLog.error(event,detail,null);else DiagnosticLog.info(event,detail);
        });
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private Handler worker;
    private HandlerThread thread;
    private Messenger endpoint;
    private volatile Messenger reply;
    private volatile int session;
    private volatile int switchId=1;
    private boolean releasing,terminating,destroyed;
    // Only the codec Looper owns these fields.
    private WallpaperEngine player;
    private Surface output;
    @android.annotation.SuppressLint("StaticFieldLeak") // DiagnosticSession retains the application context only, once per process.
    private static DiagnosticSession diagnosticSession;
    @Override public void onCreate(){
        super.onCreate();if(diagnosticSession==null)diagnosticSession=new DiagnosticSession(this,false);thread=new HandlerThread("QuietTV-media3-codec");thread.start();worker=new Handler(thread.getLooper());
        endpoint=new Messenger(new Handler(Looper.getMainLooper()){@Override public void handleMessage(Message message){receive(message);}});
    }
    @Override public IBinder onBind(Intent intent){return endpoint.getBinder();}
    private void receive(Message message){
        if(terminating||destroyed||releasing)return;
        Bundle data=message.getData();data.setClassLoader(Surface.class.getClassLoader());
        if(message.what==OPEN){if(session!=0)return;session=message.arg1;reply=message.replyTo;}
        if(message.arg1!=session)return;
        switch(message.what){
            case OPEN:guarded("open",done->{open(data);done.run();});break;
            case SWITCH:guarded("switch",done->{switchSource(data);done.run();});break;
            case VOLUME:guarded("volume",done->{if(player!=null)player.setVolume(data.getInt("volume"));done.run();});break;
            case PAUSE:guarded("pause",done->{if(player!=null)player.setPaused(data.getBoolean("enabled"));done.run();});break;
            case RELEASE:
                releasing=true;
                guarded("release",done->{
                    Runnable retired=()->{
                        player=null;if(output!=null){output.release();output=null;}
                        main.post(()->{send(RELEASED,0,null);session=0;reply=null;releasing=false;done.run();});
                    };
                    if(player==null)retired.run();else player.release(retired);
                });break;
        }
    }
    private interface CodecCall {void run(Runnable completed)throws IOException;}
    private void guarded(String phase,CodecCall call){
        Runnable deadline=()->terminateProcess(phase+"_timeout");
        main.postDelayed(deadline,OPERATION_TIMEOUT_MS);
        worker.post(()->{
            try{call.run(()->main.removeCallbacks(deadline));}
            catch(IOException|RuntimeException e){
                diagnostic(true,"wallpaper.video.remote_error","phase="+phase+" "+VideoDiagnostics.failureDetails(e));
                send(FAILED,(e instanceof IOException?VideoWallpaperPlayer.Failure.FILE:VideoWallpaperPlayer.Failure.DECODE).ordinal(),null);
                main.post(()->terminateProcess(phase+"_failed"));
            }
        });
    }
    private void open(Bundle data)throws IOException{
        output=data.getParcelable("surface");
        if(output==null||!output.isValid())throw new IOException("Missing playback output");
        final int openedSession=session;
        switchId=data.getInt("switchId",1);
        player=new WallpaperEngine(this,worker,output,Uri.parse(data.getString("uri")),data.getInt("rotation"),data.getString("context"),data.getBoolean("softwareOnly"),new VideoWallpaperPlayer.PlaybackEvents(){
            @Override public void looped(){sendEvent(openedSession,LOOP,0,null);}
            @Override public void ready(){sendEvent(openedSession,FRAME,0,null);}
            @Override public void softwareDecoderAvailable(boolean available){sendEvent(openedSession,SOFTWARE_AVAILABLE,available?1:0,null);}
            @Override public void retrySoftware(){sendEvent(openedSession,RETRY_SOFTWARE,0,null);}
            @Override public void failed(VideoWallpaperPlayer.Failure reason){sendEvent(openedSession,FAILED,reason.ordinal(),null);}
            @Override public void size(int width,int height,float ratio){Bundle size=new Bundle();size.putInt("width",width);size.putInt("height",height);size.putFloat("pixelRatio",ratio);sendEvent(openedSession,SIZE,0,size);}
        },(error,event,detail)->diagnostic(openedSession,error,event,detail));
        player.setVolume(data.getInt("volume"));player.setPaused(data.getBoolean("paused"));player.prepare();
    }
    private void switchSource(Bundle data)throws IOException{
        if(player==null)throw new IOException("No active player");
        String uri=data.getString("uri");
        if(uri==null||uri.isEmpty())throw new IOException("Missing switch uri");
        switchId=data.getInt("switchId",switchId+1);
        player.switchSource(Uri.parse(uri),data.getString("context",""),data.getInt("volume"),data.getBoolean("paused"));
    }
    private void sendEvent(int expected,int what,int reason,Bundle data){
        if(data==null)data=new Bundle();
        data.putInt("switchId",switchId);
        send(expected,what,reason,data);
    }
    private void diagnostic(boolean error,String event,String detail){diagnostic(session,error,event,detail);}
    private void diagnostic(int expected,boolean error,String event,String detail){
        Bundle data=new Bundle();data.putBoolean("error",error);data.putString("event",event);data.putString("detail",detail);send(expected,LOG,0,data);
    }
    private void send(int what,int reason,Bundle data){send(session,what,reason,data);}
    private void send(int expected,int what,int reason,Bundle data){
        if(expected!=session)return;
        if(data==null)data=new Bundle();if(diagnosticSession!=null)data.putString("diagnosticOrigin",diagnosticSession.forwardedOrigin());
        Messenger callback=reply;if(callback==null)return;
        Message message=Message.obtain(null,what,expected,reason);if(data!=null)message.setData(data);
        try{callback.send(message);}catch(RemoteException e){main.post(()->terminateProcess("client_died"));}
    }
    protected void terminateProcess(String reason){
        if(terminating)return;terminating=true;
        Bundle data=new Bundle();data.putString("phase",reason);send(NOTE,0,data);
        android.os.Process.killProcess(android.os.Process.myPid());
    }
    @Override public void onDestroy(){
        destroyed=true;
        // A disconnected client cannot acknowledge release. Death retires all native ownership.
        if(session!=0)terminateProcess("client_unbound");else thread.quit();
        super.onDestroy();
    }
}
