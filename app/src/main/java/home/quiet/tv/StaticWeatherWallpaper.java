package home.quiet.tv;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;
import home.quiet.components.ComponentRepository;
import home.quiet.components.StaticWeatherPack;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import static home.quiet.components.ComponentManifest.WEATHER_STATIC;

/** Owns only the bitmaps installed in the shared wallpaper image views. */
final class StaticWeatherWallpaper {
    interface Listener {
        void entering();
        void changed(boolean settled);
        void failed();
    }
    private static final int SOLAR_MS=45_000;
    static final class Plan {
        final String group,first,second;
        final float alpha;
        final int edge;
        final boolean rising;
        Plan(String pack,StaticWeatherPack.Frames frames,int edge,boolean lowMemory,boolean rising){
            this.edge=edge;this.rising=rising;
            group=pack+"/"+frames.group;
            first=frames.alpha>=.98f||lowMemory&&frames.alpha>=.5f?frames.second:frames.first;
            second=lowMemory||frames.alpha<=.02f||frames.alpha>=.98f?first:frames.second;
            alpha=first.equals(second)?0:frames.alpha;
        }
        String key(){return group+"/"+first+"/"+second+"/"+Math.round(alpha*1000)+"/"+edge;}
        String frameKey(String file){return group+"/"+file+"/"+edge;}
        boolean sameScene(Plan other){
            // The sun can keep moving while a preview is visible. A different weather group cannot.
            return group.equals(other.group)&&first.equals(other.first)&&second.equals(other.second);
        }
    }

    private final Activity activity;
    private final Handler main;
    private final Executor decoder;
    private final ImageView current,incoming;
    private final LongSupplier idleAfter;
    private final Listener listener;
    private final ComponentRepository components;
    private final boolean lowMemory;
    private final Runnable redraw=this::draw;
    private StaticWeatherPack pack;
    private String generation="",loadedGeneration="",condition;
    private WeatherIllumination light;
    private boolean follow,requested,loading,closed,solarBlend;
    private int request;
    private Plan displayed;
    private String firstKey="",secondKey="";
    private Bitmap first,second;
    private Runnable fade,finishFade;
    private volatile String previewKey="";

    StaticWeatherWallpaper(Activity activity,Handler main,Executor decoder,ImageView current,
            ImageView incoming,LongSupplier idleAfter,Listener listener){
        this.activity=activity;this.main=main;this.decoder=decoder;this.current=current;
        this.incoming=incoming;this.idleAfter=idleAfter;this.listener=listener;
        components=ComponentRepository.get(activity);
        lowMemory=WallpaperImages.staticWeatherLowMemory(activity);
    }

    String previewKey(){return previewKey;}
    boolean showing(){return !previewKey.isEmpty();}
    boolean ready(){
        return requested&&displayed!=null&&generation.equals(loadedGeneration)
            &&displayed.sameScene(plan(displayed.edge));
    }
    private Plan plan(int edge){
        return new Plan(generation,pack.frames(condition,light.altitude,light.rising,follow,light.utc),
            edge,lowMemory,light.rising);
    }

    void update(String packKey,WeatherData weather,long now,boolean dayNight){
        boolean usable=weather!=null&&weather.usable(now);
        update(packKey,usable?WeatherWallpaperScene.key(weather):"cloudy",
            WeatherIllumination.at(now,usable?weather.latitude:Double.NaN,
                usable?weather.longitude:Double.NaN,dayNight,false),dayNight);
    }

    void update(String packKey,String weather,WeatherIllumination illumination,boolean dayNight){
        if(closed||packKey.isEmpty())return;
        boolean changed=!generation.equals(packKey)||!weather.equals(condition)||follow!=dayNight;
        if(changed||light!=null&&light.utc/60000!=illumination.utc/60000){
            generation=packKey;request++;
        }
        // An incoming weather report need not wait for a slow adjustment of the sun.
        // Both visible frames remain owned and the new blend starts at the current opacity.
        if(changed&&solarBlend){
            main.removeCallbacks(fade);
            fade=finishFade=null;
            solarBlend=false;
        }
        condition=weather;light=illumination;follow=dayNight;requested=true;
        draw();
    }

