package home.quiet.tv;

import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import java.io.*;
import java.util.*;
import org.json.*;

/** Real desktop entries and artwork. Package enumeration is on demand, never the polling hot path. */
final class PhoneSettingsPreview {
    private static final int MAX_RESOURCE_CACHE_BYTES=3*1024*1024;
    private static volatile PhoneSettingsPreview instance;
    static synchronized PhoneSettingsPreview get(Context context){if(instance==null)instance=new PhoneSettingsPreview(context.getApplicationContext());return instance;}
    static void clearCache(){
        PhoneSettingsPreview current=instance;
        if(current!=null)current.resourceCache.evictAll();
    }
    static void trimMemory(int level){
        if(level>=ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW||level>=ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)clearCache();
    }
    private final Context context;
    private final LruCache<String,byte[]> resourceCache=new LruCache<String,byte[]>(MAX_RESOURCE_CACHE_BYTES){
        @Override protected int sizeOf(String key,byte[] value){return value.length;}
    };
    private long packageEpoch;
    private final BroadcastReceiver packages=new BroadcastReceiver(){public void onReceive(Context ignored,Intent event){synchronized(PhoneSettingsPreview.this){packageEpoch++;}resourceCache.evictAll();}};
    private PhoneSettingsPreview(Context context){
        this.context=context;
        IntentFilter filter=new IntentFilter();filter.addAction(Intent.ACTION_PACKAGE_ADDED);filter.addAction(Intent.ACTION_PACKAGE_REMOVED);filter.addAction(Intent.ACTION_PACKAGE_CHANGED);filter.addDataScheme("package");
        if(android.os.Build.VERSION.SDK_INT>=33)Api33.register(context,packages,filter);else context.registerReceiver(packages,filter);
    }
    synchronized JSONObject signature()throws IOException {
        try{
            ChildModeStore child=new ChildModeStore(context);JSONObject rules=new JSONObject(child.preferences.getString("rules","{}")),hidden=new JSONObject();
            for(Iterator<String> keys=rules.keys();keys.hasNext();){String key=keys.next();JSONObject rule=rules.optJSONObject(key);if(rule!=null&&rule.optBoolean("hidden"))hidden.put(key,true);}
            return new JSONObject().put("packages",packageEpoch).put("hidden",new HomeVisibilityStore(context).signature()).put("order",new HomeOrderStore(context).displaySignature())
                .put("folders",new AppFolderStore(context).signature()).put("folderShape",new DesktopSettingsStore(context).iconShape()).put("showWatchTv",new DesktopSettingsStore(context).showWatchTv()).put("covers",AppCoverStore.get(context).revision()).put("iconSafety",AppArtwork.previewRevision(context)).put("childEnabled",child.enabled()).put("childHidden",hidden);
        }catch(JSONException e){throw new IOException("应用预览状态无法读取",e);}
    }
    JSONArray entries(List<HomeAppCatalog.Entry> entries)throws IOException {
        try{
            JSONArray out=new JSONArray();
            String version=currentArtworkVersion(false);
            String folderShape=new DesktopSettingsStore(context).iconShape();
            for(HomeAppCatalog.Entry entry:entries){
                String artworkVersion=AppFolderStore.isFolder(entry.id)?version+"-"+folderShape:version;
                String encoded=java.net.URLEncoder.encode(entry.id,"UTF-8");JSONObject app=new JSONObject().put("id",entry.id).put("name",entry.label)
                    .put("cover","api/resources/cover/"+encoded+"?v="+artworkVersion).put("icon","api/resources/icon/"+encoded+"?v="+artworkVersion).put("coverFit",AppFolderStore.isFolder(entry.id)||AppArtwork.displayedAsContain(context,entry.id)?"contain":"cover");
                if(entry.info!=null){
                    app.put("tile","api/resources/tile/"+encoded+"?v="+artworkVersion);
                    PackageInfo info=context.getPackageManager().getPackageInfo(entry.id,0);app.put("version",info.versionName==null?String.valueOf(info.versionCode):info.versionName);long size=apkSize(info.applicationInfo);if(size>=0)app.put("apkBytes",size);app.put("system",(info.applicationInfo.flags&ApplicationInfo.FLAG_SYSTEM)!=0);}
                out.put(app);
            }
            return out;
        }catch(JSONException|PackageManager.NameNotFoundException e){throw new IOException("应用列表已变化，请重新读取",e);}
    }
    JSONArray folderApps(List<HomeAppCatalog.Entry> choices)throws JSONException {
        JSONArray result=new JSONArray();
        for(HomeAppCatalog.Entry app:choices)if(app.info!=null)result.put(new JSONObject().put("id",app.id).put("name",app.label));
        return result;
    }

