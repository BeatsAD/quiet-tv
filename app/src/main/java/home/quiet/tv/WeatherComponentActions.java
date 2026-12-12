package home.quiet.tv;

import android.content.Context;
import home.quiet.components.ComponentRepository;
import java.io.IOException;
import org.json.JSONObject;
import static home.quiet.components.ComponentManifest.WEATHER_STATIC;

/** All local and authenticated remote entries use the same wallpaper transition. */
final class WeatherComponentActions {
    private static volatile String pendingTask="";

    static boolean pending(){return !pendingTask.isEmpty();}

    static boolean busy(JSONObject state){
        String status=state.optString("state");
        return "checking".equals(status)||"downloading".equals(status)||"verifying".equals(status);
    }

    static synchronized void downloadAndUse(Context context)throws IOException{
        Context app=context.getApplicationContext();
        ComponentRepository repository=ComponentRepository.get(app);
        WallpaperStore store=WallpaperStore.get(app);
        long version=store.manualVersion();
        if(repository.isReady(WEATHER_STATIC)){
            activate(app,version);
            return;
        }
        String task=repository.start(WEATHER_STATIC);
        if(task.equals(pendingTask))return;
        pendingTask=task;
        // The choice belongs to this transfer, even if the settings page goes away.
        repository.observe(new ComponentRepository.Listener(){
            @Override public void changed(){
                JSONObject state=repository.state(WEATHER_STATIC);
                boolean same=task.equals(state.optString("taskId"));
                if(same&&busy(state))return;
                repository.remove(this);
                synchronized(WeatherComponentActions.class){
                    if(!task.equals(pendingTask))return;
                    pendingTask="";
                }
                if(!same||!"ready".equals(state.optString("state"))||!state.optBoolean("ready"))return;
                try{activate(app,version);}
                catch(IOException error){
                    DiagnosticLog.error("wallpaper.weather_static.activate",error);
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(()->android.widget.Toast
                        .makeText(app,"静态天气壁纸已下载，请在壁纸设置中重新选择",android.widget.Toast.LENGTH_LONG).show());
                }
            }
        });
    }

    static synchronized void cancel(Context context,String id){
        if(WEATHER_STATIC.equals(id))pendingTask="";
        ComponentRepository.get(context).cancel(id);
    }

    private static void activate(Context app,long version)throws IOException{
        WallpaperStore store=WallpaperStore.get(app);
        synchronized(store){
            if(store.manualVersion()!=version)return;
            WallpaperCatalog current=store.snapshot();
            store.background("weather",current.current,current.rotationSeconds,current.weatherDayNight);
        }
        PhoneSettingsSession.get(app).configurationChanged();
    }

    static void uninstall(Context context,String id)throws IOException{
        Context app=context.getApplicationContext();
        boolean staticWeather=home.quiet.components.ComponentManifest.WEATHER_STATIC.equals(id);
        boolean wasStatic=HomeActivity.staticWeatherDisplayed();
        ComponentRepository.get(app).uninstallWeather(id,()->{
            if(staticWeather?wasStatic||!WeatherWallpaperMode.gpuReady(app):!WeatherWallpaperMode.staticReady(app))
                WallpaperStore.get(app).removeWeather();
            PhoneSettingsSession.get(app).configurationChanged();
        });
    }
}
