package home.quiet.components;

import static home.quiet.components.ComponentManifest.WEATHER_STATIC;

import android.app.ActivityManager;
import android.content.*;
import android.content.pm.ConfigurationInfo;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.*;
import androidx.core.util.AtomicFile;
import home.quiet.tv.UpdateTls;
import java.io.*;
import java.net.URL;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocketFactory;
import org.json.*;

/** Opt-in resources, each with a separately verified receipt and release history. */
public final class ComponentRepository {
    public static final String INDEX="https://github.com/BeatsAD/quiet-tv/releases/download/v2.0.0/QuietTV_components.json";
    public static final String WEATHER_INDEX="https://github.com/BeatsAD/quiet-tv-components/releases/download/weather-v2.0.0/QuietTV_components.json";
    public static final String WEATHER_STATIC_INDEX="https://raw.githubusercontent.com/BeatsAD/quiet-tv-components/main/feeds/weather-static.json";
    private static final String WEATHER_STATIC_FIRST_RELEASE="https://github.com/BeatsAD/quiet-tv-components/releases/download/weather-static-v1.1.0/QuietTV_components.json";
    private static final String[] IDS={"weather",WEATHER_STATIC,"tailscale"};
    private static final long IDLE_CHECK_MS=60_000L;
    private static final AtomicInteger foregroundTransfers=new AtomicInteger();
    private static volatile long foregroundQuietAfter;
    public interface Listener {void changed();}
    private static ComponentRepository instance;
    public static synchronized ComponentRepository get(Context context){if(instance==null)instance=new ComponentRepository(context);return instance;}
    private final Context context;private final String target;private final File root;private final SharedPreferences preferences;
    private final Handler main=new Handler(Looper.getMainLooper());private final ExecutorService worker=createWorker();
    private static ExecutorService createWorker(){
        ThreadPoolExecutor pool=new ThreadPoolExecutor(0,1,30L,TimeUnit.SECONDS,new LinkedBlockingQueue<>(),r->{Thread t=new Thread(r,"quiet-components");t.setDaemon(true);return t;});
        pool.allowCoreThreadTimeOut(true);return pool;
    }
    private final Set<Listener> listeners=new CopyOnWriteArraySet<>();private final Map<String,State> states=new HashMap<>();
    private final Map<String,File> ready=new HashMap<>();private final Map<String,ComponentManifest.Artifact> installed=new HashMap<>();
    private final Map<File,Integer> resourceUsers=new HashMap<>();
    private final Map<String,Long> records=new HashMap<>();private final Set<String> restoring=new HashSet<>();
    private final Map<String,ComponentManifest> catalogs=new HashMap<>();private String loadedHash="";
    private final Set<String> refreshing=new HashSet<>(),refreshed=new HashSet<>();
    private final Runnable staticCheck=this::queueStaticCheck;
    private final long earliestStaticCheck=SystemClock.elapsedRealtime()+IDLE_CHECK_MS;
    private SSLSocketFactory compatibleTls;
    private boolean tlsInitialized;
    private static final class State {volatile String state="missing",message="",task="";volatile long received,total;volatile boolean cancelled,uninstallPending,silent;volatile ComponentTransfer transfer;}
    private static final class Deferred extends InterruptedIOException {}

