package home.quiet.tv;

import android.net.Uri;
import android.os.*;
import android.view.Surface;
import java.io.IOException;

/** Bound-only Media3 process. Its main Looper can retire a blocked codec without stopping HOME. */
public class WallpaperService extends WallpaperServiceBase {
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
    private volatile int switchId=1;
    // Only the codec Looper owns these fields.
    private WallpaperEngine player;
    private Surface output;
    @Override protected String codecThreadName(){return "QuietTV-media3-codec";}
    @Override protected void receive(Message message){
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
    @Override public void onDestroy(){
        destroyed=true;
        // A disconnected client cannot acknowledge release. Death retires all native ownership.
        if(session!=0)terminateProcess("client_unbound");else thread.quit();
        super.onDestroy();
    }
}
