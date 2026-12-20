package home.quiet.tv;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Inspects and clears only rebuildable caches and stale temporary files. */
final class AppCacheCleaner {
    static final long STALE_UPLOAD_MS=10L*60*1000;
    static final long STALE_EXPORT_MS=60L*60*1000;
    private static final long POLL_CACHE_MS=3000L;
    private static final Object LOCK=new Object();
    private static final Set<File> ACTIVE_PHONE_IMAGES=new HashSet<>();
    private static volatile Snapshot cachedSnapshot;
    private static volatile long cachedAt;

    interface RetainCheck {
        boolean retains(File file);
    }

    static final class Snapshot {
        final long bytes;
        final int files;
        final String label;
        Snapshot(long bytes,int files){
            this.bytes=Math.max(0L,bytes);
            this.files=Math.max(0,files);
            this.label=formatMb(this.bytes);
        }
    }

    static final class Result {
        final long freedBytes,remainingBytes;
        final int deletedFiles,remainingFiles;
        final String freedLabel,remainingLabel;
        Result(long freedBytes,int deletedFiles,Snapshot remaining){
            this.freedBytes=Math.max(0L,freedBytes);
            this.deletedFiles=Math.max(0,deletedFiles);
            this.remainingBytes=remaining.bytes;
            this.remainingFiles=remaining.files;
            this.freedLabel=formatMb(this.freedBytes);
            this.remainingLabel=remaining.label;
        }
    }

    private AppCacheCleaner(){}

    static File createPhoneImageUpload(File cacheDir)throws IOException{
        synchronized(LOCK){
            File file=File.createTempFile("phone-image-",".tmp",cacheDir);
            ACTIVE_PHONE_IMAGES.add(file);
            return file;
        }
    }

    static void finishPhoneImageUpload(File file){
        if(file==null)return;
        synchronized(LOCK){
            try{deleteIfPresent(file);}
            finally{ACTIVE_PHONE_IMAGES.remove(file);}
        }
    }

    static String formatMb(long bytes){
        if(bytes<=0L)return "0.0 MB";
        double mb=bytes/(1024d*1024d);
        if(mb<0.1d)return "0.1 MB";
        return String.format(Locale.US,"%.1f MB",mb);
    }

    static Snapshot inspect(Context context){
        Context app=context.getApplicationContext();
        Snapshot snapshot=inspect(app.getCacheDir(),app.getFilesDir(),System.currentTimeMillis(),DesktopBackups::retains);
        cachedSnapshot=snapshot;
        cachedAt=System.currentTimeMillis();
        return snapshot;
    }

    static Snapshot inspectCached(Context context){
        Snapshot current=cachedSnapshot;
        long now=System.currentTimeMillis();
        if(current!=null&&now-cachedAt>=0L&&now-cachedAt<POLL_CACHE_MS)return current;
        return inspect(context);
    }

    static Snapshot inspect(File cacheDir,File filesDir,long nowMs,RetainCheck retained){
        List<File> targets=collect(cacheDir,filesDir,nowMs,retained);
        long bytes=0L;
        int files=0;
        for(File file:targets){
            if(file.isFile()){
                bytes+=file.length();
                files++;
            }
        }
        return new Snapshot(bytes,files);
    }

    static Result clear(Context context){
        Context app=context.getApplicationContext();
        synchronized(LOCK){
            long now=System.currentTimeMillis();
            File cacheDir=app.getCacheDir(),filesDir=app.getFilesDir();
            Snapshot before=inspect(cacheDir,filesDir,now,DesktopBackups::retains);
            int deleted=0;

            synchronized(WallpaperBackdropCache.class){
                deleted+=deleteIfPresent(new File(filesDir,"wallpaper-backdrop"));
                deleted+=deleteIfPresent(new File(filesDir,"wallpaper-backdrop.bak"));
            }

            WallpaperStore wallpapers=WallpaperStore.get(app);
            synchronized(wallpapers){
                List<File> wallpaperTargets=new ArrayList<>();
                collectWallpaperCaches(new File(filesDir,"wallpapers"),now,DesktopBackups::retains,wallpaperTargets);
                for(File file:wallpaperTargets){
                    if(!DesktopBackups.retains(file)&&deleteIfPresent(file)>0)deleted++;
                }
            }

            List<File> cacheTargets=new ArrayList<>();
            collectCacheDir(cacheDir,now,cacheTargets);
            for(File file:cacheTargets){
                if(deleteIfPresent(file)>0)deleted++;
            }

            WallpaperBackdropCache.clearAll();
            WallpaperImages.clearBlackPosterChecks();
            HomePreviewCache.get(app).clear();
            PhoneSettingsPreview.clearCache();
            SaverLibrary.clearCache();
            IconLibraryRepository.get(app).thumbnails.evictAll();

            Snapshot after=inspect(cacheDir,filesDir,System.currentTimeMillis(),DesktopBackups::retains);
            cachedSnapshot=after;
            cachedAt=System.currentTimeMillis();
            long freed=Math.max(0L,before.bytes-after.bytes);
            DiagnosticLog.info("cache.cleared","freedBytes="+freed+" deletedFiles="+deleted+" remainingBytes="+after.bytes);
            return new Result(freed,deleted,after);
        }
    }

