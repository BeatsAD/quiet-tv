package home.quiet.tv;

import android.content.Context;
import android.os.*;
import androidx.core.util.AtomicFile;
import home.quiet.components.ComponentFiles;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.json.*;
import static home.quiet.tv.SaverLibraryCatalog.*;

/** TV and paired browsers share one selection, one download and independent on-disk packs. */
final class SaverLibrary {
    private static volatile SaverLibrary instance;
    static synchronized SaverLibrary get(Context context){
        if(instance==null)instance=new SaverLibrary(context.getApplicationContext());
        return instance;
    }
    static void clearCache(){
        SaverLibrary current=instance;
        if(current!=null)current.previews.evictAll();
    }
    static void trimMemory(int level){
        if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                ||level>=android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)clearCache();
    }
    private final Context app;
    private final File root;
    private final AtomicFile index;
    private final ScreensaverStore store;
    private final IconLibraryTransfer transfer;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService network=SerialWorker.pool("quiet-saver-net",2,30);
    private final ExecutorService largeImages=SerialWorker.pool("quiet-saver-preview",2,30);
    private final SaverPreviewCache hdCache;
    private final ConcurrentMap<String,FutureTask<byte[]>> loading=new ConcurrentHashMap<>();
    private volatile String focusedHash="";
    private final ExecutorService downloads=SerialWorker.daemon("quiet-saver-dl",30);
    private final ExecutorService local=SerialWorker.daemon("quiet-saver-local",30);
    private final Set<Runnable> observers=new CopyOnWriteArraySet<>();
    private final Map<String,Item> installed=new LinkedHashMap<>();
    private final android.util.LruCache<String,byte[]> previews=new android.util.LruCache<String,byte[]>(2*1024*1024){
        @Override protected int sizeOf(String key,byte[] bytes){return bytes.length;}
    };
    private final CountDownLatch initialized=new CountDownLatch(1);
    // Selection and installation changes are serialized by the existing screensaver store.
    private volatile SaverLibraryCatalog catalog;
    private byte[] key;
    private boolean checking;
    private long checked;
    private String notice="",failure="",busy="",token="";
    private int percent;
    private IconLibraryTransfer.Request task;
    private SaverLibrary(Context context){
        app=context;store=ScreensaverStore.get(app);
        root=new File(app.getFilesDir(),"saver-library");
        hdCache=new SaverPreviewCache(new File(app.getCacheDir(),"saver-previews"));
        index=new AtomicFile(new File(root,"catalog.json"));
        transfer=new IconLibraryTransfer(url->{
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            if(Build.VERSION.SDK_INT<=25)c.setSSLSocketFactory(UpdateTls.create(app));
            return c;
        },"screensavers");
        local.execute(this::initialize);
    }
    private byte[] asset(String path,int limit)throws IOException{
        return ComponentFiles.read(app.getAssets().open("saver-library/"+path),limit);
    }
    private File file(String id){return new File(root,id+".qtv");}
    private void initialize(){
        try{
            key=asset("public-key.der",4096);
            SaverLibraryCatalog current=new SaverLibraryCatalog(asset("catalog.json",LIMIT),key);
            try{
                SaverLibraryCatalog cached=new SaverLibraryCatalog(ComponentFiles.read(index.openRead(),LIMIT),key);
                current.accepts(cached);current=cached;
            }catch(IOException ignored){/* The signed bootstrap is usable without a connection. */}
            Map<String,Item> ready=new LinkedHashMap<>();
            File[] files=root.listFiles((dir,name)->name.endsWith(".qtv"));
            if(files!=null)for(File f:files){
                String id=f.getName().substring(0,f.getName().length()-4);
                if(!validId(id))continue;
                try{
                    Item item=SaverPack.verifyReceipt(f,id,key);
                    ready.put(id,item);
                }catch(IOException ignored){/* Leave damaged downloads replaceable. */}
            }
            hdCache.index();
            synchronized(store){installed.putAll(ready);catalog=current;}
        }catch(IOException error){synchronized(store){failure="屏保目录无法读取";}}
        finally{initialized.countDown();notifyViews(!selected().isEmpty());}
    }
    void observe(Runnable listener){
        observers.add(listener);
        PhoneSettingsSession.get(app).observeConfiguration(listener);
        refresh(false);
    }
    void forget(Runnable listener){
        observers.remove(listener);
        PhoneSettingsSession.get(app).forgetConfiguration(listener);
    }
    private void notifyViews(boolean configuration){
        main.post(()->{
            if(configuration)PhoneSettingsSession.get(app).configurationChanged();
            else for(Runnable listener:observers)listener.run();
        });
    }
    private static List<String> sources(String path){
        return OnlineSources.SAVERS.addresses(path);
    }
    private void awaitReady()throws IOException{
        try{initialized.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
        if(catalog==null)throw new IOException("屏保目录暂不可用");
    }
    void refresh(boolean force){
        synchronized(store){
            long now=SystemClock.elapsedRealtime();
            if(checking||!force&&checked!=0&&now-checked<900000)return;
            checking=true;checked=now;notice="";
        }
        notifyViews(false);
        network.execute(()->{
            try{
                awaitReady();
                SaverLibraryCatalog last=catalog;
                final SaverLibraryCatalog[] result=new SaverLibraryCatalog[1];
                byte[] bytes=transfer.fetch(sources("latest.signed.json"),LIMIT,data->{
                    result[0]=new SaverLibraryCatalog(data,key);last.accepts(result[0]);
                },new IconLibraryTransfer.Request(),force,null);
                if(last.revision!=result[0].revision){
                    FileOutputStream out=index.startWrite();
                    try{out.write(bytes);index.finishWrite(out);}catch(IOException e){index.failWrite(out);throw e;}
                    require(Arrays.equals(index.readFully(),bytes));
                    synchronized(store){catalog=result[0];notice="已更新屏保库";}
                }else if(force)synchronized(store){notice="已是最新版本";}
            }catch(IOException|RuntimeException e){synchronized(store){notice="在线目录暂不可用，已保留本地内容";}}
            finally{synchronized(store){checking=false;}notifyViews(false);}
        });
    }
    private Item find(String id){
        Item item=catalog==null?null:catalog.items.get(id);
        Item saved=installed.get(id);
        return saved!=null&&(item==null||saved.version>item.version)?saved:item;
    }
    // Previewing a card does not select or install a screensaver.
    String previewId(String id){
        synchronized(store){
            if(!id.isEmpty()&&(catalog==null||find(id)!=null))return id;
            return catalog==null?"wedding-swallow":catalog.items.keySet().iterator().next();
        }
    }
    SaverGreeting preview(SaverGreeting current,String id){
        synchronized(store){
            String target=previewId(id.isEmpty()?current.artwork:id);
            if(target.equals(current.artwork))return current;
            Item item=find(target);
            return item==null?current:current.artwork(item);
        }
    }
    boolean ready(String id){
        synchronized(store){return installed.containsKey(id);}
    }
    String selected(){
        synchronized(store){
            ScreensaverSettings current=store.current();
            return current!=null&&current.greetingMode()?current.greeting.artwork:"";
        }
    }
    JSONObject state(boolean chinese)throws JSONException{
        synchronized(store){
            JSONArray list=new JSONArray();
            Set<String> keys=new LinkedHashSet<>();
            if(catalog!=null)keys.addAll(catalog.items.keySet());
            keys.addAll(installed.keySet());
            for(String id:keys){
                Item item=find(id),saved=installed.get(id);
                list.put(new JSONObject().put("id",id).put("name",item.label(chinese)).put("theme",item.theme)
                    .put("version",item.version).put("bytes",item.bytes).put("ready",saved!=null).put("hdHash",item.hdHash)
                    .put("installed",saved==null?0:saved.version).put("update",saved!=null&&saved.version<item.version));
            }
            return new JSONObject().put("saverLibrary",new JSONObject().put("items",list).put("selected",selected())
                .put("checking",checking).put("busy",busy).put("token",token).put("percent",percent)
                .put("notice",notice).put("error",failure).put("revision",catalog==null?0:catalog.revision));
        }
    }
    byte[] thumbnail(String id)throws IOException{
        awaitReady();
        Item item;synchronized(store){item=find(id);}
        if(item==null)throw new IOException("找不到屏保");
        byte[] bytes=previews.get(item.previewHash);
        if(bytes!=null)return bytes;
        try{
            String name=new File(item.preview()).getName();
            bytes=ComponentFiles.read(home.quiet.components.MediaPacks.get(app).image("previews",name),item.previewBytes);
            item.check(bytes,true);
        }catch(IOException missing){
            bytes=hdCache.thumbnail(item);
            if(bytes==null){
                bytes=transfer.fetch(sources(item.preview()),item.previewBytes,b->item.check(b,true),
                    new IconLibraryTransfer.Request(),false,null);
                SaverArtwork.checkThumbnail(bytes);
                hdCache.saveThumbnail(item,bytes);
            }
        }
        SaverArtwork.checkThumbnail(bytes);
        previews.put(item.previewHash,bytes);
        return bytes;
    }
    interface Thumbnail {void show(android.graphics.Bitmap preview);}
    void thumbnail(String id,Thumbnail callback){
        network.execute(()->{
            try{
                byte[] data=thumbnail(id);
                android.graphics.Bitmap image=android.graphics.BitmapFactory.decodeByteArray(data,0,data.length);
                main.post(()->callback.show(image));
            }catch(IOException|RuntimeException|OutOfMemoryError unavailable){main.post(()->callback.show(null));}
        });
    }
    String hdHash(String id){
        synchronized(store){
            Item item=find(id);
            return item==null?"":item.hdHash;
        }
    }
    boolean hdCached(String id){return hdCache.contains(hdHash(id));}
    private byte[] fetchHd(Item item)throws IOException{
        byte[] cached=hdCache.read(item);
        if(cached!=null)return cached;
        byte[] bytes=transfer.fetch(sources(item.hdPreview()),item.hdBytes,data->{
            item.checkHd(data);
            SaverArtwork.checkHd(data);
        },new IconLibraryTransfer.Request(),false,null);
        hdCache.put(item,bytes);
        return bytes;
    }
    byte[] hdPreview(String id)throws IOException{
        awaitReady();
        Item item;synchronized(store){item=find(id);}
        if(item==null||item.hdBytes==0)throw new IOException("暂无高清预览");
        // A paired phone and the TV can request the same image at the same time.
        FutureTask<byte[]> job=new FutureTask<>(()->fetchHd(item));
        FutureTask<byte[]> other=loading.putIfAbsent(item.hdHash,job);
        if(other!=null)job=other;
        try{
            if(other==null)job.run();
            return job.get();
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }catch(ExecutionException e){
            throw new IOException("高清预览暂不可用",e.getCause());
        }finally{
            if(other==null)loading.remove(item.hdHash,job);
        }
    }
    void hdPreview(String id,boolean cachedOnly,Thumbnail callback){
        Item item;synchronized(store){item=find(id);}
        if(item==null||item.hdBytes==0){callback.show(null);return;}
        String hash=item.hdHash;
        focusedHash=hash;
        (cachedOnly?local:largeImages).execute(()->{
            try{
                if(!hash.equals(focusedHash)||!hash.equals(hdHash(id)))return;
                // A stale index entry must not start a network transfer before the dwell timer.
                byte[] data=cachedOnly?hdCache.read(item):hdPreview(id);
                if(!hash.equals(focusedHash))return;
                android.graphics.Bitmap image=data==null?null:android.graphics.BitmapFactory.decodeByteArray(data,0,data.length);
                main.post(()->callback.show(image));
            }catch(IOException|RuntimeException|OutOfMemoryError unavailable){main.post(()->callback.show(null));}
        });
    }
    void remove(String id,boolean expectedActive)throws IOException{
        synchronized(store){
            if(expectedActive!=id.equals(selected()))throw new IOException("屏保选择已更改，请重试");
            action("remove",id);
        }
    }
    void action(String command,String value)throws IOException{
        if(command.equals("refresh")||command.equals("browse")){DesktopMedia.use(app,"previews");refresh(command.equals("refresh"));return;}
        synchronized(store){
            ScreensaverSettings current=store.current();
            if(current==null)throw new IOException("请重新打开屏保设置");
            if(command.equals("cancel")){
                if(task==null||!token.equals(value))throw new IOException("下载任务已结束");
                task.cancel();return;
            }
            failure="";
            Item item=find(value),saved=installed.get(value);
            if(item==null)throw new IOException("屏保已变更，请刷新");
            switch(command){
                case "download":case "update":case "retry":
                    if(task!=null)throw new IOException("请等待当前屏保下载完成");
                    if(!catalog.items.containsKey(value))throw new IOException("该作品已下架");
                    if((!command.equals("retry")&&saved!=null&&saved.version>=item.version)||(command.equals("update")&&saved==null))
                        throw new IOException("下载状态已变更，请重新选择");
                    task=new IconLibraryTransfer.Request();
                    token=UUID.randomUUID().toString();
                    busy=item.id;percent=0;notice="";
                    IconLibraryTransfer.Request request=task;
                    SaverLibraryCatalog source=catalog;
                    downloads.execute(()->download(item,source,request,current,!command.equals("update")));
                    notifyViews(false);return;
                case "use":
                    if(saved==null)throw new IOException("请先下载屏保");
                    apply(current,saved);break;
                case "remove":
                    if(busy.equals(item.id)||saved==null)throw new IOException("请确认下载状态");
                    boolean reset=current.greeting.artwork.equals(item.id);
                    if(reset){
                        ScreensaverSettings fallback=current.greeting(current.greeting.builtin(current.greeting.theme));
                        store.save(current.greetingMode()?fallback.content(ScreensaverSettings.FOLLOW):fallback);
                    }
                    File target=file(item.id);
                    if(target.exists()&&!target.delete()){
                        if(reset)store.save(current);
                        throw new IOException("删除失败，请重试");
                    }
                    installed.remove(item.id);break;
                default:throw new IllegalArgumentException();
            }
        }
        notifyViews(true);
    }
    private void apply(ScreensaverSettings current,Item item)throws IOException{
        store.save(current.content(ScreensaverSettings.GREETING).greeting(current.greeting.artwork(item)));
    }
    private void download(Item item,SaverLibraryCatalog source,IconLibraryTransfer.Request request,
                          ScreensaverSettings before,boolean use){
        boolean changed=false;
        try{
            byte[] bytes=transfer.fetch(sources(item.pack()),item.bytes,data->item.check(data,false),
                request,false,(count,total,switching)->{
                    int progress=(int)(count*95/total);
                    synchronized(store){
                        if(!switching&&progress<percent+2)return;
                        percent=progress;
                    }
                    notifyViews(false);
                });
            request.check();
            SaverArtwork.validate(new SaverPack(item,bytes));
            synchronized(store){
                request.check();
                Item latest=catalog.items.get(item.id);
                require(latest!=null&&latest.version==item.version&&latest.hash.equals(item.hash));
                if(!root.isDirectory()&&!root.mkdirs())throw new IOException("无法创建屏保目录");
                SaverPack.install(file(item.id),source,bytes);
                installed.put(item.id,item);
                ScreensaverSettings current=store.current();
                // A later choice on either screen wins, including a switch away and back.
                if((use&&current==before)||(current.greetingMode()&&current.greeting.artwork.equals(item.id))){
                    apply(current,item);changed=true;
                }else if(use)notice="已下载，屏保设置已更改，请重新选择使用";
            }
        }catch(IOException|RuntimeException|OutOfMemoryError problem){
            synchronized(store){
                try{request.check();failure=installed.get(item.id)==item?"已下载，请重新选择使用":"屏保下载或校验失败，请重试";}
                catch(InterruptedIOException cancelled){failure="";}
            }
        }finally{
            synchronized(store){task=null;busy="";token="";percent=0;}
            notifyViews(changed);
        }
    }
    private SaverArtwork load(SaverGreeting greeting,boolean chinese,boolean small)throws IOException{
        awaitReady();
        greeting=preview(greeting,"");
        String id=greeting.artwork;
        Item saved;synchronized(store){saved=installed.get(id);}
        if(saved==null||!saved.theme.equals(greeting.theme))throw new IOException("请先下载屏保");
        SaverPack pack;
        try{pack=SaverPack.read(file(id),id,key);}
        catch(IOException broken){
            synchronized(store){
                if(installed.get(id)==saved){
                    installed.remove(id);failure="本地屏保不可用，请重新下载";notifyViews(false);
                }
            }
            throw broken;
        }
        return new SaverArtwork(pack,greeting,chinese,small);
    }
    interface Loaded {void show(SaverArtwork frame);}
    void render(SaverGreeting greeting,boolean chinese,boolean small,Loaded done){
        local.execute(()->{
            try{SaverArtwork result=load(greeting,chinese,small);main.post(()->done.show(result));}
            catch(IOException|RuntimeException|OutOfMemoryError failure){main.post(()->done.show(null));}
        });
    }
    byte[] phonePreview(String id,boolean chinese)throws IOException{
        awaitReady();
        ScreensaverSettings current=store.current();
        if(current==null||!ready(id))throw new IOException("请先下载屏保");
        try{return load(preview(current.greeting,id),chinese,true).jpeg();}
        catch(OutOfMemoryError error){throw new IOException("屏保预览暂不可用",error);}
    }
}
