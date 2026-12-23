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
            ExifInterface exif=readExif(input); Matrix matrix=orientation(exif);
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
    static String inspectHeaderTag(File input){
        byte[] header=new byte[16];
        int read=0;
        try(InputStream stream=new FileInputStream(input)){
            while(read<header.length){
                int count=stream.read(header,read,header.length-read);
                if(count<=0)break;
                read+=count;
            }
        }catch(IOException unavailable){return "other";}
        if(read>=3&&(header[0]&255)==0xff&&(header[1]&255)==0xd8&&(header[2]&255)==0xff)return "jpeg";
        if(read>=8&&(header[0]&255)==0x89&&header[1]==0x50&&header[2]==0x4e&&header[3]==0x47
                &&header[4]==0x0d&&header[5]==0x0a&&header[6]==0x1a&&header[7]==0x0a)return "png";
        if(read>=12&&header[0]=='R'&&header[1]=='I'&&header[2]=='F'&&header[3]=='F'
                &&header[8]=='W'&&header[9]=='E'&&header[10]=='B'&&header[11]=='P')return "webp";
        if(read>=6&&header[0]=='G'&&header[1]=='I'&&header[2]=='F'&&header[3]=='8'
                &&(header[4]=='7'||header[4]=='9')&&header[5]=='a')return "gif";
        if(read>=2&&header[0]=='B'&&header[1]=='M')return "bmp";
        if(read>=12&&header[4]=='f'&&header[5]=='t'&&header[6]=='y'&&header[7]=='p'){
            String brand=new String(header,8,4,Charsets.UTF_8);
            if("avif".equals(brand)||"avis".equals(brand))return "avif";
            if("heic".equals(brand)||"heix".equals(brand)||"hevc".equals(brand)||"hevx".equals(brand)
                    ||"mif1".equals(brand)||"msf1".equals(brand))return "heif";
        }
        return "other";
    }
    /** 0 = static WebP, 1 = single-frame animated WebP shell, 2 = multi-frame animated WebP. */
    static int webpAnimationState(File input){
        byte[] header=new byte[12];
        try(RandomAccessFile file=new RandomAccessFile(input,"r")){
            long length=file.length();
            if(length<12)return 0;
            file.readFully(header);
            if(header[0]!='R'||header[1]!='I'||header[2]!='F'||header[3]!='F'
                    ||header[8]!='W'||header[9]!='E'||header[10]!='B'||header[11]!='P')return 0;
            long position=12;
            boolean hasAnim=false;
            int frames=0;
            while(position+8<=length){
                file.seek(position);
                int type=file.readInt();
                long size=(Integer.reverseBytes(file.readInt())&0xffffffffL);
                if(type==0x414e494d)hasAnim=true;
                else if(type==0x414e4d46){
                    frames++;
                    if(frames>=2)return 2;
                }
                long next=position+8+size+(size&1);
                if(next<=position||next>length)break;
                position=next;
            }
            return (hasAnim||frames>0)?1:0;
        }catch(IOException unavailable){return 0;}
    }
    static boolean isAnimatedGif(File input){
        try(BufferedInputStream stream=new BufferedInputStream(new FileInputStream(input))){
            byte[] header=new byte[6];
            if(!readFully(stream,header,6))return false;
            if(header[0]!='G'||header[1]!='I'||header[2]!='F'||header[3]!='8'
                    ||(header[4]!='7'&&header[4]!='9')||header[5]!='a')return false;
            byte[] screen=new byte[7];
            if(!readFully(stream,screen,7))return false;
            if((screen[4]&0x80)!=0){
                long paletteBytes=3L*(1L<<((screen[4]&0x07)+1));
                if(!skipFully(stream,paletteBytes))return false;
            }
            int frames=0;
            while(true){
                int marker=stream.read();
                if(marker<0||marker==0x3b)return false;
                if(marker==0x21){
                    if(stream.read()<0)return false;
                    if(!skipGifSubBlocks(stream))return false;
                }else if(marker==0x2c){
                    frames++;
                    if(frames>=2)return true;
                    byte[] descriptor=new byte[9];
                    if(!readFully(stream,descriptor,9))return false;
                    if((descriptor[8]&0x80)!=0){
                        long paletteBytes=3L*(1L<<((descriptor[8]&0x07)+1));
                        if(!skipFully(stream,paletteBytes))return false;
                    }
                    if(stream.read()<0)return false; // LZW minimum code size
                    if(!skipGifSubBlocks(stream))return false;
                }else{
                    return false;
                }
            }
        }catch(IOException unavailable){return false;}
    }
    private static boolean readFully(InputStream stream,byte[] buffer,int count)throws IOException{
        int read=0;
        while(read<count){
            int n=stream.read(buffer,read,count-read);
            if(n<=0)return false;
            read+=n;
        }
        return true;
    }
    private static boolean skipFully(InputStream stream,long count)throws IOException{
        long remaining=count;
        while(remaining>0){
            long skipped=stream.skip(remaining);
            if(skipped>0){remaining-=skipped;continue;}
            if(stream.read()<0)return false;
            remaining--;
        }
        return true;
    }
    private static boolean skipGifSubBlocks(InputStream stream)throws IOException{
        while(true){
            int size=stream.read();
            if(size<0)return false;
            if(size==0)return true;
            if(!skipFully(stream,size))return false;
        }
    }
    private static ExifInterface readExif(File input){
        try{return new ExifInterface(input);}
        catch(IOException|RuntimeException unavailable){
            DiagnosticLog.info("wallpaper.import.exif_skipped","type="+unavailable.getClass().getSimpleName());
            return null;
        }
    }
    private static int rotationDegrees(ExifInterface exif){
        return exif==null?0:exif.getRotationDegrees();
    }
    private static String safeMime(String mime){
        return mime!=null&&!mime.isEmpty()&&mime.length()<=64&&mime.matches("[A-Za-z0-9/+.\\-]+")?mime:"unknown";
    }
    private static BitmapFactory.Options bounds(File input)throws IOException{
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(input.getPath(),options);
        if(options.outWidth<=0 || options.outHeight<=0
                || !("image/jpeg".equals(options.outMimeType)||"image/png".equals(options.outMimeType)||"image/webp".equals(options.outMimeType)))
            throw new WallpaperImport.RejectedMedia("unsupported_format","请选择有效的 JPG、PNG 或静态 WebP 图片（不超过 4000 万像素） / Invalid image",true);
        if((long)options.outWidth*options.outHeight>40000000L || options.outWidth>16384 || options.outHeight>16384)
            throw new WallpaperImport.RejectedMedia("too_large","图片尺寸过大，请选择不超过 4000 万像素的图片 / Image dimensions exceed 40 megapixels",false);
        // Reject multi-frame animated WebP containers, including on systems whose decoder only reads frame one.
        if("image/webp".equals(options.outMimeType)&&webpAnimationState(input)>=2)
            throw new WallpaperImport.RejectedMedia("animated_image","动态图片暂不支持，请使用 MP4 视频 / Use MP4 for animated wallpapers",false);
        return options;
    }
    private static boolean validateOriginal(File input,int longEdge){
        // Validate decodability without allocating a full-resolution bitmap or rewriting the file.
        BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=1;
        while(longEdge/(options.inSampleSize*2)>=256)options.inSampleSize*=2;
        Bitmap check=BitmapFactory.decodeFile(input.getPath(),options);
        if(check==null)return false;
        check.recycle();
        return true;
    }
    // Leave images within 4K byte-for-byte intact; only larger or non-native imports create an output file.
    static int[] prepareImport(File input,File output)throws IOException{
        String headerTag=inspectHeaderTag(input);
        int webpState="webp".equals(headerTag)?webpAnimationState(input):0;
        if(webpState>=2||("gif".equals(headerTag)&&isAnimatedGif(input))){
            DiagnosticLog.info("wallpaper.import.image_rejected","header="+headerTag+" reason=animated_image");
            throw new WallpaperImport.RejectedMedia("animated_image","动态图片暂不支持，请使用 MP4 视频 / Use MP4 for animated wallpapers",false);
        }
        BitmapFactory.Options info=new BitmapFactory.Options();info.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(input.getPath(),info);
        int sourceWidth=info.outWidth,sourceHeight=info.outHeight;
        String mime=info.outMimeType;
        if(sourceWidth>0&&sourceHeight>0&&((long)sourceWidth*sourceHeight>40000000L||sourceWidth>16384||sourceHeight>16384)){
            DiagnosticLog.info("wallpaper.import.image_rejected","header="+headerTag+" mime="+safeMime(mime)+" size="+sourceWidth+"x"+sourceHeight+" reason=too_large");
            throw new WallpaperImport.RejectedMedia("too_large","图片尺寸过大，请选择不超过 4000 万像素的图片 / Image dimensions exceed 40 megapixels",false);
        }
        if("image/webp".equals(mime)&&webpState==0){
            webpState=webpAnimationState(input);
            if(webpState>=2){
                DiagnosticLog.info("wallpaper.import.image_rejected","header="+headerTag+" mime="+safeMime(mime)+" reason=animated_image");
                throw new WallpaperImport.RejectedMedia("animated_image","动态图片暂不支持，请使用 MP4 视频 / Use MP4 for animated wallpapers",false);
            }
        }
        boolean nativeStatic=("image/jpeg".equals(mime)||"image/png".equals(mime)||"image/webp".equals(mime))
                &&!("image/webp".equals(mime)&&webpState>0);
        ExifInterface exif=readExif(input);
        boolean swap=rotationDegrees(exif)%180!=0;
        if(nativeStatic&&sourceWidth>0&&sourceHeight>0){
            int longEdge=Math.max(sourceWidth,sourceHeight),shortEdge=Math.min(sourceWidth,sourceHeight);
            if(longEdge<=IMPORT_LONG_EDGE&&shortEdge<=IMPORT_SHORT_EDGE){
                if(validateOriginal(input,longEdge)){
                    return swap?new int[]{sourceHeight,sourceWidth}:new int[]{sourceWidth,sourceHeight};
                }
                DiagnosticLog.info("wallpaper.import.validate_fallback","header="+headerTag+" mime="+safeMime(mime)+" size="+sourceWidth+"x"+sourceHeight);
            }else{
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
        }
        return normalizeImport(input,output,headerTag,mime,sourceWidth,sourceHeight,exif,swap);
    }
    private static int[] normalizeImport(File input,File output,String headerTag,String mime,
                                         int sourceWidth,int sourceHeight,ExifInterface exif,boolean swap)throws IOException{
        Bitmap normalized=null;
        if(Build.VERSION.SDK_INT>=28){
            normalized=Api28.decodeNormalized(input,IMPORT_LONG_EDGE,IMPORT_SHORT_EDGE);
        }
        if(normalized==null&&sourceWidth>0&&sourceHeight>0){
            normalized=decodeNormalizedFallback(input,sourceWidth,sourceHeight,exif,swap);
        }
        if(normalized==null){
            DiagnosticLog.info("wallpaper.import.image_rejected","header="+headerTag+" mime="+safeMime(mime)+" size="+sourceWidth+"x"+sourceHeight+" reason=decode_failed");
            throw new WallpaperImport.RejectedMedia("unsupported_format","电视暂不支持此图片编码，请转为标准 JPG 或 PNG 后重试 / Unsupported image format",true);
        }
        try{
            Bitmap.CompressFormat format=normalized.hasAlpha()?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG;
            int quality=normalized.hasAlpha()?100:92;
            try(FileOutputStream stream=new FileOutputStream(output)){
                if(!normalized.compress(format,quality,stream))throw new IOException("Unable to encode image");stream.getFD().sync();
            }
            DiagnosticLog.info("wallpaper.import.image_normalized","header="+headerTag+" mime="+safeMime(mime)+" format="+(normalized.hasAlpha()?"png":"jpeg")+" size="+normalized.getWidth()+"x"+normalized.getHeight());
            return new int[]{normalized.getWidth(),normalized.getHeight()};
        }finally{normalized.recycle();}
    }
    private static Bitmap decodeNormalizedFallback(File input,int sourceWidth,int sourceHeight,ExifInterface exif,boolean swap){
        int longEdge=Math.max(sourceWidth,sourceHeight),shortEdge=Math.min(sourceWidth,sourceHeight);
        Rect crop=longEdge<=IMPORT_LONG_EDGE&&shortEdge<=IMPORT_SHORT_EDGE
                ?new Rect(0,0,sourceWidth,sourceHeight):importCrop(sourceWidth,sourceHeight,swap);
        int cropWidth=swap?crop.height():crop.width(),cropHeight=swap?crop.width():crop.height();
        double scale=Math.min(1d,Math.min(IMPORT_LONG_EDGE/(double)cropWidth,IMPORT_SHORT_EDGE/(double)cropHeight));
        int width=Math.max(1,(int)Math.round(cropWidth*scale)),height=Math.max(1,(int)Math.round(cropHeight*scale));
        int rawWidth=swap?height:width,rawHeight=swap?width:height;
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inSampleSize=importSample(sourceWidth,sourceHeight,rawWidth,rawHeight,2L*width*height);
        Bitmap source;
        try{source=BitmapFactory.decodeFile(input.getPath(),options);}
        catch(RuntimeException|OutOfMemoryError unavailable){return null;}
        if(source==null)return null;
        Bitmap prepared=null;
        try{
            boolean within4k=longEdge<=IMPORT_LONG_EDGE&&shortEdge<=IMPORT_SHORT_EDGE;
            Rect area=within4k?new Rect(0,0,source.getWidth(),source.getHeight()):importCrop(source.getWidth(),source.getHeight(),swap);
            Matrix matrix=orientation(exif);
            if(!within4k||matrix.isIdentity()){
                float fit=Math.min(1f,Math.min(rawWidth/(float)area.width(),rawHeight/(float)area.height()));
                matrix.postScale(fit,fit);
            }
            prepared=Bitmap.createBitmap(source,area.left,area.top,area.width(),area.height(),matrix,true);
            return prepared;
        }catch(RuntimeException|OutOfMemoryError unavailable){
            if(prepared!=null&&prepared!=source)prepared.recycle();
            return null;
        }finally{
            if(prepared!=source)source.recycle();
        }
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
        if(source==null)throw new WallpaperImport.RejectedMedia("decode_failed","电视无法解码这张图片，请转为标准 JPG 或 PNG 后重试 / Cannot decode image",true);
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
        Matrix matrix=new Matrix();if(exif==null)return matrix;if(exif.isFlipped())matrix.postScale(-1,1);matrix.postRotate(exif.getRotationDegrees());return matrix;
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
        ExifInterface exif=readExif(input);
        float fit=Math.min(1f,limit/(float)Math.max(1,Math.max(width,height)));
        int targetWidth=Math.max(1,Math.round(width*fit)),targetHeight=Math.max(1,Math.round(height*fit));
        boolean swap=rotationDegrees(exif)%180!=0;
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
        if(source==null)throw new WallpaperImport.RejectedMedia("decode_failed","电视无法解码这张图片，请转为标准 JPG 或 PNG 后重试 / Cannot decode image",true);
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
    static Bitmap decodePosterFile(File poster,int width,int height){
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
        static Bitmap decodeNormalized(File input,int maxLongEdge,int maxShortEdge)throws WallpaperImport.RejectedMedia{
            boolean[] animated={false},tooLarge={false};
            try{
                return ImageDecoder.decodeBitmap(ImageDecoder.createSource(input),(decoder,info,source)->{
                    if(info.isAnimated()){
                        animated[0]=true;
                        throw new RuntimeException("animated_image");
                    }
                    android.util.Size size=info.getSize();
                    int w=size.getWidth(),h=size.getHeight();
                    if(w<=0||h<=0)throw new RuntimeException("invalid_size");
                    if((long)w*h>40000000L||w>16384||h>16384){
                        tooLarge[0]=true;
                        throw new RuntimeException("too_large");
                    }
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                    int longEdge=Math.max(w,h),shortEdge=Math.min(w,h);
                    if(longEdge>maxLongEdge||shortEdge>maxShortEdge){
                        Rect crop=importCrop(w,h,false);
                        double scale=Math.min(1d,Math.min(maxLongEdge/(double)crop.width(),maxShortEdge/(double)crop.height()));
                        int targetW=Math.max(1,(int)Math.round(crop.width()*scale));
                        int targetH=Math.max(1,(int)Math.round(crop.height()*scale));
                        if(crop.width()!=w||crop.height()!=h){
                            int scaledW=Math.max(targetW,(int)Math.round(w*scale));
                            int scaledH=Math.max(targetH,(int)Math.round(h*scale));
                            decoder.setTargetSize(scaledW,scaledH);
                            int left=(scaledW-targetW)/2,top=(scaledH-targetH)/2;
                            decoder.setCrop(new Rect(left,top,left+targetW,top+targetH));
                        }else if(scale<1d){
                            decoder.setTargetSize(targetW,targetH);
                        }
                    }
                });
            }catch(IOException|RuntimeException|OutOfMemoryError unavailable){
                if(animated[0])throw new WallpaperImport.RejectedMedia("animated_image","动态图片暂不支持，请使用 MP4 视频 / Use MP4 for animated wallpapers",false);
                if(tooLarge[0])throw new WallpaperImport.RejectedMedia("too_large","图片尺寸过大，请选择不超过 4000 万像素的图片 / Image dimensions exceed 40 megapixels",false);
                return null;
            }
        }
    }
}
