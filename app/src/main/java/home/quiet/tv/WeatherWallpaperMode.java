package home.quiet.tv;

import android.content.Context;
import home.quiet.components.ComponentRepository;
import static home.quiet.components.ComponentManifest.WEATHER_STATIC;

final class WeatherWallpaperMode {
    private WeatherWallpaperMode(){}
    private static volatile String failedPack="";

    static void rendererFailed(Context context){
        failedPack=ComponentRepository.get(context).readyKey("weather");
    }

    private static boolean dynamicAvailable(Context context){
        String failed=failedPack;
        return WallpaperGpuSupport.available(context)
            &&(failed.isEmpty()||!failed.equals(ComponentRepository.get(context).readyKey("weather")));
    }

    static boolean supported(Context context){
        return WallpaperGpuSupport.available(context)||ComponentRepository.get(context).reason(WEATHER_STATIC).isEmpty();
    }

    static boolean gpuReady(Context context){
        return dynamicAvailable(context)&&ComponentRepository.get(context).isReady("weather");
    }

    static boolean staticReady(Context context){return ComponentRepository.get(context).isReady(WEATHER_STATIC);}

    static boolean ready(Context context){return gpuReady(context)||staticReady(context);}

    static String selected(Context context){
        return select(WallpaperStore.get(context).preferStaticWeather(),gpuReady(context),staticReady(context));
    }

    static String select(boolean preferStatic,boolean dynamicReady,boolean staticReady){
        if(staticReady&&(preferStatic||!dynamicReady))return WEATHER_STATIC;
        return dynamicReady?"weather":"";
    }

    static boolean available(Context context,String id){
        return WEATHER_STATIC.equals(id)?staticReady(context):"weather".equals(id)&&gpuReady(context);
    }

    static String downloadId(Context context){
        if(!dynamicAvailable(context))return WEATHER_STATIC;
        ComponentRepository repository=ComponentRepository.get(context);
        if(!repository.isReady("weather")&&"failed".equals(repository.state("weather").optString("state")))
            return WEATHER_STATIC;
        return "weather";
    }

    static String downloadHint(Context context){
        return "weather".equals(downloadId(context))?"请先下载动态天气壁纸组件":"请先下载静态天气壁纸组件";
    }
}
