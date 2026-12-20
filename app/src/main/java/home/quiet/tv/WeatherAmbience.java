package home.quiet.tv;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import java.io.IOException;

/** A single quiet loop, owned only by the visible dynamic HOME wallpaper. */
final class WeatherAmbience implements AudioManager.OnAudioFocusChangeListener {
    private final Context context;
    private final AudioManager audio;
    private MediaPlayer player;
    private int track;
    private boolean focused,interrupted;
    private Object focusRequest;

    WeatherAmbience(Context context){
        this.context=context.getApplicationContext();
        audio=(AudioManager)this.context.getSystemService(Context.AUDIO_SERVICE);
    }
    static final int RAIN=1,STORM=2;
    static int track(String scene){
        switch(scene){
            case "storm":return STORM;
            case "lightRain":case "rain":case "heavyRain":case "torrentialRain":return RAIN;
            default:return 0;
        }
    }
    void play(String scene){
        int wanted=track(scene);
        if(audio==null||wanted==track)return;
        boolean changing=focused&&!interrupted;
        stop();
        if(wanted==0)return;
        // Leave other audio undisturbed and retry when the weather refreshes.
        if(!changing&&audio.isMusicActive())return;
        track=wanted;
        try(AssetFileDescriptor file=home.quiet.components.MediaPacks.get(context).sound(wanted==STORM?"weather_storm.ogg":"weather_rain.ogg")){
            player=new MediaPlayer();
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setDataSource(file.getFileDescriptor(),file.getStartOffset(),file.getLength());
            player.setLooping(true);
            player.setVolume(.12f,.12f);
            player.setOnErrorListener((failed,what,extra)->{if(player==failed)release();return true;});
            player.setOnPreparedListener(ready->{
                if(ready!=player)return;
                try{
                    if(!changing&&audio.isMusicActive()){stop();return;}
                    if(Build.VERSION.SDK_INT>=26){
                        focusRequest=Api26.request(this);
                        focused=Api26.take(audio,focusRequest)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                    }else{
                        focused=audio.requestAudioFocus(this,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN)
                            ==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                    }
                    if(!focused){release();return;}
                    ready.start();
                }catch(RuntimeException unavailable){release();}
            });
            player.prepareAsync();
        }catch(IOException|RuntimeException unavailable){release();}
    }
    @Override public void onAudioFocusChange(int change){
        if(!focused||player==null)return;
        try{
            if(change==AudioManager.AUDIOFOCUS_LOSS)release();
            else if(change<0){
                player.pause();interrupted=true;
            }else if(change==AudioManager.AUDIOFOCUS_GAIN&&interrupted){
                interrupted=false;
                player.start();
            }
        }catch(RuntimeException unavailable){release();}
    }
    void stop(){release();}
    private void release(){
        track=0;
        if(player!=null){player.release();player=null;}
        interrupted=false;
        if(focused){
            focused=false;
            if(Build.VERSION.SDK_INT>=26&&focusRequest!=null)Api26.abandon(audio,focusRequest);
            else audio.abandonAudioFocus(this);
        }
        focusRequest=null;
    }
    @androidx.annotation.RequiresApi(26)
    private static final class Api26 {
        static Object request(WeatherAmbience listener){
            return new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(listener).build();
        }
        static int take(AudioManager audio,Object request){return audio.requestAudioFocus((AudioFocusRequest)request);}
        static void abandon(AudioManager audio,Object request){audio.abandonAudioFocusRequest((AudioFocusRequest)request);}
    }
}