    private void draw(){
        main.removeCallbacks(redraw);
        if(closed||!requested||loading||fade!=null)return;
        if(!generation.equals(loadedGeneration)){
            loadPack();
            return;
        }
        if(pack==null)return;
        Plan plan=plan(WallpaperImages.staticWeatherEdge(activity));
        if(displayed!=null&&plan.key().equals(displayed.key())
                &&Math.round(incoming.getAlpha()*255)==Math.round(plan.alpha*255))return;
        Bitmap base=owned(plan.frameKey(plan.first)),top=plan.alpha==0f?null:owned(plan.frameKey(plan.second));
        if(base!=null&&(plan.alpha==0f||top!=null)){
            transition(plan,base,top);
            return;
        }
        long wait=idleAfter.getAsLong()-SystemClock.uptimeMillis();
        if(wait>0){main.postDelayed(redraw,wait+100);return;}
        loadFrames(plan,base,top);
    }

    private void loadPack(){
        int ticket=request;
        String wanted=generation;
        loading=true;
        decoder.execute(()->{
            StaticWeatherPack parsed=null;
            try(ComponentRepository.Resources files=components.resources(WEATHER_STATIC)){
                if(wanted.equals(files.key()))parsed=files.staticWeatherPack();
            }catch(IOException|RuntimeException error){DiagnosticLog.error("wallpaper.weather_static.index",error);}
            StaticWeatherPack result=parsed;
            main.post(()->{
                loading=false;
                if(closed)return;
                if(ticket==request){
                    if(result==null){listener.failed();return;}
                    pack=result;loadedGeneration=wanted;
                }
                draw();
            });
        });
    }

    private Bitmap owned(String key){
        if(key.equals(firstKey))return first;
        return key.equals(secondKey)?second:null;
    }

    private void loadFrames(Plan plan,Bitmap base,Bitmap top){
        int ticket=request;
        String wanted=generation;
        loading=true;
        decoder.execute(()->{
            Bitmap decodedBase=null,decodedTop=null;
            boolean success=false;
            try(ComponentRepository.Resources files=components.resources(WEATHER_STATIC)){
                if(wanted.equals(files.key())){
                    if(base==null)decodedBase=WallpaperImages.staticWeather(files.file(plan.first),plan.edge);
                    if(plan.alpha>0f&&top==null)decodedTop=WallpaperImages.staticWeather(files.file(plan.second),plan.edge);
                    success=true;
                }
            }catch(IOException|RuntimeException|OutOfMemoryError error){DiagnosticLog.error("wallpaper.weather_static.frame",error);}
            Bitmap a=decodedBase,b=decodedTop;
            boolean ready=success;
            if(!main.post(()->{
                loading=false;
                if(closed||ticket!=request||!requested||!ready){
                    recycle(a);recycle(b);
                    if(!closed&&requested){if(ticket!=request)draw();else listener.failed();}
                    return;
                }
                Bitmap image=a==null?base:a,overlay=b==null?top:b;
                transition(plan,image,overlay);
            })){recycle(a);recycle(b);}
        });
    }

    private Drawable layers(Bitmap base,Bitmap overlay,float alpha){
        Drawable bottom=new BitmapDrawable(activity.getResources(),base);
        if(overlay==null)return bottom;
        Drawable top=new BitmapDrawable(activity.getResources(),overlay);
        top.setAlpha(Math.round(255*alpha));
        return new LayerDrawable(new Drawable[]{bottom,top});
    }

