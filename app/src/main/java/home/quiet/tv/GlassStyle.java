package home.quiet.tv;

import android.content.Context;
import android.content.SharedPreferences;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Map;

/** One application-wide glass preference, including the former Dock switch. */
final class GlassStyle implements SharedPreferences.OnSharedPreferenceChangeListener {
    static final String KEY="glass-style";
    static final String[] IDS={"translucent","frosted","liquid"};
    enum Mode {
        TRANSLUCENT(IDS[0]), FROSTED(IDS[1]), LIQUID(IDS[2]);

        final String id;
        Mode(String id){this.id=id;}

        static Mode find(Object value){
            for(Mode mode:values())if(mode.id.equals(value))return mode;
            return null;
        }
    }

    interface Listener {void glassChanged(boolean samplingChanged);}
    private static GlassStyle instance;
    private final SharedPreferences preferences;
    private final ArrayList<WeakReference<Listener>> listeners=new ArrayList<>();
    private volatile Mode mode;
    private volatile int revision;
    @Override public void onSharedPreferenceChanged(SharedPreferences prefs,String key){
        if(key!=null&&!KEY.equals(key)&&!"global-glass".equals(key)&&!"dock-glass".equals(key))return;
        Mode next=read(prefs);
        if(next==mode)return;
        boolean samplingChanged=(next==Mode.TRANSLUCENT)!=(mode==Mode.TRANSLUCENT);
        mode=next;
        if(samplingChanged)++revision;
        if(next==Mode.TRANSLUCENT)WallpaperBackdropCache.clearGlass();
        ArrayList<Listener> targets=new ArrayList<>();
        synchronized(listeners){for(Iterator<WeakReference<Listener>> it=listeners.iterator();it.hasNext();){Listener target=it.next().get();if(target==null)it.remove();else targets.add(target);}}
        for(Listener target:targets)target.glassChanged(samplingChanged);
    }
    // SharedPreferences holds listeners weakly; keep the listener alive through this singleton.
    private GlassStyle(Context context){preferences=context.getSharedPreferences("desktop-settings",0);mode=read(preferences);preferences.registerOnSharedPreferenceChangeListener(this);}
    static synchronized GlassStyle get(Context context){if(instance==null)instance=new GlassStyle(context.getApplicationContext());return instance;}
    static Mode read(SharedPreferences preferences){return read(preferences.getAll());}
    static Mode read(Map<String,?> values){
        Mode saved=Mode.find(values.get(KEY));
        if(saved!=null)return saved;
        Object legacy=values.get("global-glass");
        if(!(legacy instanceof Boolean))legacy=values.get("dock-glass");
        return Boolean.FALSE.equals(legacy)?Mode.TRANSLUCENT:Mode.FROSTED;
    }
    static boolean liquidActive(){return instance!=null && instance.mode==Mode.LIQUID;}
    Mode mode(){return mode;}
    static boolean rendering(Mode mode){return mode!=Mode.TRANSLUCENT&&!SettingsFocusMotion.reduced();}
    boolean rendering(){return rendering(mode);}
    static boolean refracting(Mode mode){
        return mode==Mode.LIQUID&&android.os.Build.VERSION.SDK_INT>=29&&rendering(mode);
    }
    boolean refracting(){return refracting(mode);}
    int revision(){return revision;}
    boolean valid(int value){return value==revision&&rendering();}
    void observe(Listener listener){synchronized(listeners){for(Iterator<WeakReference<Listener>> it=listeners.iterator();it.hasNext();){Listener current=it.next().get();if(current==null)it.remove();else if(current==listener)return;}listeners.add(new WeakReference<>(listener));}}
    void forget(Listener listener){synchronized(listeners){for(Iterator<WeakReference<Listener>> it=listeners.iterator();it.hasNext();){Listener current=it.next().get();if(current==null||current==listener)it.remove();}}}
}
