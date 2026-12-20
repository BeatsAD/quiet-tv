package home.quiet.tv;

import android.app.Activity;
import android.content.Context;
import android.media.*;
import android.os.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Three original sound sets, each with move/confirm/back cues, mono PCM16 at 44.1kHz.
 * No external recordings. Never changes volume or requests audio focus. */
final class KeySounds {
    private static final long MAX_CUE_AGE_MS=250;
    private static final ExecutorService worker=SerialWorker.daemon("quiet-key-sounds",30);
    private static final AtomicBoolean movePending=new AtomicBoolean();
    private static final AtomicInteger stopGeneration=new AtomicInteger();
    private static int previewGeneration=-1; // UI thread only
    private static volatile KeySounds instance;
    private static final int[] RESOURCES={R.raw.key_move,R.raw.key_confirm,R.raw.key_back,
        R.raw.key_bell_move,R.raw.key_bell_confirm,R.raw.key_bell_back,
        R.raw.key_drop_move,R.raw.key_drop_confirm,R.raw.key_drop_back};
    private final Context app;
    private final DesktopSettingsStore settings;
    private final AudioManager audio;
    private final SoundPool pool;
    private final int[] ids=new int[9];
    private final boolean[] loaded=new boolean[9];
    private final KeySoundPolicy policy=new KeySoundPolicy();
    private int playing;
    private int waitingSample=-1;
    private Runnable waitingCue;
    private String lastSkip="";
    private KeySounds(Context app,DesktopSettingsStore settings){
        this.app=app;this.settings=settings;audio=(AudioManager)app.getSystemService(Context.AUDIO_SERVICE);
        pool=Build.VERSION.SDK_INT>=21?Api21.create():new SoundPool(1,AudioManager.STREAM_MUSIC,0);
        pool.setOnLoadCompleteListener((p,id,status)->worker.execute(()->{
            for(int i=0;i<ids.length;i++)if(ids[i]==id){
                loaded[i]=status==0;
                DiagnosticLog.info("input.sound.loaded","sound="+i+" status="+status);
                if(waitingSample==i){
                    Runnable cue=waitingCue;
                    clearWaiting();
                    if(loaded[i])cue.run();
                }
            }
        }));
        ensureThemeLoaded(settings.keySoundTheme().ordinal());
    }
    private void ensureThemeLoaded(int themeOrdinal){
        int base=Math.max(0,Math.min(2,themeOrdinal))*3;
        try{
            for(int i=base;i<base+3;i++){
                if(ids[i]==0){
                    ids[i]=pool.load(app,RESOURCES[i],1);
                    if(ids[i]==0)throw new IllegalStateException("Sound resource unavailable");
                }
            }
        }catch(RuntimeException failure){pool.release();throw failure;}
    }
    private static KeySounds prepareOnWorker(Context app,KeySoundTheme choice){
        if(instance!=null)return instance;
        long started=SystemClock.uptimeMillis();
        try{
            if(!HomeGuardState.unlocked(app))return null;
            DesktopSettingsStore settings=new DesktopSettingsStore(app);
            if(choice!=null||settings.keySounds())instance=new KeySounds(app,settings);
        }
        catch(RuntimeException failure){DiagnosticLog.error("input.sound.unavailable",failure);}
        finally{
            long elapsed=SystemClock.uptimeMillis()-started;
            if(elapsed>=100)DiagnosticLog.info("input.sound.prepare_slow","elapsedMs="+elapsed);
        }
        return instance;
    }
    static void prepare(Context context){
        if(instance!=null)return;
        Context app=context.getApplicationContext();
        worker.execute(()->prepareOnWorker(app,null));
    }
    static void play(Context context,int sound){
        queue(context,sound,null,stopGeneration.get());
    }
    static void preview(Activity activity,String choice){
        KeyFeedback.ownSound();
        KeyFeedback.ownMove(activity.getWindow().getDecorView());
        previewGeneration=playChoice(activity,choice);
    }
    static void cancelPreview(){
        // The selection may already have been saved here or on the phone. Keep its confirmation.
        if(stopGeneration.compareAndSet(previewGeneration,previewGeneration+1))stopOnWorker(previewGeneration+1);
    }
    static int playChoice(Context context,String choice){
        int generation=stop();
        if(KeySoundTheme.valid(choice))queue(context,KeySoundPolicy.CONFIRM,KeySoundTheme.from(choice),generation);
        return generation;
    }
    private static void queue(Context context,int sound,KeySoundTheme theme,int generation){
        boolean move=sound==KeySoundPolicy.MOVE;
        if(move&&!movePending.compareAndSet(false,true))return;
        Context app=context.getApplicationContext();
        long requested=SystemClock.uptimeMillis();
        worker.execute(()->{
            try{
                if(generation!=stopGeneration.get()||SystemClock.uptimeMillis()-requested>MAX_CUE_AGE_MS)return;
                KeySounds ready=prepareOnWorker(app,theme);
                if(ready!=null&&generation==stopGeneration.get())ready.play(sound,generation,requested,theme);
            }finally{if(move)movePending.set(false);}
        });
    }
    private void play(int sound,int generation,long requested,KeySoundTheme theme){
        long start=SystemClock.uptimeMillis(),playback=start;
        try{
            if(generation!=stopGeneration.get()||start-requested>MAX_CUE_AGE_MS)return;
            // An explicit tone can be auditioned before saving. Navigation passes no theme.
            boolean enabled=theme!=null||settings.keySounds();
            if(!enabled){skipped("disabled");return;}
            int ordinal=(theme==null?settings.keySoundTheme():theme).ordinal();
            int sample=ordinal*3+sound;
            ensureThemeLoaded(ordinal);
            if(!loaded[sample]){
                // A new tone's first audition can arrive before SoundPool has decoded its sample.
                if(theme!=null){
                    waitingSample=sample;
                    waitingCue=()->play(sound,generation,requested,theme);
                }else skipped("not_loaded");
                return;
            }
            boolean audible=audio!=null&&audio.getStreamVolume(AudioManager.STREAM_MUSIC)>0;
            if(Build.VERSION.SDK_INT>=23&&audio!=null)audible&=!Api23.muted(audio);
            playback=SystemClock.uptimeMillis();
            if(generation!=stopGeneration.get()||playback-requested>MAX_CUE_AGE_MS)return;
            if(!audible){skipped("media_muted");return;}
            if(!policy.allow(sound,requested,enabled,audible,loaded[sample]))return;
            stopPlaying();
            float volume=sound==KeySoundPolicy.MOVE?.28f:.38f;
            playing=pool.play(ids[sample],volume,volume,sound==KeySoundPolicy.MOVE?0:1,0,1);
            if(playing==0)skipped("stream_rejected");else lastSkip="";
        }catch(RuntimeException failure){DiagnosticLog.error("input.sound.unavailable",failure);}
        finally{
            long elapsed=SystemClock.uptimeMillis()-start;
            if(elapsed>=100)DiagnosticLog.info("input.sound.play_slow","elapsedMs="+elapsed+" beforePlayMs="+(playback-start));
        }
    }
    private void skipped(String reason){if(!reason.equals(lastSkip)){lastSkip=reason;DiagnosticLog.info("input.sound.skipped","reason="+reason);}}
    private void clearWaiting(){waitingSample=-1;waitingCue=null;}
    private void stopPlaying(){clearWaiting();if(playing!=0){pool.stop(playing);playing=0;}}
    static int stop(){
        int generation=stopGeneration.incrementAndGet();
        stopOnWorker(generation);
        return generation;
    }
    private static void stopOnWorker(int generation){
        KeySounds current=instance;
        if(current!=null)worker.execute(()->{
            if(generation!=stopGeneration.get())return;
            try{current.stopPlaying();}
            catch(RuntimeException failure){DiagnosticLog.error("input.sound.unavailable",failure);}
        });
    }
    @androidx.annotation.RequiresApi(21)
    private static final class Api21 {
        static SoundPool create(){return new SoundPool.Builder().setMaxStreams(1).setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();}
    }
    @androidx.annotation.RequiresApi(23)
    private static final class Api23 {
        static boolean muted(AudioManager audio){return audio.isStreamMute(AudioManager.STREAM_MUSIC);}
    }
}
