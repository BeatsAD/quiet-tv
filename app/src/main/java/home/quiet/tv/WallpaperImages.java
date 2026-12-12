package home.quiet.tv;

import android.content.Context;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;

final class WallpaperImages {
    private static final int IMPORT_LONG_EDGE=3840,IMPORT_SHORT_EDGE=2160;
    private static final java.util.Set<String> checkedBlackPosters=java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private WallpaperImages() {}
    static InputStream open(Context context,WallpaperStore store,WallpaperCatalog.Entry entry) throws IOException {
        if(entry.video()){
            if(!entry.custom())return context.getAssets().open("wallpapers/"+entry.id+".jpg");
            File poster=store.poster(entry.id);
            return new FileInputStream(poster);
        }
        if(WallpaperCatalog.DAILY.equals(entry.id)){
            WallpaperCatalog state=store.snapshot();WallpaperCatalog.DailyImage image=state.dailyImages.get(state.dailySource);
            if(store.cached(image))return new FileInputStream(store.dailyFile(image.source,image.slot));
            return open(context,store,state.find(state.dailyFallback()));
        }
        if(WallpaperCatalog.BUILTIN.equals(entry.id)){
            return context.getAssets().open(WallpaperCatalog.BUILTIN+".jpg");
        }
        return entry.custom()?new FileInputStream(store.file(entry.id)):context.getAssets().open("wallpapers/"+entry.id+".jpg");
    }
    static Bitmap decode(Context context,WallpaperStore store,WallpaperCatalog.Entry entry,int width,int height) throws IOException {
        if(WallpaperCatalog.DAILY.equals(entry.id)){
            WallpaperCatalog state=store.snapshot();
            if(!store.cached(state.dailyImages.get(state.dailySource))){
                entry=state.find(state.dailyFallback());
            }
        }
        if(entry.custom()&&entry.video()){
            File poster=store.poster(entry.id);
            if(poster.isFile()&&poster.length()==0&&!DesktopBackups.retains(poster))poster.delete();
            if(!store.hasVideoPoster(entry.id)){
                Bitmap extracted=extractVideoPoster(store,entry,width,height,true);
                if(extracted!=null)return extracted;
            }else{
                Bitmap existing=decodePosterFile(poster,width,height);
                if(existing!=null){
                    if(mostlyBlack(existing)){
                        String key=store.imageKey(entry.id);
                        if(rememberBlackPosterCheck(key)){
                            Bitmap replacement=extractVideoPoster(store,entry,width,height,true);
                            if(replacement!=null){existing.recycle();return replacement;}
                        }
                    }
                    return existing;
                }
                if(!DesktopBackups.retains(poster))poster.delete();
                Bitmap extracted=extractVideoPoster(store,entry,width,height,true);
                if(extracted!=null)return extracted;
            }
        }
        if(entry.custom()&&!entry.video()){
            int memoryEdge=memoryEdge(context);
            return decodeOriginal(store.file(entry.id),width,height,screenLimit(context,memoryEdge),memoryEdge);
        }
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        try(InputStream input=open(context,store,entry)){BitmapFactory.decodeStream(input,null,options);}
        if(options.outWidth<=0 || options.outHeight<=0) throw new IOException("Invalid wallpaper image");
        int sample=1;
        while(options.outWidth/(sample*2)>=width && options.outHeight/(sample*2)>=height) sample*=2;
        options.inJustDecodeBounds=false;options.inSampleSize=sample;
        if("image/jpeg".equals(options.outMimeType))options.inPreferredConfig=Bitmap.Config.RGB_565;
        try(InputStream input=open(context,store,entry)) {
            Bitmap bitmap=BitmapFactory.decodeStream(input,null,options);
            if(bitmap==null) throw new IOException("Invalid wallpaper image"); return bitmap;
        }
    }
    // Display limits depend on the UI and memory class; the saved import has a separate 4K cap.
    static int importLimit(Context context){return screenLimit(context,memoryEdge(context));}
    static boolean staticWeatherLowMemory(Context context){
        android.app.ActivityManager manager=(android.app.ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        return Build.VERSION.SDK_INT<21||manager==null||UiCompat.lowRam(manager)||manager.getMemoryClass()<96;
    }
    static int staticWeatherEdge(android.app.Activity activity){
        int edge=staticWeatherLowMemory(activity)?1280:memoryEdge(activity);
        int limit=screenLimit(activity,edge);
        if(Build.VERSION.SDK_INT>=23){
            android.view.Display.Mode mode=activity.getWindowManager().getDefaultDisplay().getMode();
            if(mode!=null)limit=Math.min(edge,Math.max(mode.getPhysicalWidth(),mode.getPhysicalHeight()));
        }
        return limit;
    }
    static Bitmap staticWeather(File file,int limit)throws IOException{
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inPreferredConfig=Bitmap.Config.RGB_565;
        options.inMutable=true;
        options.inScaled=false;
        options.inSampleSize=1;
        while(3840/options.inSampleSize>limit)options.inSampleSize*=2;
        Bitmap decoded=BitmapFactory.decodeFile(file.getPath(),options);
        if(decoded==null)throw new IOException("静态天气图片无法解码");
        return decoded;
    }
    private static int screenLimit(Context context,int memoryEdge){
        android.util.DisplayMetrics screen=context.getResources().getDisplayMetrics();
        return Math.max(1,Math.min(memoryEdge,Math.max(screen.widthPixels,screen.heightPixels)));
    }
    private static int memoryEdge(Context context){
        android.app.ActivityManager memory=(android.app.ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        if(memory==null||UiCompat.lowRam(memory)||memory.getMemoryClass()<256)return 1920;
        android.app.ActivityManager.MemoryInfo info=new android.app.ActivityManager.MemoryInfo();
        memory.getMemoryInfo(info);
        if(Build.VERSION.SDK_INT>=16&&info.totalMem>0&&info.totalMem<=2_600_000_000L)return 1920;
        return 3840;
    }
    static int[] prepare(File input,File output) throws IOException {return prepare(input,output,1920);}
    static int[] prepare(File input,File output,int maximum) throws IOException {
        BitmapFactory.Options options=bounds(input);
        options.inJustDecodeBounds=false;options.inSampleSize=1;
        if(maximum<1 || maximum>3840)throw new IllegalArgumentException("Invalid image target size");
        while(Math.max(options.outWidth,options.outHeight)/(options.inSampleSize*2)>=maximum) options.inSampleSize*=2;
        Bitmap bitmap=BitmapFactory.decodeFile(input.getPath(),options);
        if(bitmap==null) throw new IOException("无法读取图片 / Cannot decode image");
        try {
            ExifInterface exif=new ExifInterface(input); Matrix matrix=orientation(exif);
            float scale=Math.min(1f,maximum/(float)Math.max(bitmap.getWidth(),bitmap.getHeight()));matrix.postScale(scale,scale);
            Bitmap rotated=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);
            if(rotated!=bitmap){bitmap.recycle();bitmap=rotated;}
            if(bitmap.hasAlpha()){Bitmap opaque=Bitmap.createBitmap(bitmap.getWidth(),bitmap.getHeight(),Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(opaque);canvas.drawColor(Color.BLACK);canvas.drawBitmap(bitmap,0,0,null);bitmap.recycle();bitmap=opaque;}
            try(FileOutputStream stream=new FileOutputStream(output)) {
                if(!bitmap.compress(Bitmap.CompressFormat.JPEG,90,stream)) throw new IOException("Unable to encode image");stream.getFD().sync();
            }
            return new int[]{bitmap.getWidth(),bitmap.getHeight()};
        } finally { bitmap.recycle(); }
    }
    private static BitmapFactory.Options bounds(File input)throws IOException{
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(input.getPath(),options);
        if(options.outWidth<=0 || options.outHeight<=0 || (long)options.outWidth*options.outHeight>40000000L
                || options.outWidth>16384 || options.outHeight>16384
                || !("image/jpeg".equals(options.outMimeType)||"image/png".equals(options.outMimeType)||"image/webp".equals(options.outMimeType)))
            throw new IOException("请选择有效的 JPG、PNG 或静态 WebP 图片（不超过 4000 万像素） / Invalid image");
        // Reject animated WebP containers, including on systems whose decoder only reads frame one.
        if("image/webp".equals(options.outMimeType)) try(RandomAccessFile file=new RandomAccessFile(input,"r")) {
            file.seek(12);long position=12;
            while(position+8<=file.length()) {
                int type=file.readInt();long size=(Integer.reverseBytes(file.readInt()) & 0xffffffffL);
                if(type==0x414e494d || type==0x414e4d46) throw new IOException("动态图片暂不支持，请使用 MP4 视频 / Use MP4 for animated wallpapers");
                position+=8+size+(size&1);if(position>file.length()) break;file.seek(position);
            }
        }
        return options;
    }
    private static void validateOriginal(File input,int longEdge)throws IOException{
        // Validate decodability without allocating a full-resolution bitmap or rewriting the file.
        BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=1;
        while(longEdge/(options.inSampleSize*2)>=256)options.inSampleSize*=2;
        Bitmap check=BitmapFactory.decodeFile(input.getPath(),options);
        if(check==null)throw new IOException("无法读取图片 / Cannot decode image");
        check.recycle();
    }
    // Leave images within 4K byte-for-byte intact; only larger imports create an output file.
    static int[] prepareImport(File input,File output)throws IOException{
        BitmapFactory.Options bounds=bounds(input);
        int sourceWidth=bounds.outWidth,sourceHeight=bounds.outHeight;
        ExifInterface exif=new ExifInterface(input);
        boolean swap=exif.getRotationDegrees()%180!=0;
        int longEdge=Math.max(sourceWidth,sourceHeight),shortEdge=Math.min(sourceWidth,sourceHeight);
        if(longEdge<=IMPORT_LONG_EDGE&&shortEdge<=IMPORT_SHORT_EDGE){
            validateOriginal(input,longEdge);
            return swap?new int[]{sourceHeight,sourceWidth}:new int[]{sourceWidth,sourceHeight};
        }
        Rect crop=importCrop(sourceWidth,sourceHeight,swap);
        int cropWidth=swap?crop.height():crop.width(),cropHeight=swap?crop.width():crop.height();
        double scale=Math.min(1d,Math.min(IMPORT_LONG_EDGE/(double)cropWidth,IMPORT_SHORT_EDGE/(double)cropHeight));
        int width=Math.max(1,(int)Math.round(cropWidth*scale)),height=Math.max(1,(int)Math.round(cropHeight*scale));
        boolean cropped=crop.width()!=sourceWidth||crop.height()!=sourceHeight;
        Bitmap prepared=Build.VERSION.SDK_INT>=28&&!cropped?Api28.scaled(input,width,height,null):null;
        if(prepared==null)prepared=prepareSampled(input,sourceWidth,sourceHeight,crop,cropped,exif,swap,width,height);
        try{
            try(FileOutputStream stream=new FileOutputStream(output)){
                if(!prepared.compress(Bitmap.CompressFormat.PNG,100,stream))throw new IOException("Unable to encode image");stream.getFD().sync();
            }
            return new int[]{prepared.getWidth(),prepared.getHeight()};
        }finally{prepared.recycle();}
    }
    private static Rect importCrop(int width,int height,boolean swap){
        // Decode coordinates follow the encoded axes. A 90° EXIF rotation swaps them.
        int horizontal=swap?9:16,vertical=swap?16:9;
        int units=Math.min(width/horizontal,height/vertical);
        if(units==0)return new Rect(0,0,width,height);
        int left=(width-units*horizontal)/2,top=(height-units*vertical)/2;
        return new Rect(left,top,left+units*horizontal,top+units*vertical);
    }
    private static Bitmap prepareSampled(File input,int sourceWidth,int sourceHeight,Rect crop,boolean cropped,
                                         ExifInterface exif,boolean swap,int width,int height)throws IOException{
        BitmapFactory.Options options=new BitmapFactory.Options();
        int rawWidth=swap?height:width,rawHeight=swap?width:height;
        long budget=2L*width*height;
        Bitmap source=null;
        if(cropped){
            // With native bitmap allocation, keep a sample that covers the target whenever possible.
            long regionBudget=Build.VERSION.SDK_INT>=26?2*budget:budget;
            options.inSampleSize=importSample(crop.width(),crop.height(),rawWidth,rawHeight,regionBudget);
            source=decodeRegion(input,crop,options);
        }
        if(source==null){
            options.inSampleSize=importSample(sourceWidth,sourceHeight,rawWidth,rawHeight,budget);
            source=BitmapFactory.decodeFile(input.getPath(),options);
        }
        if(source==null)throw new IOException("无法读取图片 / Cannot decode image");
        Bitmap prepared=null;
        try{
            Rect area=importCrop(source.getWidth(),source.getHeight(),swap);
            Matrix matrix=orientation(exif);
            float scale=Math.min(1f,Math.min(rawWidth/(float)area.width(),rawHeight/(float)area.height()));
            matrix.postScale(scale,scale);
            prepared=Bitmap.createBitmap(source,area.left,area.top,area.width(),area.height(),matrix,true);
            return prepared;
        }finally{
            if(prepared!=source)source.recycle();
        }
    }
    private static int importSample(int width,int height,int targetWidth,int targetHeight,long budget){
        int sample=1;
        while(width/(sample*2)>=targetWidth&&height/(sample*2)>=targetHeight)sample*=2;
        while((long)((width+sample-1)/sample)*((height+sample-1)/sample)>budget)sample*=2;
        return sample;
    }
    private static Bitmap decodeRegion(File input,Rect crop,BitmapFactory.Options options){
        BitmapRegionDecoder decoder=null;
        try{
            decoder=BitmapRegionDecoder.newInstance(input.getPath(),false);
            return decoder.decodeRegion(crop,options);
        }catch(IOException|RuntimeException|OutOfMemoryError unavailable){return null;}
        finally{if(decoder!=null)decoder.recycle();}
    }
    static Matrix orientation(ExifInterface exif){
        Matrix matrix=new Matrix();if(exif.isFlipped())matrix.postScale(-1,1);matrix.postRotate(exif.getRotationDegrees());return matrix;
    }
    static int displaySample(int width,int height,int targetWidth,int targetHeight,int memoryEdge){
        int sample=1;
        while(width/(sample*2)>=targetWidth&&height/(sample*2)>=targetHeight)sample*=2;
        long budget=displayBudget(targetWidth,targetHeight,memoryEdge);
        while((long)((width+sample-1)/sample)*((height+sample-1)/sample)>budget)sample*=2;
        return sample;
    }
    private static long displayBudget(int targetWidth,int targetHeight,int memoryEdge){
        long targetPixels=(long)targetWidth*targetHeight;
        long tierPixels=(long)memoryEdge*memoryEdge*9/16;
        // A power-of-two sample can need almost four decoded pixels per target pixel. Allow
        // that headroom within the device tier and preserve the existing large-target budget.
        return Math.max(2*targetPixels,Math.min(4*targetPixels,tierPixels));
    }
    private static Bitmap decodeOriginal(File input,int width,int height,int limit,int memoryEdge)throws IOException{
        BitmapFactory.Options options=bounds(input);
        ExifInterface exif=new ExifInterface(input);
        float fit=Math.min(1f,limit/(float)Math.max(1,Math.max(width,height)));
        int targetWidth=Math.max(1,Math.round(width*fit)),targetHeight=Math.max(1,Math.round(height*fit));
        boolean swap=exif.getRotationDegrees()%180!=0;
        int orientedWidth=swap?options.outHeight:options.outWidth,orientedHeight=swap?options.outWidth:options.outHeight;
        float sourceFit=Math.min(1f,Math.min(orientedWidth/(float)targetWidth,orientedHeight/(float)targetHeight));
        targetWidth=Math.max(1,Math.round(targetWidth*sourceFit));targetHeight=Math.max(1,Math.round(targetHeight*sourceFit));
        options.inJustDecodeBounds=false;
        options.inSampleSize=displaySample(orientedWidth,orientedHeight,targetWidth,targetHeight,memoryEdge);
        if("image/jpeg".equals(options.outMimeType))options.inPreferredConfig=Bitmap.Config.RGB_565;
        if(Build.VERSION.SDK_INT>=28&&(orientedWidth/options.inSampleSize<targetWidth||orientedHeight/options.inSampleSize<targetHeight)){
            double scale=Math.max(targetWidth/(double)orientedWidth,targetHeight/(double)orientedHeight);
            int scaledWidth=Math.max(targetWidth,(int)Math.round(orientedWidth*scale));
            int scaledHeight=Math.max(targetHeight,(int)Math.round(orientedHeight*scale));
            // ImageDecoder's crop is in scaled coordinates. Bound the full scaled image as well.
            if((long)scaledWidth*scaledHeight<=displayBudget(targetWidth,targetHeight,memoryEdge)){
                int left=(scaledWidth-targetWidth)/2,top=(scaledHeight-targetHeight)/2;
                Bitmap scaled=Api28.scaled(input,scaledWidth,scaledHeight,new Rect(left,top,left+targetWidth,top+targetHeight));
                if(scaled!=null)return scaled;
            }
        }
        Bitmap source=BitmapFactory.decodeFile(input.getPath(),options);
        if(source==null)throw new IOException("无法读取图片 / Cannot decode image");
        Bitmap display=null;
        boolean ownsSource=true;
        try {
            Matrix matrix=orientation(exif);
            if(matrix.isIdentity()&&!source.hasAlpha()
                    &&source.getWidth()<=Math.round(targetWidth*1.25f)
                    &&source.getHeight()<=Math.round(targetHeight*1.25f)
                    &&Math.max(source.getWidth(),source.getHeight())<=memoryEdge){
                ownsSource=false;
                return source;
            }
            RectF rectangle=new RectF(0,0,source.getWidth(),source.getHeight());matrix.mapRect(rectangle);
            float sampledFit=Math.min(1f,Math.min(rectangle.width()/targetWidth,rectangle.height()/targetHeight));
            targetWidth=Math.max(1,Math.round(targetWidth*sampledFit));targetHeight=Math.max(1,Math.round(targetHeight*sampledFit));
            float scale=Math.max(targetWidth/rectangle.width(),targetHeight/rectangle.height());
            matrix.postTranslate(-rectangle.left,-rectangle.top);matrix.postScale(scale,scale);
            matrix.postTranslate((targetWidth-rectangle.width()*scale)/2,(targetHeight-rectangle.height()*scale)/2);
            Bitmap.Config config=source.hasAlpha()?Bitmap.Config.ARGB_8888:Bitmap.Config.RGB_565;
            display=Bitmap.createBitmap(targetWidth,targetHeight,config);
            Canvas canvas=new Canvas(display);canvas.drawColor(Color.BLACK);canvas.drawBitmap(source,matrix,new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG));
            return display;
        }catch(RuntimeException|OutOfMemoryError failure){if(display!=null)display.recycle();throw failure;}
        finally{if(ownsSource)source.recycle();}
    }
    static void ensureVideoPoster(WallpaperStore store,WallpaperCatalog.Entry entry){
        if(store==null||entry==null||!entry.custom()||!entry.video()||store.hasVideoPoster(entry.id))return;
        Bitmap frame=extractVideoPoster(store,entry,640,360,true);
        if(frame!=null)frame.recycle();
    }
    static void clearBlackPosterChecks(){checkedBlackPosters.clear();}
    private static boolean rememberBlackPosterCheck(String key){
        synchronized(checkedBlackPosters){
            if(checkedBlackPosters.size()>128)checkedBlackPosters.clear();
            return checkedBlackPosters.add(key);
        }
    }
    private static Bitmap decodePosterFile(File poster,int width,int height){
        try{
            BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
            try(InputStream input=new FileInputStream(poster)){BitmapFactory.decodeStream(input,null,options);}
            if(options.outWidth<=0||options.outHeight<=0)return null;
            int sample=1;
            while(options.outWidth/(sample*2)>=width&&options.outHeight/(sample*2)>=height)sample*=2;
            options.inJustDecodeBounds=false;options.inSampleSize=sample;
            try(InputStream input=new FileInputStream(poster)){return BitmapFactory.decodeStream(input,null,options);}
        }catch(IOException|RuntimeException|OutOfMemoryError unavailable){return null;}
    }
    private static Bitmap extractVideoPoster(WallpaperStore store,WallpaperCatalog.Entry entry,int width,int height,boolean replace){
        File source=store.file(entry.id);
        if(!source.isFile()||source.length()==0)return null;
        int target=Math.max(320,Math.min(960,Math.max(width,height)));
        MediaMetadataRetriever retriever=new MediaMetadataRetriever();
        boolean sawBlack=false;
        try{
            retriever.setDataSource(source.getPath());
            long durationMs=videoDurationMs(retriever,entry.durationMs);
            boolean within4k=videoWithin4k(retriever,entry);
            for(long timeUs:videoSampleTimesUs(durationMs)){
                Bitmap candidate=retrieveUsableFrame(retriever,timeUs,target,within4k);
                if(candidate==null)continue;
                if(!mostlyBlack(candidate)){
                    try{store.saveVideoPoster(entry.id,candidate,replace);}
                    catch(IOException|RuntimeException failure){DiagnosticLog.info("wallpaper.video.poster_extract_save_failed","wallpaper="+entry.id+" reason="+failure.getClass().getSimpleName());}
                    return candidate;
                }
                sawBlack=true;
                candidate.recycle();
            }
            DiagnosticLog.info("wallpaper.video.poster_extract","wallpaper="+entry.id+" result="+(sawBlack?"all_black":"null")+" durationMs="+durationMs);
            return null;
        }catch(RuntimeException|OutOfMemoryError unavailable){
            DiagnosticLog.info("wallpaper.video.poster_extract_failed","wallpaper="+entry.id+" reason="+unavailable.getClass().getSimpleName());
            return null;
        }finally{
            try{retriever.release();}catch(IOException|RuntimeException ignored){}
        }
    }
    static long[] videoSampleTimesUs(long durationMs){
        if(durationMs<=0)return new long[]{0L,1_000_000L};
        if(durationMs<=500)return new long[]{0L};
        long first=Math.max(250_000L,Math.min(1_000_000L,durationMs*100L));
        if(durationMs>2500){
            long second=Math.min(3_000_000L,durationMs*250L);
            if(second>first)return new long[]{0L,first,second};
        }
        return new long[]{0L,first};
    }
    static boolean mostlyBlack(Bitmap bitmap){
        int w=bitmap.getWidth(),h=bitmap.getHeight();
        if(w<=0||h<=0)return true;
        int cols=Math.min(8,w),rows=Math.min(6,h);
        for(int y=0;y<rows;y++){
            int py=(y*2+1)*h/(rows*2);
            for(int x=0;x<cols;x++){
                int px=(x*2+1)*w/(cols*2);
                int c=bitmap.getPixel(px,py);
                if(((c>>16)&255)>=12||((c>>8)&255)>=12||(c&255)>=12)return false;
            }
        }
        return true;
    }
    private static long videoDurationMs(MediaMetadataRetriever retriever,long fallbackMs){
        try{
            String value=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if(value!=null){long parsed=Long.parseLong(value);if(parsed>0)return parsed;}
        }catch(RuntimeException ignored){}
        return Math.max(0L,fallbackMs);
    }
    private static boolean videoWithin4k(MediaMetadataRetriever retriever,WallpaperCatalog.Entry entry){
        int vw=entry.width,vh=entry.height;
        try{
            String sw=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String sh=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            if(sw!=null&&sh!=null){vw=Integer.parseInt(sw);vh=Integer.parseInt(sh);}
        }catch(RuntimeException ignored){}
        return vw<=0||vh<=0||(long)vw*vh<=3840L*2160;
    }
    private static Bitmap retrieveUsableFrame(MediaMetadataRetriever retriever,long timeUs,int target,boolean within4k){
        Bitmap blackFallback=null;
        if(Build.VERSION.SDK_INT>=27){
            try{
                Bitmap scaled=Api27.scaledFrame(retriever,timeUs,target,target);
                if(scaled!=null){
                    if(!mostlyBlack(scaled))return scaled;
                    blackFallback=scaled;
                }
            }catch(RuntimeException|OutOfMemoryError ignored){}
        }
        if(!within4k)return blackFallback;
        int[] options=new int[]{MediaMetadataRetriever.OPTION_CLOSEST_SYNC,MediaMetadataRetriever.OPTION_NEXT_SYNC};
        for(int option:options){
            Bitmap frame=scaleFrame(safeGetFrame(retriever,timeUs,option),target);
            if(frame==null)continue;
            if(!mostlyBlack(frame)){
                if(blackFallback!=null)blackFallback.recycle();
                return frame;
            }
            if(blackFallback==null)blackFallback=frame;else frame.recycle();
        }
        if(timeUs==0L){
            Bitmap frame=scaleFrame(safeGetDefaultFrame(retriever),target);
            if(frame!=null){
                if(!mostlyBlack(frame)){
                    if(blackFallback!=null)blackFallback.recycle();
                    return frame;
                }
                if(blackFallback==null)blackFallback=frame;else frame.recycle();
            }
        }
        return blackFallback;
    }
    private static Bitmap safeGetFrame(MediaMetadataRetriever retriever,long timeUs,int option){
        try{return retriever.getFrameAtTime(timeUs,option);}
        catch(RuntimeException|OutOfMemoryError ignored){return null;}
    }
    private static Bitmap safeGetDefaultFrame(MediaMetadataRetriever retriever){
        try{return retriever.getFrameAtTime();}
        catch(RuntimeException|OutOfMemoryError ignored){return null;}
    }
    private static Bitmap scaleFrame(Bitmap raw,int target){
        if(raw==null)return null;
        int edge=Math.max(raw.getWidth(),raw.getHeight());
        if(edge<=target)return raw;
        float scale=target/(float)edge;
        Bitmap scaled=Bitmap.createScaledBitmap(raw,Math.max(1,Math.round(raw.getWidth()*scale)),Math.max(1,Math.round(raw.getHeight()*scale)),true);
        if(scaled!=raw)raw.recycle();
        return scaled;
    }
    @androidx.annotation.RequiresApi(27)
    private static class Api27 {
        static Bitmap scaledFrame(MediaMetadataRetriever retriever,long timeUs,int width,int height){
            return retriever.getScaledFrameAtTime(timeUs,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,width,height);
        }
    }
    @androidx.annotation.RequiresApi(28)
    private static class Api28 {
        static Bitmap scaled(File input,int width,int height,Rect crop){
            try{
                return ImageDecoder.decodeBitmap(ImageDecoder.createSource(input),(decoder,info,source)->{
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setTargetSize(width,height);
                    if(crop!=null){
                        decoder.setCrop(crop);
                        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                        decoder.setPostProcessor(canvas->{canvas.drawColor(Color.BLACK,PorterDuff.Mode.DST_OVER);return PixelFormat.OPAQUE;});
                    }
                });
            }catch(IOException|OutOfMemoryError unavailable){return null;}
        }
    }
}