    private void transition(Plan plan,Bitmap a,Bitmap b){
        if(!showing()){present(plan,a,b);return;}
        // Ordinary solar updates reuse both decoded frames, even at the end of a blend.
        if((a==first&&(second==null||b==second||b==null))||(a==second&&b==null)){
            if(b!=null&&second==null)replace(a,b,0f,plan.frameKey(plan.first),plan.frameKey(plan.second));
            float from=incoming.getAlpha(),to=a==second?1f:plan.alpha;
            dissolve(from,to,Math.abs(to-from)<.08f?SOLAR_MS:8000,()->present(plan,a,b));
            return;
        }
        // Keep both scenes at decode resolution. The outgoing layer stays fully opaque.
        current.setImageDrawable(layers(first,second,incoming.getAlpha()));
        incoming.setImageDrawable(layers(a,b,plan.alpha));
        incoming.setAlpha(0f);incoming.setVisibility(View.VISIBLE);
        boolean solarTurn=displayed.rising!=plan.rising&&(second!=null||b!=null);
        int duration=!displayed.group.equals(plan.group)?5000:solarTurn?12000:8000;
        dissolve(0f,1f,duration,()->present(plan,a,b));
    }

    static int opacity(float from,float to,float fraction){
        float eased=fraction*fraction*(3f-2f*fraction);
        return Math.round(255*(from+(to-from)*eased));
    }

    private void dissolve(float from,float to,int duration,Runnable done){
        int levels=Math.abs(Math.round(255*from)-Math.round(255*to));
        if(levels==0){done.run();return;}
        solarBlend=duration==SOLAR_MS;
        long started=SystemClock.uptimeMillis();
        // A minute of dawn can mean just a few alpha levels. Avoid a continuous frame loop.
        int interval=Math.max(lowMemory?50:24,duration/(levels*2));
        finishFade=()->{
            main.removeCallbacks(fade);
            fade=finishFade=null;solarBlend=false;
            done.run();
            if(requested)draw();
        };
        fade=new Runnable(){
            @Override public void run(){
                long elapsed=SystemClock.uptimeMillis()-started;
                if(elapsed>=duration){finishFade.run();return;}
                int alpha=opacity(from,to,elapsed/(float)duration);
                if(alpha!=Math.round(incoming.getAlpha()*255)){
                    incoming.setAlpha(alpha/255f);
                    listener.changed(false);
                }
                if(fade==this)main.postDelayed(this,Math.min(interval,duration-elapsed));
            }
        };
        fade.run();
    }

    private void present(Plan plan,Bitmap a,Bitmap b){
        if(!showing())listener.entering();
        replace(a,b,b==null?0f:plan.alpha,plan.frameKey(plan.first),b==null?"":plan.frameKey(plan.second));
        displayed=plan;previewKey=plan.key();
        listener.changed(true);
    }

    private void replace(Bitmap a,Bitmap b,float alpha,String aKey,String bKey){
        Bitmap oldFirst=first,oldSecond=second;
        first=a;second=b;firstKey=aKey;secondKey=bKey;
        current.setAlpha(1f);current.setImageBitmap(a);
        incoming.setImageBitmap(b);incoming.setAlpha(alpha);
        incoming.setVisibility(b==null?View.GONE:View.VISIBLE);
        if(oldFirst!=a&&oldFirst!=b)release(oldFirst);
        if(oldSecond!=a&&oldSecond!=b)release(oldSecond);
    }

    void pause(){
        requested=false;request++;
        main.removeCallbacks(redraw);
        if(finishFade!=null)finishFade.run();
    }

    /** The ordinary wallpaper pipeline can keep the base as its cover until its own image is ready. */
    void stop(){
        pause();
        if(!showing())return;
        incoming.setImageDrawable(null);incoming.setAlpha(0f);incoming.setVisibility(View.VISIBLE);
        release(second);
        first=second=null;firstKey=secondKey=previewKey="";displayed=null;
    }

    void close(){stop();closed=true;}

    private void release(Bitmap image){
        if(image!=null)androidx.core.view.ViewCompat.postOnAnimation(current,
            ()->androidx.core.view.ViewCompat.postOnAnimation(current,()->recycle(image)));
    }

    private static void recycle(Bitmap image){if(image!=null)image.recycle();}
}