    private static long apkSize(ApplicationInfo info){
        if(info.sourceDir==null)return -1;long bytes=new File(info.sourceDir).length();if(bytes<=0)return -1;
        if(android.os.Build.VERSION.SDK_INT>=21&&info.splitSourceDirs!=null)for(String path:info.splitSourceDirs){long size=new File(path).length();if(size<=0)return -1;bytes+=size;}return bytes;
    }
    private String currentArtworkVersion(boolean folder){
        String base;
        synchronized(this){base=packageEpoch+"-"+AppCoverStore.get(context).revision()+"-"+AppArtwork.previewRevision(context)+"-"+new AppFolderStore(context).signature().hashCode();}
        return folder?base+"-"+new DesktopSettingsStore(context).iconShape():base;
    }
    private String resourceCacheKey(String kind,String id){
        if("quiz-art".equals(kind)||"child-rest".equals(kind)||"avatar".equals(kind))return kind+"/"+id;
        return kind+"/"+id+"@"+currentArtworkVersion(AppFolderStore.isFolder(id));
    }
    byte[] resource(String route)throws IOException {
        String[] parts=route.split("/",2);if(parts.length!=2)throw new PhoneSettingsServer.BadInput();
        String kind=parts[0],id=java.net.URLDecoder.decode(parts[1],"UTF-8");Bitmap image=null;
        if("quiz-art".equals(kind)){
            if(!ChildQuizArtwork.validFile(id))throw new PhoneSettingsServer.BadInput();
            String cacheKey=resourceCacheKey(kind,id);
            byte[] cached=resourceCache.get(cacheKey);
            if(cached!=null)return cached;
            try(InputStream input=context.getAssets().open("child-quiz/artwork/"+id+".svg");ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int count;while((count=input.read(buffer))!=-1)out.write(buffer,0,count);
                byte[] bytes=out.toByteArray();resourceCache.put(cacheKey,bytes);return bytes;
            }
        }
        String cacheKey=null;
        try{
            if("child-rest".equals(kind)){
                if(!home.quiet.components.MediaPacks.get(context).ready("rest"))throw new IOException("请先下载休息背景");
                if(!Arrays.asList("cloud","forest","space").contains(id))throw new PhoneSettingsServer.BadInput();
                cacheKey=resourceCacheKey(kind,id);
                byte[] cached=resourceCache.get(cacheKey);if(cached!=null)return cached;
                try(InputStream input=DesktopMedia.image(context,"child-rest/"+id+".webp")){BitmapFactory.Options sample=new BitmapFactory.Options();sample.inSampleSize=4;image=BitmapFactory.decodeStream(input,null,sample);}
            }else if("avatar".equals(kind)){
                String current=new DesktopSettingsStore(context).avatarFile();if(!id.equals(current))throw new PhoneSettingsServer.BadInput();
                cacheKey=resourceCacheKey(kind,id);
                byte[] cached=resourceCache.get(cacheKey);if(cached!=null)return cached;
                File file=new GreetingAvatarStore(context).existing(current);if(file==null)throw new IOException("头像不可用");image=BitmapFactory.decodeFile(file.getPath());
            }else if("cover".equals(kind)||"tile".equals(kind)||"icon".equals(kind)){
                cacheKey=resourceCacheKey(kind,id);
                byte[] cached=resourceCache.get(cacheKey);if(cached!=null)return cached;
                if(AppFolderStore.isFolder(id)){
                    image=AppFolderArtwork.forId(context,id,AppFolderArtwork.currentShape(context));if(image==null)throw new PhoneSettingsServer.BadInput();
                }else if(id.startsWith("quiet:")){if(!Arrays.asList(HomeAppCatalog.WATCH_TV,HomeAppCatalog.DESKTOP_SETTINGS).contains(id))throw new PhoneSettingsServer.BadInput();image=HomeEntryArtwork.render(context,id.equals(HomeAppCatalog.WATCH_TV)?"看电视":"桌面设置",id);}
                else{
                    if(!AppCoverStore.packageName(id))throw new PhoneSettingsServer.BadInput();
                    ApplicationInfo info=context.getPackageManager().getApplicationInfo(id,"icon".equals(kind)?HomeController.METADATA:0);
                    if(!"icon".equals(kind)){
                        boolean useIcon="tile".equals(kind);
                        ResolveInfo launch=new HomeAppCatalog(context).find(id);
                        image=launch==null?AppArtwork.load(context,id,info,useIcon):AppArtwork.load(context,launch,0L,useIcon);
                    }
                    else{Drawable icon=info.loadIcon(context.getPackageManager());image=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(image);icon.setBounds(0,0,96,96);icon.draw(canvas);}
                }
            }else throw new PhoneSettingsServer.BadInput();
            if(image==null)throw new IOException("图片不可用");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            if(!image.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("图片不可用");
            byte[] bytes=out.toByteArray();
            if(cacheKey!=null)resourceCache.put(cacheKey,bytes);
            return bytes;
        }catch(PackageManager.NameNotFoundException|OutOfMemoryError e){throw new IOException("应用图片不可用",e);}finally{if(image!=null)image.recycle();}
    }
    @android.annotation.TargetApi(33) private static final class Api33 {static void register(Context context,BroadcastReceiver receiver,IntentFilter filter){context.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);}}
}
