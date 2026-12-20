package home.quiet.components;

import android.content.Context;
import android.content.SharedPreferences;
import home.quiet.tv.BuildConfig;
import android.content.res.AssetFileDescriptor;
import android.os.*;
import home.quiet.tv.UpdateTls;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** First use starts a pinned download. Signed media updates keep the previous pack live until verified. */
public final class MediaPacks {
    private static final long DAY=TimeUnit.DAYS.toMillis(1),HOUR=TimeUnit.HOURS.toMillis(1);
    private final SharedPreferences prefs;
    private final File root;
    private final JSONObject initialCatalog;
    private final byte[] key;
    private final Runnable scheduled=this::workerCheck;
    private boolean checking;
    private static MediaPacks instance;
    public static synchronized MediaPacks get(Context context){
        if(instance==null)instance=new MediaPacks(context.getApplicationContext());
        return instance;
    }
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Set<Runnable> observers=new CopyOnWriteArraySet<>();
    private final Map<String,MediaPack> packs=new LinkedHashMap<>();
    private final ExecutorService worker=new ThreadPoolExecutor(0,1,30,TimeUnit.SECONDS,
        new LinkedBlockingQueue<>(),r->new Thread(r,"quiet-media-packs"));

    private MediaPacks(Context context){
        app=context;
        root=new File(app.getFilesDir(),"desktop-media");
        prefs=app.getSharedPreferences("desktop-media",Context.MODE_PRIVATE);
        try{
            initialCatalog=new JSONObject(new String(ComponentFiles.read(app.getAssets().open("media-packs.json"),8192),"UTF-8"));
            key=ComponentFiles.read(app.getAssets().open("components/media-public.der"),4096);
            for(String id:Arrays.asList("holiday","rest","previews","ambience")){
                if(!initialCatalog.has(id))continue;
                MediaPack pack=new MediaPack(root,id,initialCatalog.getJSONObject(id));
                packs.put(id,pack);
                if(pack.file.isFile()||prefs.contains(id))pack.status="checking";
            }
            worker.execute(()->{
                for(MediaPack pack:new ArrayList<>(packs.values()))if("checking".equals(pack.status))restore(pack);
            });
        }catch(IOException|JSONException e){throw new IllegalStateException("素材清单不可用",e);}
    }

