package home.quiet.tv;

import android.content.*;
import android.net.*;
import android.os.*;
import java.util.concurrent.*;

/** Owns foreground requests; generation checks prevent old cities replacing newer selections. */
final class WeatherController {
    interface Listener{void changed(WeatherData data,String message,boolean loading);}
    private final Context context;
    private final boolean chinese;
    private final Listener listener;
    private final WeatherStore store;
    private final WeatherClient client;
    private final WeatherLocationResolver locations;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=SerialWorker.daemon("quiet-weather",30);
    private final Runnable refresh=()->refresh(false);
    private final Runnable ageTick=new Runnable(){public void run(){if(active){render();main.postDelayed(this,60000);}}};
    private final BroadcastReceiver network=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(connected())refresh(false);}};
    private WeatherData data;
    private Future<?> request,forecastRequest;
    private Runnable forecastChanged;
    // Home and Settings may briefly overlap. Count on the main thread, read from the phone server.
    private static volatile int forecastLoads;
    private boolean reportingForecast,refreshQueued;
    static boolean forecastLoading(){return forecastLoads>0;}
    private void updateForecastStatus(){
        boolean pending=active&&forecastChanged!=null&&(loading||refreshQueued||forecastRequest!=null);
        if(reportingForecast==pending)return;
        reportingForecast=pending;
        forecastLoads+=pending?1:-1;
    }
    private int forecastGeneration;
    private long nextForecastAttempt;
    private DiagnosticOperation diagnostic;
    private boolean active,loading,rateLimited,screensaverWeather,wallpaperWeather;
    private int generation;
    private long nextAttempt;
    private static long lastAttempt;
    private String key="",error="";
    WeatherController(Context context,boolean chinese,Listener listener){
        this.context=context;this.chinese=chinese;this.listener=listener;store=new WeatherStore(context);locations=new WeatherLocationResolver(context);client=new WeatherClient(context);
    }
    private String tr(String zh,String en){return chinese?zh:en;}
    void resume(){
        if(active)return;active=true;
        String selected=store.key(chinese);if(!selected.equals(key)){key=selected;nextForecastAttempt=0;if(!rateLimited)nextAttempt=0;error="";}
        data=store.cached(chinese); // Settings may have refreshed the same city while Home was paused.
        context.registerReceiver(network,new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        refresh(false);main.postDelayed(ageTick,60000);
    }
    void pause(){
        if(!active)return;active=false;context.unregisterReceiver(network);main.removeCallbacks(refresh);main.removeCallbacks(ageTick);
        cancel();
    }
    void destroy(){pause();worker.shutdownNow();}
    private boolean needed(){return store.enabled()||screensaverWeather||wallpaperWeather;}
    void screensaverWeather(boolean enabled){
        if(screensaverWeather==enabled)return;screensaverWeather=enabled;
        if(needed()){render();refresh(false);}else{main.removeCallbacks(refresh);cancel();render();}
    }
    void wallpaperWeather(boolean enabled,Runnable onForecast){
        if(wallpaperWeather==enabled&&(forecastChanged==null)==(onForecast==null))return;
        wallpaperWeather=enabled;forecastChanged=onForecast;
        if(onForecast==null)cancelForecast();
        else nextForecastAttempt=0;
        if(needed()){render();refresh(false);}else{main.removeCallbacks(refresh);cancel();render();}
    }
    String errorMessage(){return error;}
    void syncSelection(){
        if(!active)return;
        if(!store.key(chinese).equals(key)){
            settingsChanged();
            return;
        }
        WeatherData cached=store.cached(chinese);
        if(cached!=null&&(data==null||data.fetchedAt!=cached.fetchedAt)){
            cancel();data=cached;error="";nextForecastAttempt=0;refresh(false);
        }
    }
    void settingsChanged(){cancel();nextForecastAttempt=0;key=store.key(chinese);data=store.cached(chinese);if(!rateLimited)nextAttempt=0;error="";render();refresh(true);}
    void refresh(boolean force){
        main.removeCallbacks(refresh);
        refreshQueued=false;
        if(!active||!needed()||loading){skip(loading?"already_loading":"inactive_or_not_needed");render();return;}
        long elapsed=SystemClock.elapsedRealtime(),now=System.currentTimeMillis();
        if(elapsed<nextAttempt&&(!force||rateLimited)){skip(rateLimited?"rate_limited":"backoff");schedule(nextAttempt-elapsed);render();return;}
        if(!force&&data!=null&&data.usable(now)&&now-data.fetchedAt>=0&&now-data.fetchedAt<WeatherData.REFRESH_MS){if(DiagnosticProbe.allow("weather.cache",60000))DiagnosticLog.info("weather.cache","fresh=true ageMs="+(now-data.fetchedAt));schedule(WeatherData.REFRESH_MS-(now-data.fetchedAt));render();return;}
        if(!connected()){DiagnosticLog.info("weather.refresh.skipped","reason=offline");error=tr("天气暂不可用","Weather unavailable");render();return;}
        // A remote cannot create a burst by repeatedly pressing Refresh.
        if(lastAttempt>0&&elapsed-lastAttempt<10000){
            schedule(10000-(elapsed-lastAttempt));
            refreshQueued=true;
            render();
            return;
        }
        String provider=store.provider();diagnostic=new DiagnosticOperation("weather.refresh","automatic="+store.automatic()+" provider="+(java.util.Arrays.asList("auto","qweather","uapi","openweather","openmeteo").contains(provider)?provider:"other"));lastAttempt=elapsed;cancelForecast();loading=true;error="";render();final int version=++generation;final String selected=key;
        if(store.automatic())locations.resolve(location->{
            if(!active||version!=generation)return;
            fetch(version,selected,"",location);
        });else fetch(version,selected,store.adcode(),null);
    }
    private void fetch(int version,String selected,String adcode,android.location.Location location){
        final DiagnosticOperation trace=diagnostic;if(trace!=null)trace.stage("FETCH");
        request=worker.submit(()->{
            try{
                WeatherRegions.Region place=store.automatic()?null:store.selected();
                if(!store.automatic()&&place==null)throw new WeatherClient.ApiException(404,0);
                if(place!=null&&!place.located())try{place=client.resolve(place);}catch(java.io.IOException|org.json.JSONException e){if(Thread.currentThread().isInterrupted())return;}
                final WeatherRegions.Region resolved=place;
                WeatherData result=location==null?client.weather(place,store.provider(),store.meteoFallback(),adcode.isEmpty()?"ip":"manual",chinese)
                    :client.locatedWeather(location.getLatitude(),location.getLongitude(),store.provider(),store.meteoFallback(),chinese);
                main.post(()->{if(!accept(version,selected)){if(trace!=null)trace.finish("CANCELLED","stale_result");return;}loading=false;data=result;
                    if(resolved!=null&&resolved.located()){store.select(resolved);key=store.key(chinese);}
                    store.save(chinese,result);if(trace!=null)trace.finish("COMPLETED","cache_updated");nextAttempt=0;rateLimited=false;error="";render();schedule(WeatherData.REFRESH_MS);});
            }catch(java.io.IOException|org.json.JSONException e){
                if(trace!=null)trace.finish("FAILED",e.getClass().getSimpleName());DiagnosticLog.error("weather.refresh.failed",e);
                main.post(()->{
                    if(!accept(version,selected))return;loading=false;
                    long delay=5*60*1000L;
                    error=tr("天气暂不可用","Weather unavailable");
                    if(e instanceof WeatherClient.ApiException){WeatherClient.ApiException api=(WeatherClient.ApiException)e;
                        if(api.status==404)error=tr("此来源暂不支持该地点，请更换地点或天气来源","This source cannot resolve the place. Choose another place or source.");
                        if(api.status==503)error=tr("所选天气源未配置，请切换来源","The selected source is not configured. Choose another source.");
                        if(api.status==429){rateLimited=true;delay=Math.max(WeatherData.REFRESH_MS,api.retryAfterMs);error=tr("天气更新受限，请稍后再试","Weather refresh limited. Try later.");}
                    }
                    nextAttempt=SystemClock.elapsedRealtime()+delay;render();schedule(delay);
                });
            }
        });
    }
    private void skip(String reason){if(DiagnosticProbe.allow("weather.skipped",60000))DiagnosticLog.info("weather.refresh.skipped","reason="+reason);}
    private boolean accept(int version,String selected){return active&&version==generation&&selected.equals(store.key(chinese));}
    private void schedule(long delay){main.removeCallbacks(refresh);if(active&&needed())main.postDelayed(refresh,Math.max(1000,delay));}
    private void cancel(){if(diagnostic!=null)diagnostic.finish("CANCELLED","inactive_or_settings_changed");++generation;cancelForecast();locations.cancel();if(request!=null)request.cancel(true);client.cancel();loading=false;refreshQueued=false;updateForecastStatus();}
    private void cancelForecast(){
        if(forecastRequest==null)return;
        ++forecastGeneration;
        forecastRequest.cancel(true);
        forecastRequest=null;
        client.cancel();
    }
    private void updateForecast(WeatherData current){
        if(!active||forecastChanged==null||loading||current==null||forecastRequest!=null||
                SystemClock.elapsedRealtime()<nextForecastAttempt)return;
        long now=System.currentTimeMillis();
        WeatherForecast saved=store.forecast(current,now);
        if(saved!=null&&!saved.legacy&&now-saved.fetchedAt<WeatherData.REFRESH_MS)return;
        if(!connected())return;
        final int version=generation,attempt=++forecastGeneration;
        final String selected=key,provider=store.provider();
        forecastRequest=worker.submit(()->{
            WeatherForecast result;
            try{result=client.forecast(current,provider,chinese);}
            catch(java.io.IOException|org.json.JSONException unavailable){result=null;}
            final WeatherForecast pair=result;
            main.post(()->{
                if(attempt!=forecastGeneration)return;
                forecastRequest=null;
                updateForecastStatus();
                if(!accept(version,selected)||forecastChanged==null||current!=data)return;
                if(pair==null){
                    nextForecastAttempt=SystemClock.elapsedRealtime()+5*60*1000L;
                }else store.saveForecast(current,pair);
                forecastChanged.run();
            });
        });
    }
    private boolean connected(){ConnectivityManager manager=(ConnectivityManager)context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);NetworkInfo info=manager==null?null:manager.getActiveNetworkInfo();return info!=null&&info.isConnected();}
    private void render(){
        if(!needed()){listener.changed(null,"",false);return;}
        WeatherData visible=data!=null&&data.usable(System.currentTimeMillis())?data:null;
        // Failed refreshes are explicit even while a recent cached value is retained.
        String message=visible!=null?(!error.isEmpty()||visible.stale(System.currentTimeMillis())?tr("未更新","Not updated"):""):error;
        if(visible==null&&message.isEmpty()&&!loading)message=tr("天气暂不可用","Weather unavailable");
        updateForecast(visible);
        updateForecastStatus();
        listener.changed(visible,message,loading);
    }
}