    /** Used by foreground HTTP transfers and by the desktop's remote-control input. */
    public static void beginForegroundTransfer(){foregroundTransfers.incrementAndGet();}
    public static void endForegroundTransfer(){foregroundTransfers.decrementAndGet();}
    public static synchronized void deferStaticUpdates(long millis){
        foregroundQuietAfter=Math.max(foregroundQuietAfter,SystemClock.elapsedRealtime()+millis);
    }
    private ComponentRepository(Context supplied){
        context=supplied.getApplicationContext();target=context.getPackageName().startsWith("home.quiet.mobile")?"phone":"tv";root=new File(context.getFilesDir(),"components");preferences=context.getSharedPreferences("optional-components-v1",Context.MODE_PRIVATE);
        for(String id:IDS){State s=new State();if(preferences.getBoolean(id+".working",false)){s.state="failed";s.message="上次下载已中断，请重新下载";}if(isWeather(id)&&preferences.getBoolean(id+".uninstallPending",false)){s.uninstallPending=true;s.state="remove_failed";s.message="上次卸载未完成，请重试卸载";}states.put(id,s);}
        worker.execute(()->{for(String id:IDS)restore(id);cleanupStatic();notifyChanged();scheduleStaticCheck(0);});
    }
    public void add(Listener listener){observe(listener);refresh();}
    public void observe(Listener listener){listeners.add(listener);listener.changed();}
    public void remove(Listener listener){listeners.remove(listener);}
    private String indexUrl(String id){return id.equals("weather")?WEATHER_INDEX:INDEX;}
    private long minimumRevision(String id){return preferences.getLong(id+".revision",WEATHER_STATIC.equals(id)?0:preferences.getLong("revision",0));}
    public static boolean isWeather(String id){return "weather".equals(id)||WEATHER_STATIC.equals(id);}
    public synchronized void refresh(){for(String id:new String[]{"weather","tailscale"}){if(refreshing.contains(id)||refreshed.contains(id)||!reason(id).isEmpty())continue;refreshing.add(id);worker.execute(()->{try{ComponentManifest found=ComponentManifest.verify(fetchIndex(id,transfer(id,null)),key(),minimumRevision(id));synchronized(this){catalogs.put(id,found);}}catch(IOException e){State s=states.get(id);if(s.state.equals("missing"))s.message=e.getMessage();}finally{synchronized(this){refreshing.remove(id);refreshed.add(id);}notifyChanged();}});}}
    private void notifyChanged(){main.post(()->{for(Listener listener:listeners)listener.changed();});}
    public String reason(String id){
        if(!isWeather(id)&&!id.equals("tailscale"))return "不支持的组件";
        if(id.equals("tailscale")){if(Build.VERSION.SDK_INT<26)return "需要64位安卓8及以上系统";if(!android.os.Process.is64Bit()||!Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a"))return "需要ARM64应用运行环境";return "";}
        if(!target.equals("tv"))return "天气资源保存在电视";
        if(WEATHER_STATIC.equals(id))return Build.VERSION.SDK_INT>=19?"":"需要安卓4.4及以上系统";
        if(Build.VERSION.SDK_INT<21)return "当前系统不支持动态天气";
        ActivityManager manager=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        ConfigurationInfo info=manager==null||manager.isLowRamDevice()?null:manager.getDeviceConfigurationInfo();
        return info!=null&&info.reqGlEsVersion>=0x30000?"":"当前设备不支持动态天气效果";
    }
    public synchronized boolean isReady(String id){
        State s=states.get(id);if(s==null||s.uninstallPending)return false;
        File record=new File(root,id+".json"),backup=new File(root,id+".json.bak");
        long modified=record.isFile()?record.lastModified():backup.lastModified();
        if(modified>0&&!Long.valueOf(modified).equals(records.get(id))&&!busy(s)&&restoring.add(id))worker.execute(()->{
            try{restore(id);}finally{synchronized(this){restoring.remove(id);}notifyChanged();if(WEATHER_STATIC.equals(id))scheduleStaticCheck(0);}
        });
        return ready.containsKey(id)&&reason(id).isEmpty();
    }
    public synchronized String readyKey(String id){return isReady(id)?ready.get(id).getName():"";}
    public static final class Resources implements Closeable {
        private final File directory;private final ComponentManifest.Artifact artifact;
        private final ComponentRepository owner;private boolean closed;
        private Resources(ComponentRepository owner,File directory,ComponentManifest.Artifact artifact){this.owner=owner;this.directory=directory;this.artifact=artifact;}
        public String key(){return directory.getName();}
        public StaticWeatherPack staticWeatherPack()throws IOException{
            if(!WEATHER_STATIC.equals(artifact.id))throw new IOException("静态天气资源不可用");
            return StaticWeatherPack.read(new FileInputStream(file("index.json")),artifact.version,artifact.files.keySet());
        }
        public boolean contains(String name){return artifact.files.containsKey(name);}
        public synchronized File file(String name)throws IOException{if(closed)throw new IOException("组件资源已释放");ComponentManifest.Entry entry=artifact.files.get(name);if(entry==null)throw new IOException("组件不包含此资源");File f=new File(directory,name);ComponentFiles.requireChild(directory,f);if(!f.isFile()||f.length()!=entry.bytes)throw new IOException("组件资源不完整");return f;}
        @Override public synchronized void close(){
            if(closed)return;
            closed=true;
            synchronized(owner){
                Integer users=owner.resourceUsers.get(directory);
                if(users==null||users<=1){
                    owner.resourceUsers.remove(directory);
                    if(WEATHER_STATIC.equals(artifact.id)&&!directory.equals(owner.ready.get(artifact.id))
                        &&!owner.states.get(artifact.id).uninstallPending)owner.worker.execute(owner::cleanupStatic);
                }else owner.resourceUsers.put(directory,users-1);
                owner.notifyAll();
            }
        }
    }
    public synchronized Resources resources(String id)throws IOException{if(!isReady(id))throw new IOException("需要先下载资源才能使用");File directory=ready.get(id);Integer users=resourceUsers.get(directory);resourceUsers.put(directory,users==null?1:users+1);return new Resources(this,directory,installed.get(id));}
    public synchronized File file(String id,String name)throws IOException{
        ComponentManifest.Artifact a=installed.get(id);File directory=ready.get(id);
        if(directory==null||a==null||!a.files.containsKey(name))throw new IOException("需要先下载组件才能使用");File f=new File(directory,name);
        if(!f.isFile()||f.length()!=a.files.get(name).bytes)throw new IOException("组件文件不完整，请重新下载");return f;
    }
    public synchronized JSONObject state(String id){
        State s=states.get(id);if(s==null)throw new IllegalArgumentException("component");String reason=reason(id);ComponentManifest catalog=catalogs.get(id);ComponentManifest.Artifact local=installed.get(id),a=catalog==null?local:catalog.select(target,id);
        boolean staticWeather=WEATHER_STATIC.equals(id),uninstall=isWeather(id)&&target.equals("tv");
        ComponentManifest.Artifact shown=staticWeather&&local!=null?local:a;
        try{JSONObject result=new JSONObject().put("id",id).put("target",target).put("supported",reason.isEmpty()).put("reason",reason)
            .put("state",reason.isEmpty()||s.uninstallPending?s.state:"unsupported").put("message",s.message).put("taskId",s.task).put("ready",isReady(id)).put("version",shown==null?"":shown.version)
            .put("updateAvailable",isWeather(id)&&a!=null&&local!=null&&!a.sha256.equals(local.sha256))
            .put("uninstallSupported",uninstall).put("canUninstall",uninstall&&(s.uninstallPending||ready.containsKey(id)||(staticWeather?ComponentFiles.hasStaticWeather(root):ComponentFiles.hasWeather(root))))
            .put("downloadedBytes",s.received).put("totalBytes",s.total>0?s.total:a==null?0:a.bytes).put("expandedBytes",a==null?0:a.expandedBytes).put("updatePending",id.equals("tailscale")&&!loadedHash.isEmpty()&&installed.get(id)!=null&&!loadedHash.equals(installed.get(id).sha256));
            if(staticWeather)result.put("silentCheckedAt",Math.max(preferences.getLong(id+".silentCheckAt",0),preferences.getLong(id+".silentAttemptAt",0)))
                .put("silentUpdatedAt",preferences.getLong(id+".silentUpdatedAt",0))
                .put("silentRetryAt",preferences.getLong(id+".silentRetryAt",0))
                .put("silentMessage",preferences.getString(id+".silentMessage",""));
            return result;
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    public synchronized JSONObject snapshot(){try{return new JSONObject().put("hostApi",1).put("weather",state("weather")).put(WEATHER_STATIC,state(WEATHER_STATIC)).put("tailscale",state("tailscale"));}catch(JSONException e){throw new IllegalStateException(e);}}
    private static boolean busy(State s){return "checking".equals(s.state)||"downloading".equals(s.state)||"verifying".equals(s.state);}
    public synchronized String start(String id)throws IOException{
        if(!reason(id).isEmpty())throw new IOException(reason(id));State s=states.get(id);
        if(s.uninstallPending)throw new IOException("请先完成天气资源卸载");
        if(busy(s))return s.task;
        begin(s,false);
        preferences.edit().putBoolean(id+".working",true).apply();
        worker.execute(()->download(id,s,false));return s.task;
    }
    private void begin(State s,boolean silent){
        s.task=UUID.randomUUID().toString();s.state="checking";s.message="正在读取组件信息";s.received=0;s.total=0;s.cancelled=false;s.silent=silent;
        notifyChanged();
    }
    public synchronized void cancel(String id){State s=states.get(id);if(s!=null&&busy(s)){s.cancelled=true;if(s.transfer!=null)s.transfer.cancel();}}
    public synchronized void uninstallWeather(String id,ComponentFiles.Active prepare)throws IOException{
        if(!isWeather(id)||!target.equals("tv"))throw new IOException("天气资源保存在电视");State s=states.get(id);
        if(s.state.equals("removing"))return;
        if(busy(s))throw new IOException("请先取消下载，等待停止后再卸载");
        if(!preferences.edit().putBoolean(id+".uninstallPending",true).commit())throw new IOException("无法保存卸载状态");
        s.uninstallPending=true;s.state="removing";s.message="正在卸载天气资源";s.task=UUID.randomUUID().toString();notifyChanged();
        worker.execute(()->{
            try{
                prepare.check();synchronized(this){ready.remove(id);installed.remove(id);records.remove(id);}
                notifyChanged();awaitWeatherRelease(id);
                if(WEATHER_STATIC.equals(id))ComponentFiles.uninstallStaticWeather(root);else ComponentFiles.uninstallWeather(root);
                SharedPreferences.Editor saved=preferences.edit().remove(id+".uninstallPending").putBoolean(id+".working",false);
                if(WEATHER_STATIC.equals(id))saved.remove(id+".silentCheckAt").remove(id+".silentAttemptAt").remove(id+".silentRetryAt")
                    .remove(id+".silentFailCount").remove(id+".silentUpdatedAt").remove(id+".silentMessage");
                if(!saved.commit())throw new IOException("无法保存卸载结果，请重试卸载");
                synchronized(this){s.uninstallPending=false;s.state="missing";s.message="";s.task="";s.received=s.total=0;}
            }catch(Exception e){s.state="remove_failed";s.message=e instanceof IOException?e.getMessage():"卸载未完成，请重试卸载";}finally{notifyChanged();if(WEATHER_STATIC.equals(id))scheduleStaticCheck(0);}
        });
    }
    private synchronized void awaitWeatherRelease(String id)throws IOException{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(hasWeatherReaders(id)){long remaining=deadline-System.nanoTime();if(remaining<=0)throw new IOException("天气背景尚未释放，请重试卸载");try{TimeUnit.NANOSECONDS.timedWait(this,remaining);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException("卸载已中断，请重试卸载");}}
    }
    private boolean hasWeatherReaders(String id){
        for(File file:resourceUsers.keySet())if(file.getName().matches(id+"-[0-9].*"))return true;
        return false;
    }

    static boolean mediaIdle(){return foregroundTransfers.get()==0&&SystemClock.elapsedRealtime()>=foregroundQuietAfter;}
    private synchronized boolean staticIdle(){
        if(foregroundTransfers.get()>0||SystemClock.elapsedRealtime()<foregroundQuietAfter||!refreshing.isEmpty())return false;
        for(String id:IDS){
            State state=states.get(id);
            if("removing".equals(state.state)||!state.silent&&busy(state))return false;
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private boolean connected(){
        ConnectivityManager manager=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo network=manager==null?null:manager.getActiveNetworkInfo();
        return network!=null&&network.isConnected()&&(network.getType()==ConnectivityManager.TYPE_WIFI||network.getType()==ConnectivityManager.TYPE_ETHERNET);
    }

    private void scheduleStaticCheck(long wait){
        main.post(()->{
            main.removeCallbacks(staticCheck);
            long now=System.currentTimeMillis();
            long delay=StaticWeatherUpdatePolicy.delay(isReady(WEATHER_STATIC),now,
                preferences.getLong(WEATHER_STATIC+".silentCheckAt",0),preferences.getLong(WEATHER_STATIC+".silentRetryAt",0));
            if(delay!=Long.MAX_VALUE)main.postDelayed(staticCheck,
                Math.max(Math.max(wait,delay),earliestStaticCheck-SystemClock.elapsedRealtime()));
        });
    }

    private synchronized void queueStaticCheck(){
        State state=states.get(WEATHER_STATIC);
        if(!isReady(WEATHER_STATIC))return;
        if(!staticIdle()||busy(state)||!connected()){scheduleStaticCheck(IDLE_CHECK_MS);return;}
        begin(state,true);
        worker.execute(()->{
            int previous=android.os.Process.getThreadPriority(android.os.Process.myTid());
            try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);download(WEATHER_STATIC,state,true);}
            finally{android.os.Process.setThreadPriority(previous);}
        });
    }

    private void alive(State s)throws IOException{
        if(s.cancelled)throw new InterruptedIOException("下载已取消");
        if(s.silent&&!staticIdle())throw new Deferred();
    }

    private void silentResult(boolean updated,String failure,boolean cancelled){
        long now=System.currentTimeMillis();
        String id=WEATHER_STATIC;
        SharedPreferences.Editor change=preferences.edit();
        if(failure!=null){
            int failures=cancelled?1:Math.min(3,1+preferences.getInt(id+".silentFailCount",0));
            change.putInt(id+".silentFailCount",failures).putLong(id+".silentRetryAt",now+StaticWeatherUpdatePolicy.backoff(failures))
                .putString(id+".silentMessage",failure);
        }else{
            change.putLong(id+".silentCheckAt",now).remove(id+".silentRetryAt").remove(id+".silentFailCount").remove(id+".silentMessage");
            if(updated)change.putLong(id+".silentUpdatedAt",now);
        }
        change.apply();
    }

    private void download(String id,State s,boolean silent){
        boolean staticWeather=WEATHER_STATIC.equals(id),deferred=false;
        ComponentTransfer transfer=transfer(id,s);s.transfer=transfer;
        try{
            alive(s);
            if(staticWeather)preferences.edit().putLong(id+".silentAttemptAt",System.currentTimeMillis()).apply();
            byte[] envelope=fetchIndex(id,transfer);ComponentManifest index=ComponentManifest.verify(envelope,key(),minimumRevision(id));
            ComponentManifest.Artifact a=index.select(target,id);if(a==null)throw new IOException("当前组件尚未发布");if(Build.VERSION.SDK_INT<a.minSdk)throw new IOException("当前系统不支持此组件");
            alive(s);
            synchronized(this){catalogs.put(id,index);s.total=a.bytes;if(installed.containsKey(id)&&ready.containsKey(id)&&installed.get(id).sha256.equals(a.sha256)){s.state="ready";s.message=silent?"":"组件已是当前版本";s.received=a.bytes;preferences.edit().putLong(id+".revision",index.revision).apply();if(staticWeather)silentResult(false,null,false);return;}s.state="downloading";s.message="正在下载";}notifyChanged();
            if(!root.isDirectory()&&!root.mkdirs())throw new IOException("无法创建组件目录");
            // A signed artifact hash is stable across sources, manual retries and process restarts.
            File archive=new File(root,"download-"+id+"-"+a.sha256+".zip");s.received=archive.isFile()?Math.min(archive.length(),a.bytes):0;
            ComponentFiles.requireChild(root,archive);
            if(silent?!StaticWeatherUpdatePolicy.hasSpace(root.getUsableSpace(),a.bytes,a.expandedBytes)
                :root.getUsableSpace()<a.bytes-s.received+a.expandedBytes+4L*1024*1024)throw new IOException("设备空间不足，请释放空间后重试");
            transfer.download(a.url,a.bytes,a.sha256,archive);alive(s);s.state="verifying";s.message="正在校验";notifyChanged();
            File directory=ComponentFiles.install(root,archive,a,()->alive(s));alive(s);
            JSONObject receipt=new JSONObject().put("directory",directory.getName()).put("envelope",new String(envelope,"UTF-8"));
            AtomicFile record=new AtomicFile(new File(root,id+".json"));FileOutputStream out=record.startWrite();
            byte[] saved=receipt.toString().getBytes("UTF-8");
            try{out.write(saved);out.getFD().sync();record.finishWrite(out);}catch(Exception e){record.failWrite(out);throw e;}
            if(!Arrays.equals(saved,ComponentFiles.read(record.openRead(),ComponentManifest.MAX_BYTES*2)))throw new IOException("无法确认组件安装结果");
            synchronized(this){ready.put(id,directory);installed.put(id,a);records.put(id,new File(root,id+".json").lastModified());s.state="ready";s.message="";}
            preferences.edit().putLong(id+".revision",index.revision).apply();
            if(staticWeather)silentResult(silent,null,false);
        }catch(Exception e){
            String message=s.cancelled?"下载已取消":e instanceof IOException&&e.getMessage()!=null?e.getMessage():"组件未能完成校验，请重试";
            deferred=e instanceof Deferred&&!s.cancelled;
            if(silent){s.state="ready";s.message="";if(!deferred)silentResult(false,message,s.cancelled);}
            else{s.state=s.cancelled?"cancelled":"failed";s.message=message;}
        }finally{
            s.transfer=null;s.silent=false;
            if(!silent)preferences.edit().putBoolean(id+".working",false).apply();
            if(staticWeather){cleanupStatic();scheduleStaticCheck(deferred?IDLE_CHECK_MS:0);}
            notifyChanged();
        }
    }
    private void restore(String id){
        if(states.get(id).uninstallPending)return;
        File record=new File(root,id+".json"),backup=new File(root,id+".json.bak");
        if(!record.isFile()&&!backup.isFile())return;
        try{
            ComponentFiles.requireChild(root,record);ComponentFiles.requireChild(root,backup);
            JSONObject j=new JSONObject(new String(ComponentFiles.read(new AtomicFile(record).openRead(),ComponentManifest.MAX_BYTES*2),"UTF-8"));ComponentManifest index=ComponentManifest.verify(j.getString("envelope").getBytes("UTF-8"),key(),0);ComponentManifest.Artifact a=index.select(target,id);
            String name=j.getString("directory");if(a==null||!name.matches(id+"-[a-zA-Z0-9.-]{1,100}"))throw new IOException("组件记录无效");if(!reason(id).isEmpty()){synchronized(this){records.put(id,record.lastModified());}return;}File directory=new File(root,name);ComponentFiles.requireChild(root,directory);ComponentFiles.verify(directory,a);
            synchronized(this){
                State s=states.get(id);if(s.uninstallPending)return;
                ready.put(id,directory);installed.put(id,a);records.put(id,record.lastModified());
                if(!busy(s)){s.state="ready";s.message="";s.total=a.bytes;s.received=a.bytes;}
                if(index.revision>minimumRevision(id))preferences.edit().putLong(id+".revision",index.revision).apply();
            }
        }catch(Exception e){synchronized(this){State s=states.get(id);if(s.uninstallPending)return;records.put(id,record.lastModified());ready.remove(id);installed.remove(id);s.state="failed";s.message="本地组件无法验证，请重新下载";}}
    }
    private void cleanupStatic(){
        File directory;
        ComponentManifest.Artifact artifact;
        Set<File> leased;
        synchronized(this){
            if(states.get(WEATHER_STATIC).uninstallPending||!ready.containsKey(WEATHER_STATIC))return;
            directory=ready.get(WEATHER_STATIC);artifact=installed.get(WEATHER_STATIC);leased=new HashSet<>(resourceUsers.keySet());
        }
        try{ComponentFiles.retireStaticWeather(root,directory,artifact.sha256,leased,false);}
        catch(IOException error){android.util.Log.w("QuietTVComponents","静态天气旧资源暂未移除",error);}
    }
    public synchronized void loadCore()throws IOException{
        if(!loadedHash.isEmpty())return;if(!isReady("tailscale"))throw new IOException("需要先下载组网组件");File library=file("tailscale","libquietremote.so");
        try{System.load(library.getAbsolutePath());loadedHash=installed.get("tailscale").sha256;}catch(UnsatisfiedLinkError|SecurityException e){throw new IOException("组网组件无法在此设备加载，请重新下载",e);}
    }
    private byte[] key()throws IOException{return ComponentFiles.read(context.getAssets().open("components/public-key.der"),4096);}
    private byte[] fetchIndex(String id,ComponentTransfer transfer)throws IOException{
        byte[] publicKey=key();long revision=minimumRevision(id);
        ComponentTransfer.Verifier verifier=bytes->ComponentManifest.verify(bytes,publicKey,revision).revision;
        if(!WEATHER_STATIC.equals(id))return transfer.manifest(indexUrl(id),ComponentManifest.MAX_BYTES,verifier);
        try{return transfer.manifest(WEATHER_STATIC_INDEX,ComponentManifest.MAX_BYTES,verifier);}
        catch(InterruptedIOException cancelled){throw cancelled;}
        catch(IOException error){
            // The first immutable Release can seed installations before the moving feed is added.
            if(revision>1002)throw error;
            return transfer.manifest(WEATHER_STATIC_FIRST_RELEASE,ComponentManifest.MAX_BYTES,verifier);
        }
    }
    private HttpsURLConnection connect(URL url,boolean compat)throws IOException{
        HttpsURLConnection request=(HttpsURLConnection)url.openConnection();
        if(compat){
            if(!tlsInitialized){
                tlsInitialized=true;
                try{compatibleTls=UpdateTls.create(context);}
                catch(IOException|RuntimeException error){android.util.Log.w("QuietTVComponents","组件 TLS 兼容初始化失败",error);}
            }
            if(compatibleTls!=null)request.setSSLSocketFactory(compatibleTls);
        }
        return request;
    }
    private ComponentTransfer transfer(String id,State s){
        final boolean[] compat={Build.VERSION.SDK_INT<=25};
        return new ComponentTransfer(url->connect(url,compat[0]),SystemClock::elapsedRealtime,()->{if(s!=null)alive(s);},new ComponentTransfer.Listener(){
            private long last;
            @Override public void source(String stage,String name,int attempt,boolean switching){
                android.util.Log.i("QuietTVComponents","id="+id+" stage="+stage+" source="+name+" attempt="+(attempt+1));
                if(s==null)return;
                s.message=attempt>=DownloadSources.values().length?"正在重试下载源":switching?"正在切换下载源":stage.equals("manifest")?"正在读取组件信息":s.received>0?"正在继续下载":"正在下载";notifyChanged();
            }
            @Override public void progress(long bytes,long total){
                if(s==null)return;if(bytes>s.received)s.message="正在下载";s.received=bytes;s.total=total;long now=SystemClock.elapsedRealtime();
                if(now-last>150){last=now;notifyChanged();}
            }
            @Override public void failed(String stage,String name,IOException error){
                if(error instanceof SSLException)compat[0]=true;
                String detail=error instanceof ComponentTransfer.HttpFailure?error.getMessage():error.getClass().getSimpleName();
                android.util.Log.w("QuietTVComponents","id="+id+" stage="+stage+" source="+name+" failure="+detail);
            }
        });
    }
}