    public void observe(Runnable listener){observers.add(listener);listener.run();}
    public void remove(Runnable listener){observers.remove(listener);}
    private void changed(){main.post(()->{for(Runnable listener:observers)listener.run();});}
    public synchronized boolean ready(String id){MediaPack pack=packs.get(id);return pack!=null&&pack.ready;}
    public synchronized boolean supported(String id){return packs.containsKey(id);}
    public synchronized String state(String id){return packs.get(id).status;}
    public synchronized long size(String id){return packs.get(id).size;}
    public synchronized int percent(String id){
        MediaPack p=packs.get(id);
        return p.ready?100:"downloading".equals(p.status)?(int)Math.min(99,p.received*100/p.size):0;
    }
    public synchronized long remaining(){
        long bytes=0;
        for(MediaPack p:packs.values())if(!p.ready&&!busy(p))bytes+=p.size;
        return bytes;
    }
    public synchronized void startAll()throws IOException{
        for(MediaPack p:packs.values()){
            if("checking".equals(p.status))p.requested=true;
            else if(!p.ready&&!busy(p))action(p.id,"start");
        }
    }
    public synchronized JSONObject snapshot()throws JSONException{
        JSONObject all=new JSONObject();
        for(MediaPack p:packs.values())all.put(p.id,new JSONObject().put("ready",p.ready).put("state",p.status)
            .put("percent",percent(p.id)).put("paused",prefs.getBoolean("paused."+p.id,false))
            .put("bytes",p.size).put("file",p.file.getName()).put("message",p.message));
        return all;
    }
    private synchronized MediaPack pack(String id)throws IOException{
        MediaPack result=packs.get(id);
        if(result==null)throw new IOException("当前版本不支持此素材包");
        return result;
    }
    public synchronized InputStream image(String id,String name)throws IOException{return pack(id).open(name);}
    public synchronized AssetFileDescriptor sound(String name)throws IOException{
        MediaPack p=pack("ambience");
        JSONArray section=p.audio.optJSONArray(name);
        if(!p.ready||section==null)throw new FileNotFoundException("请先下载天气音效");
        return new AssetFileDescriptor(ParcelFileDescriptor.open(p.file,ParcelFileDescriptor.MODE_READ_ONLY),
            section.optLong(0),section.optLong(1));
    }
    private synchronized void begin(MediaPack p,String action)throws IOException{
        if(busy(p))throw new IOException("素材正在处理中，请稍后重试");
        if(p.ready)throw new IOException("素材已安装");
        p.status=action;p.message="";p.received=0;changed();
    }
    private boolean busy(MediaPack p){return Arrays.asList("checking","queued","downloading","importing","updating").contains(p.status);}
    private synchronized void finish(MediaPack p,String error){
        p.status=p.ready?"ready":error.isEmpty()?"missing":"failed";
        p.message=error;p.transfer=null;
        if(p.ready){
            p.requested=false;
            if(prefs.contains("paused."+p.id))prefs.edit().remove("paused."+p.id).apply();
            schedule(60_000);
        }
        changed();
    }
    public synchronized String label(String id){
        MediaPack p=packs.get(id);
        if(p==null)return "不支持";
        switch(p.status){
            case "updating":return "正在更新";
            case "checking":return "正在校验";
            case "importing":return "正在导入";
            case "queued":return "等待下载";
            case "downloading":return "正在下载  "+percent(id)+"%";
            case "failed":return p.message;
            default:return p.ready?"已安装":"未下载";
        }
    }
    public synchronized void action(String id,String action)throws IOException{
        MediaPack p=pack(id);
        if("auto".equals(action)){use(id);return;}
        if("later".equals(action)){
            if("failed".equals(p.status)){p.requested=false;finish(p,"");}
            return;
        }
        if("cancel".equals(action)){
            if(p.transfer!=null){
                prefs.edit().putBoolean("paused."+id,true).apply();
                p.requested=false;p.transfer.cancel();
                if("queued".equals(p.status))finish(p,"");
            }
            return;
        }
        if("remove".equals(action)){
            if(!p.ready)throw new IOException("素材尚未安装");
            if(busy(p))throw new IOException("请等待素材处理完成");
            if(p.file.exists()&&!p.file.delete())throw new IOException("无法移除素材包");
            prefs.edit().putBoolean("paused."+id,true).remove(id).apply();
            try{
                packs.put(id,new MediaPack(root,id,initialCatalog.getJSONObject(id)));
            }catch(JSONException e){throw new IOException("素材清单不可用",e);}
            changed();return;
        }
        if(!"start".equals(action))throw new IOException("不支持的素材操作");
        begin(p,"queued");
        if(prefs.contains("paused."+id))prefs.edit().remove("paused."+id).apply();
        p.requested=true;
        ComponentTransfer transfer=transport(new ComponentTransfer.Listener(){
            long last;
            public void progress(long bytes,long total){
                p.received=bytes;
                if(SystemClock.elapsedRealtime()-last>250){last=SystemClock.elapsedRealtime();changed();}
            }
        });
        p.transfer=transfer;
        worker.execute(()->{
            synchronized(MediaPacks.this){
                if(p.transfer!=transfer)return;
                p.status="downloading";changed();
            }
            ComponentRepository.beginForegroundTransfer();
            try{
                download(p,transfer);
                finish(p,"");
            }catch(IOException|RuntimeException error){
                synchronized(MediaPacks.this){
                    p.retryAfter=SystemClock.elapsedRealtime()+300_000;
                    finish(p,transfer.cancelled()?"":"下载未完成，可用手机导入素材包");
                    if(p.requested)main.postDelayed(()->{synchronized(MediaPacks.this){if(p.requested&&packs.get(id)==p)use(id);}},300_000);
                }
            }finally{ComponentRepository.endForegroundTransfer();}
        });
    }
    public void upload(String id,InputStream in,long length,ComponentFiles.Active active)throws IOException{
        MediaPack p;
        synchronized(this){p=pack(id);begin(p,"importing");}
        try{p.receive(in,length,active);}
        finally{finish(p,p.ready?"":"导入失败，请核对素材包");}
    }