    static Result clearFilesForTest(File cacheDir,File filesDir,long nowMs,RetainCheck retained){
        Snapshot before=inspect(cacheDir,filesDir,nowMs,retained);
        int deleted=0;
        for(File file:collect(cacheDir,filesDir,nowMs,retained)){
            if((retained==null||!retained.retains(file))&&deleteIfPresent(file)>0)deleted++;
        }
        Snapshot after=inspect(cacheDir,filesDir,nowMs,retained);
        return new Result(Math.max(0L,before.bytes-after.bytes),deleted,after);
    }

    private static int deleteIfPresent(File file){
        return file!=null&&file.isFile()&&file.delete()?1:0;
    }

    private static List<File> collect(File cacheDir,File filesDir,long nowMs,RetainCheck retained){
        List<File> out=new ArrayList<>();
        collectCacheDir(cacheDir,nowMs,out);
        if(filesDir!=null&&filesDir.isDirectory()){
            addIfFile(new File(filesDir,"wallpaper-backdrop"),out);
            addIfFile(new File(filesDir,"wallpaper-backdrop.bak"),out);
            collectWallpaperCaches(new File(filesDir,"wallpapers"),nowMs,retained,out);
        }
        return out;
    }

    private static void collectCacheDir(File cacheDir,long nowMs,List<File> out){
        if(cacheDir==null||!cacheDir.isDirectory())return;
        File[] top=cacheDir.listFiles();
        if(top!=null){
            for(File file:top){
                if(!file.isFile())continue;
                String name=file.getName();
                if(isImmediateCacheFile(name)||(isStaleExportFile(name)&&stale(file,nowMs,STALE_EXPORT_MS))
                        ||stalePhoneImage(file,nowMs)){
                    out.add(file);
                }
            }
        }
        File iconDir=new File(cacheDir,"icon-library-v1");
        if(iconDir.isDirectory()){
            File[] icons=iconDir.listFiles();
            if(icons!=null){
                for(File file:icons){
                    if(!file.isFile())continue;
                    String name=file.getName();
                    if(name.matches("[a-f0-9]{64}\\.png")||(name.matches("incoming-.*\\.tmp")&&stale(file,nowMs,STALE_UPLOAD_MS))){
                        out.add(file);
                    }
                }
            }
        }
        File artworkDir=new File(cacheDir,"artwork");
        if(artworkDir.isDirectory()){
            File[] artworks=artworkDir.listFiles();
            if(artworks!=null){
                for(File file:artworks){
                    if(!file.isFile())continue;
                    String name=file.getName();
                    if(name.endsWith(".jpg")||(name.endsWith(".tmp")&&stale(file,nowMs,STALE_UPLOAD_MS))){
                        out.add(file);
                    }
                }
            }
        }
        collectStaleFiles(new File(cacheDir,"desktop-backup-export"),nowMs,STALE_EXPORT_MS,null,out);
        collectStaleFiles(new File(cacheDir,"selected-apks"),nowMs,STALE_EXPORT_MS,"selected-apk-.*\\.apk",out);
    }

    private static void collectWallpaperCaches(File wallpapersDir,long nowMs,RetainCheck retained,List<File> out){
        if(wallpapersDir==null||!wallpapersDir.isDirectory())return;
        File[] items=wallpapersDir.listFiles();
        if(items==null)return;
        for(File file:items){
            if(!file.isFile())continue;
            String name=file.getName();
            if(name.matches("user-[a-f0-9-]{36}-poster\\.jpg")){
                if(retained==null||!retained.retains(file))out.add(file);
            }else if((name.matches("upload-[a-f0-9-]{36}\\.tmp")||"incoming.tmp".equals(name)||"prepared.tmp".equals(name))
                    &&stale(file,nowMs,STALE_UPLOAD_MS)){
                out.add(file);
            }
        }
    }

    private static void collectStaleFiles(File dir,long nowMs,long ageMs,String pattern,List<File> out){
        if(dir==null||!dir.isDirectory())return;
        File[] files=dir.listFiles();
        if(files==null)return;
        for(File file:files){
            if(!file.isFile())continue;
            if(pattern!=null&&!file.getName().matches(pattern))continue;
            if(stale(file,nowMs,ageMs))out.add(file);
        }
    }

    private static void addIfFile(File file,List<File> out){
        if(file!=null&&file.isFile())out.add(file);
    }

    private static boolean isImmediateCacheFile(String name){
        return "diagnostic-export.json".equals(name)
                ||"diagnostic-export.txt".equals(name)
                ||name.matches("diagnostic-export-.*\\.zip")
                ||name.matches("QuietTV-inputs-.*\\.zip")
                ||name.matches("quiet-incident-.*\\.zip");
    }

    private static boolean stalePhoneImage(File file,long nowMs){
        if(!file.getName().matches("phone-image-.*\\.tmp"))return false;
        synchronized(LOCK){
            return !ACTIVE_PHONE_IMAGES.contains(file)&&stale(file,nowMs,STALE_UPLOAD_MS);
        }
    }

    private static boolean isStaleExportFile(String name){
        return name.matches("phone-backup-.*\\.(zip|json)")
                ||name.matches("desktop-backup-.*\\.json");
    }

    private static boolean stale(File file,long nowMs,long ageMs){
        long modified=file.lastModified();
        return modified>0L&&nowMs-modified>=ageMs;
    }
}
