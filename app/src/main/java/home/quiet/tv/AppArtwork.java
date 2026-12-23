package home.quiet.tv;

import android.content.Context;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Build;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/** One local artwork policy for the home, Dock editor and sorting preview. */
final class AppArtwork {
    static final int WIDTH=360,HEIGHT=203,NEUTRAL=0xff505966;
    private static final int MAX_DISK_CACHE_FILES=160;
    private static final long MAX_DISK_CACHE_BYTES=12L*1024*1024;
    private static final int PRUNE_EVERY_WRITES=12;
    private static final long STALE_TMP_MS=10L*60*1000;
    private static final java.util.concurrent.atomic.AtomicInteger CACHE_WRITES=new java.util.concurrent.atomic.AtomicInteger();
    private static final Pattern CACHE_SUFFIX=Pattern.compile("_[0-9]+_[0-9]+\\.jpg");
    private static final ExecutorService CACHE_WRITER=newCacheWriter();

    static ThreadPoolExecutor newCacheWriter(){
        // Each pending write retains a bitmap. Skip excess cache writes without delaying rendering.
        return new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4),
            task->{Thread t=new Thread(task,"quiet-artwork-cache");t.setDaemon(true);return t;},
            new ThreadPoolExecutor.DiscardPolicy());
    }

    static Bitmap load(Context context,ResolveInfo info){
        return load(context,info,0L,usesIcon(context));
    }
    static boolean usesIcon(Context context){return !"rectangle".equals(new DesktopSettingsStore(context).iconShape());}
    static Bitmap load(Context context,ResolveInfo info,long lastUpdateTime,boolean useIcon){
        String pkg=info.activityInfo.packageName;
        Bitmap artwork=confirmedCustom(context,pkg);
        if(artwork!=null)return artwork;
        int targetWidth=width(context);
        String cacheId=useIcon?pkg+"-icon":pkg;
        if(lastUpdateTime>0L){
            Bitmap cached=readDiskCache(context,cacheId,lastUpdateTime,targetWidth);
            if(cached!=null)return cached;
        }
        Bitmap rendered=original(context,info,targetWidth,useIcon);
        if(lastUpdateTime>0L&&rendered!=null){
            final Context appContext=context.getApplicationContext();
            CACHE_WRITER.execute(()->writeDiskCache(appContext,cacheId,lastUpdateTime,targetWidth,rendered));
        }
        return rendered;
    }
    private static java.io.File cacheFile(Context context,String pkg,long stamp,int width){
        java.io.File dir=new java.io.File(context.getCacheDir(),"artwork");
        String safe=pkg.replaceAll("[^A-Za-z0-9._-]","_");
        return new java.io.File(dir,safe+"_"+stamp+"_"+width+".jpg");
    }
    private static Bitmap readDiskCache(Context context,String pkg,long stamp,int width){
        java.io.File file=cacheFile(context,pkg,stamp,width);
        if(!file.isFile())return null;
        try{return BitmapFactory.decodeFile(file.getAbsolutePath());}
        catch(RuntimeException|OutOfMemoryError ignored){return null;}
    }
    private static void writeDiskCache(Context context,String pkg,long stamp,int width,Bitmap bitmap){
        if(bitmap==null||bitmap.isRecycled())return;
        String safe=pkg.replaceAll("[^A-Za-z0-9._-]","_");
        java.io.File dir=new java.io.File(context.getCacheDir(),"artwork");
        if(!dir.isDirectory()&&!dir.mkdirs())return;
        java.io.File file=new java.io.File(dir,safe+"_"+stamp+"_"+width+".jpg");
        java.io.File tmp=new java.io.File(dir,file.getName()+".tmp");
        boolean committed=false;
        try(java.io.FileOutputStream out=new java.io.FileOutputStream(tmp)){
            if(!bitmap.isRecycled()&&bitmap.compress(Bitmap.CompressFormat.JPEG,90,out)){
                out.flush();
                if(tmp.renameTo(file))committed=true;
                else tmp.delete();
            }else tmp.delete();
        }catch(java.io.IOException|RuntimeException ignored){
            tmp.delete();
        }
        if(committed){
            String current=file.getName();
            java.io.File[] existing=dir.listFiles();
            if(existing!=null){
                for(java.io.File old:existing){
                    String name=old.getName();
                    if(obsoleteCacheEntry(name,current,safe)&&old.isFile())old.delete();
                }
            }
            if(CACHE_WRITES.incrementAndGet()%PRUNE_EVERY_WRITES==0)pruneDiskCache(dir);
        }
    }
    static boolean obsoleteCacheEntry(String name,String current,String safe){
        return !name.equals(current)&&name.startsWith(safe)
            &&CACHE_SUFFIX.matcher(name).region(safe.length(),name.length()).matches();
    }
    private static void pruneDiskCache(java.io.File dir){
        java.io.File[] files=dir.listFiles();
        if(files==null||files.length==0)return;
        long now=System.currentTimeMillis();
        java.util.ArrayList<java.io.File> images=new java.util.ArrayList<>(files.length);
        long totalBytes=0L;
        for(java.io.File file:files){
            if(!file.isFile())continue;
            String name=file.getName();
            if(name.endsWith(".tmp")){
                long modified=file.lastModified();
                if(modified>0L&&now-modified>=STALE_TMP_MS)file.delete();
            }else if(name.endsWith(".jpg")){
                images.add(file);
                totalBytes+=file.length();
            }
        }
        if(images.size()<=MAX_DISK_CACHE_FILES&&totalBytes<=MAX_DISK_CACHE_BYTES)return;
        java.util.Collections.sort(images,(a,b)->{
            long da=a.lastModified(),db=b.lastModified();
            return da<db?-1:(da>db?1:0);
        });
        int remaining=images.size();
        for(java.io.File file:images){
            if(remaining<=MAX_DISK_CACHE_FILES&&totalBytes<=MAX_DISK_CACHE_BYTES)break;
            long size=file.length();
            if(file.delete()){
                totalBytes-=size;
                remaining--;
            }
        }
    }
    static Bitmap original(Context context,ResolveInfo info,int outputWidth,boolean useIcon){
        PackageManager pm=context.getPackageManager();Drawable banner=null;
        ActivityInfo activity=info.activityInfo;
        if(!useIcon&&Build.VERSION.SDK_INT>=21){banner=resource(pm,activity.applicationInfo,activity.getBannerResource());if(banner==null)banner=activity.loadBanner(pm);}
        Drawable art=useIcon?resource(pm,activity.applicationInfo,activity.applicationInfo.icon):banner;
        if(art==null)art=resource(pm,activity.applicationInfo,activity.getIconResource());
        if(art==null)art=info.loadIcon(pm);
        if(art==null)art=new QuickControlIcon("app-window");
        return useIcon?NativeAppIcon.render(art,outputWidth):render(art,banner!=null,outputWidth);
    }

    static Bitmap thumbnail(Context context,String pkg,Drawable fallback,int outputWidth,boolean useIcon){
        java.io.File file=AppCoverStore.get(context).file(pkg);
        if(file!=null&&(!LegacyIconRecovery.supported()||LegacyIconRecovery.get(context).confirmed(pkg,file.getName()))){
            try{Bitmap image=AppCoverImages.load(file,outputWidth);if(image!=null)return image;}
            catch(RuntimeException|OutOfMemoryError unavailable){android.util.Log.w("QuietTV","Custom cover unavailable; using original artwork");}
        }
        ResolveInfo entry=new HomeAppCatalog(context).find(pkg);
        if(entry!=null)return original(context,entry,outputWidth,useIcon);
        synchronized(fallback){return useIcon?NativeAppIcon.render(fallback,outputWidth):render(fallback,false,outputWidth);}
    }

    static Bitmap load(Context context,String pkg,ApplicationInfo info,boolean useIcon){
        Bitmap custom=confirmedCustom(context,pkg);if(custom!=null)return custom;
        Drawable icon=info==null?null:resource(context.getPackageManager(),info,info.icon);
        if(icon==null && info!=null)icon=info.loadIcon(context.getPackageManager());
        if(icon==null)icon=new QuickControlIcon("app-window");
        return useIcon?NativeAppIcon.render(icon,width(context)):render(icon,false,width(context));
    }

    static Drawable originalIcon(Context context,String pkg)throws PackageManager.NameNotFoundException{
        PackageManager pm=context.getPackageManager();ResolveInfo entry=new HomeAppCatalog(context).find(pkg);
        ApplicationInfo app=entry==null?pm.getApplicationInfo(pkg,0):entry.activityInfo.applicationInfo;
        Drawable icon=resource(pm,app,entry==null?app.icon:entry.activityInfo.getIconResource());
        if(icon==null)icon=entry==null?app.loadIcon(pm):entry.loadIcon(pm);
        return icon==null?new QuickControlIcon("app-window"):icon;
    }

    static boolean displayedAsContain(Context context,String pkg){
        AppCoverStore covers=AppCoverStore.get(context);
        return covers.contain(pkg)&&(!LegacyIconRecovery.supported()
            ||LegacyIconRecovery.get(context).confirmed(pkg,covers.key(pkg)));
    }

    static Bitmap desktopCover(Context context,String pkg,Bitmap image){
        try{return AppCoverImages.desktopBacking(image,AppCoverStore.get(context).artworkForm(pkg));}
        catch(OutOfMemoryError unavailable){return image;}
    }

    static String previewRevision(Context context){
        return LegacyIconRecovery.supported()?LegacyIconRecovery.get(context).signature():"";
    }

    private static Bitmap confirmedCustom(Context context,String pkg){
        java.io.File file=AppCoverStore.get(context).file(pkg);
        if(file==null||LegacyIconRecovery.supported()&&!LegacyIconRecovery.get(context).confirmed(pkg,file.getName()))return null;
        return decodeCustom(context,file);
    }

    static Bitmap custom(Context context,String pkg){return custom(context,pkg,null);}
    static Bitmap custom(Context context,String pkg,String expected){
        java.io.File file=AppCoverStore.get(context).file(pkg);
        return file==null||expected!=null&&!expected.equals(file.getName())?null:decodeCustom(context,file);
    }
    private static Bitmap decodeCustom(Context context,java.io.File file){
        try{return AppCoverImages.load(file,width(context));}
        catch(RuntimeException|OutOfMemoryError e){android.util.Log.w("QuietTV","Custom cover unavailable; using original artwork");return null;}
    }

    private static Drawable resource(PackageManager pm,ApplicationInfo app,int id){
        if(id==0)return null;
        try{return Build.VERSION.SDK_INT>=15?pm.getResourcesForApplication(app).getDrawableForDensity(id,android.util.DisplayMetrics.DENSITY_XXHIGH):pm.getResourcesForApplication(app).getDrawable(id);}
        catch(PackageManager.NameNotFoundException|android.content.res.Resources.NotFoundException|SecurityException e){return null;}
    }
    static int width(Context context){
        android.app.ActivityManager memory=(android.app.ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        return targetWidth(context.getResources().getDisplayMetrics().widthPixels,memory==null || UiCompat.lowRam(memory),memory==null?0:memory.getMemoryClass());
    }
    static int targetWidth(int screenWidth,boolean lowRam,int memoryMb){
        if(lowRam || memoryMb<256)return WIDTH;
        return Math.max(WIDTH,Math.min(720,Math.round(WIDTH*screenWidth/1920f)));
    }

    static Bitmap render(Drawable art,boolean banner){return render(art,banner,WIDTH);}
    private static Bitmap render(Drawable art,boolean banner,int outputWidth){
        float ratio=outputWidth/(float)WIDTH;int outputHeight=Math.round(HEIGHT*ratio);
        int limitWidth=banner?outputWidth:Math.round(116*ratio),limitHeight=banner?outputHeight:Math.round(116*ratio);
        int nativeWidth=art==null?1:Math.max(1,art.getIntrinsicWidth()),nativeHeight=art==null?1:Math.max(1,art.getIntrinsicHeight());
        int width=nativeWidth,height=nativeHeight;
        float scale=Math.min(limitWidth/(float)width,limitHeight/(float)height);
        width=Math.max(1,Math.round(width*scale));height=Math.max(1,Math.round(height*scale));
        Bitmap source=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        // Changing bounds alone does not scale fixed-size layers, insets or bitmap gravity.
        // Scale their original coordinate space instead, without allocating a full-size bitmap.
        if(art!=null){Rect bounds=new Rect(art.getBounds());try{Canvas drawing=new Canvas(source);drawing.scale(width/(float)nativeWidth,height/(float)nativeHeight);art.setBounds(0,0,nativeWidth,nativeHeight);art.draw(drawing);}finally{art.setBounds(bounds);}}
        Bitmap result=Bitmap.createBitmap(outputWidth,outputHeight,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(result);
        int bg=background(source,banner);
        if(banner){
            canvas.drawColor(bg);
        }else{
            int[] tones=gradientColors(bg);
            Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
            fill.setShader(new LinearGradient(0,0,outputWidth*.35f,outputHeight,tones[0],tones[1],Shader.TileMode.CLAMP));
            canvas.drawRect(0,0,outputWidth,outputHeight,fill);
            fill.setShader(new RadialGradient(outputWidth*.5f,outputHeight*.36f,outputWidth*.58f,0x26ffffff,0x00ffffff,Shader.TileMode.CLAMP));
            canvas.drawRect(0,0,outputWidth,outputHeight,fill);

            Paint shadowPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
            shadowPaint.setMaskFilter(new BlurMaskFilter(Math.max(1f,5f*ratio),BlurMaskFilter.Blur.NORMAL));
            int[] offset=new int[2];
            Bitmap shadow=source.extractAlpha(shadowPaint,offset);
            shadowPaint.setMaskFilter(null);
            shadowPaint.setColor(0x3a000000);
            canvas.drawBitmap(shadow,(outputWidth-width)/2f+offset[0],(outputHeight-height)/2f+offset[1]+2.5f*ratio,shadowPaint);
            shadow.recycle();
        }
        canvas.drawBitmap(source,(outputWidth-width)/2f,(outputHeight-height)/2f,new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG));
        source.recycle();return result;
    }

    static int[] gradientColors(int baseColor){
        float[] top=new float[3],bottom=new float[3];
        Color.colorToHSV(baseColor,top);
        System.arraycopy(top,0,bottom,0,3);
        top[1]=Math.max(0f,top[1]-.06f);
        top[2]=Math.min(.76f,top[2]+.10f);
        bottom[1]=Math.min(.75f,bottom[1]+.04f);
        bottom[2]=Math.max(.16f,bottom[2]-.13f);
        return new int[]{Color.HSVToColor(top),Color.HSVToColor(bottom)};
    }

    static int background(Bitmap source,boolean banner){
        // Alpha-weighted bins ignore transparent padding and isolated accent pixels.
        int sw=source.getWidth(),sh=source.getHeight();
        Bitmap sampled=source;
        if(sw>32||sh>32){
            float scale=Math.min(32f/sw,32f/sh);
            sampled=Bitmap.createScaledBitmap(source,Math.max(1,Math.round(sw*scale)),Math.max(1,Math.round(sh*scale)),true);
        }
        int w=sampled.getWidth(),h=sampled.getHeight();
        int[] pixels=new int[w*h];
        sampled.getPixels(pixels,0,w,0,0,w,h);
        if(sampled!=source)sampled.recycle();
        int[] weight=new int[4096];long[] red=new long[4096],green=new long[4096],blue=new long[4096];
        float[] hsv=new float[3];int total=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            if(banner && x>1 && y>1 && x<w-2 && y<h-2)continue;
            int color=pixels[y*w+x],alpha=Color.alpha(color);if(alpha<128)continue;total+=alpha;
            if(!banner){Color.colorToHSV(color,hsv);if(hsv[1]<.16f || hsv[2]<.15f)continue;}
            int r=Color.red(color),g=Color.green(color),b=Color.blue(color),bin=(r>>4<<8)|(g>>4<<4)|(b>>4);
            weight[bin]+=alpha;red[bin]+=(long)r*alpha;green[bin]+=(long)g*alpha;blue[bin]+=(long)b*alpha;
        }
        int best=0;for(int i=1;i<weight.length;i++)if(weight[i]>weight[best])best=i;
        int count=weight[best];if(count==0 || !banner && count<total*.02f)return NEUTRAL;
        int color=Color.rgb((int)(red[best]/count),(int)(green[best]/count),(int)(blue[best]/count));
        if(banner)return color;
        Color.colorToHSV(color,hsv);hsv[1]=Math.min(hsv[1],.65f);hsv[2]=Math.max(.3f,Math.min(hsv[2],.6f));return Color.HSVToColor(hsv);
    }
}