    /** Idempotent across repeated UI renders, restore and concurrent TV/phone use. */
    public synchronized void use(String id){
        MediaPack p=packs.get(id);
        if(p==null||p.ready||prefs.getBoolean("paused."+id,false))return;
        if(p.status.equals("checking")){p.requested=true;return;}
        if(busy(p)||SystemClock.elapsedRealtime()<p.retryAfter)return;
        try{action(id,"start");}catch(IOException e){finish(p,"素材暂不可用");}
    }

    private ComponentTransfer transport(ComponentTransfer.Listener listener){
        return new ComponentTransfer(url->{
            HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();
            if(Build.VERSION.SDK_INT<=25)connection.setSSLSocketFactory(UpdateTls.create(app));
            return connection;
        },SystemClock::elapsedRealtime,()->{},listener);
    }
    private void download(MediaPack p,ComponentTransfer transfer)throws IOException{
        p.prepare();
        transfer.download(MediaFeed.BASE+"media/"+p.file.getName(),p.size,p.hash,p.partial);
        p.commit(()->{if(transfer.cancelled())throw new InterruptedIOException();});
    }
    private MediaFeed verify(byte[] bytes,long floor)throws IOException{
        return new MediaFeed(bytes,key,root,BuildConfig.UPDATE_COMPATIBILITY,floor);
    }
    private void restore(MediaPack initial){
        MediaPack local=initial;
        try{
            String saved=prefs.getString(initial.id,null);
            if(saved!=null){
                MediaPack previous=verify(saved.getBytes("UTF-8"),1).packs.get(initial.id);
                if(previous!=null&&previous.verified(previous.file))local=previous;
            }
        }catch(IOException ignored){/* A damaged receipt cannot authorize an archive. */}
        boolean valid=local!=initial;
        if(!valid)try{valid=initial.verified(initial.file);}catch(IOException ignored){}
        synchronized(this){
            local.ready=valid;
            packs.put(initial.id,local);
            finish(local,local.ready?"":"素材不可用，请重新下载");
            if(initial.requested)use(initial.id);
        }
    }
    private void schedule(long delay){
        main.removeCallbacks(scheduled);
        main.postDelayed(scheduled,delay);
    }
    private synchronized void workerCheck(){
        if(checking)return;
        boolean installed=false;
        for(MediaPack p:packs.values())if(p.ready){installed=true;break;}
        if(!installed)return;
        long due=prefs.getLong("checked",0)+DAY-System.currentTimeMillis();
        if(due>0&&due<=DAY){schedule(due);return;}
        if(!ComponentRepository.mediaIdle()){schedule(60_000);return;}
        checking=true;
        worker.execute(this::updateInstalled);
    }
    private void updateInstalled(){
        boolean success=false;
        try{
            long floor=prefs.getLong("revision",1);
            byte[] raw=transport(new ComponentTransfer.Listener(){}).manifest(MediaFeed.INDEX,MediaFeed.LIMIT,
                    bytes->verify(bytes,floor).revision);
            MediaFeed feed=verify(raw,floor);
            if(!prefs.edit().putLong("revision",feed.revision).commit())throw new IOException("无法保存素材版本");
            boolean complete=true;
            for(MediaPack next:feed.packs.values()){
                if(!ComponentRepository.mediaIdle()){complete=false;break;}
                MediaPack current=pack(next.id);
                synchronized(this){
                    if(!current.ready||current.hash.equals(next.hash)||busy(current))continue;
                    current.status="updating";changed();
                }
                try{
                    download(next,transport(new ComponentTransfer.Listener(){}));
                    if(!prefs.edit().putString(next.id,feed.envelope).commit())throw new IOException("无法保存素材版本");
                    synchronized(this){
                        packs.put(next.id,next);
                        finish(next,"");
                    }
                    // Only retire this superseded private cache entry after the durable switch.
                    if(!current.file.equals(next.file))current.file.delete();
                }catch(IOException|RuntimeException e){
                    complete=false;
                    synchronized(this){current.status="ready";changed();}
                }
            }
            success=complete;
            if(complete)prefs.edit().putLong("checked",System.currentTimeMillis()).apply();
        }catch(IOException|RuntimeException ignored){/* Offline use always keeps the last verified files. */}
        finally{
            synchronized(this){checking=false;schedule(success?DAY:HOUR);}
        }
    }
}
