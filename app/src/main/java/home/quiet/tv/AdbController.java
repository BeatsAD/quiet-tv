package home.quiet.tv;

import android.content.Context;
import android.os.Build;
import androidx.core.util.AtomicFile;
import io.github.muntashirakon.adb.AdbConnection;
import io.github.muntashirakon.adb.AdbStream;
import java.io.*;
import java.net.*;

import java.security.*;
import java.security.cert.X509Certificate;
import java.math.BigInteger;
import java.util.*;
import java.util.concurrent.*;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/** An owner-managed ADB client with serialized connection attempts restricted to this device's addresses. */
final class AdbController implements Closeable {
    /** A complete shell response with a nonzero exit is distinct from transport loss/cancellation. */
    static final class CommandFailure extends IOException {
        final int exit;
        final String output;
        CommandFailure(int exit,String body){super("命令失败（"+exit+"）："+body);this.exit=exit;this.output=body;}
    }
    interface Status { void changed(String value); }
    enum Stage { IDLE, KEYS, PAIRING, PORT, HANDSHAKE, LOCAL, SHELL, USER, CAPABILITIES, CONNECTED }
    enum Failure { NONE, KEYS, PORT, HANDSHAKE, LOCAL, SHELL, USER, CAPABILITIES }
    private static final Object KEY_LOCK=new Object();
    private static KeyStore cachedKeys;
    private volatile Stage stage=Stage.IDLE;
    private volatile Failure failure=Failure.NONE;
    private volatile boolean authorizationRequested,connectionTimedOut;
    private volatile long authorizationDeadline;
    Stage stage(){return stage;}
    Failure failure(){return failure;}
    boolean waitingAuthorization(){return stage==Stage.HANDSHAKE&&authorizationRequested;}
    int authorizationSeconds(){long remaining=authorizationDeadline-android.os.SystemClock.elapsedRealtime();return waitingAuthorization()?(int)Math.max(0,(remaining+999)/1000):0;}
    boolean connectionTimedOut(){return connectionTimedOut;}
    int generation(){return generation.get();}
    private final CopyOnWriteArrayList<Status> listeners=new CopyOnWriteArrayList<>();
    void addStatusListener(Status listener){listeners.addIfAbsent(listener);}
    void removeStatusListener(Status listener){listeners.remove(listener);}
    private void publish(Stage value,String detail){
        if(stage!=value)DiagnosticLog.info("adb.stage",value.name());
        if(value!=Stage.IDLE && diagnosticAttempt!=null)diagnosticAttempt.stage(value.name(),android.os.SystemClock.elapsedRealtime());
        if(value==Stage.CONNECTED)finishDiagnostic(diagnosticGeneration,"SUCCESS","local_shell_user_verified");
        stage=value;status.changed(detail);for(Status listener:listeners)listener.changed(detail);
    }
    private synchronized void publish(Stage value,String detail,int attempt){if(!closed && generation.get()==attempt)publish(value,detail);}
    private synchronized void attach(Closeable value,int attempt) throws IOException {
        if(closed || generation.get()!=attempt){value.close();throw new IOException("连接已取消");}transport=value;
    }
    synchronized int prepare(){
        disconnect();failure=Failure.NONE;identityDiagnostics="";connectionTimedOut=false;authorizationRequested=false;authorizationDeadline=0;
        diagnosticGeneration=generation.get();
        diagnosticAttempt=new DiagnosticOperation("adb.attempt",System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime(),DiagnosticLog::info);
        return diagnosticGeneration;
    }
    private DiagnosticOperation diagnosticAttempt;
    private int diagnosticGeneration;
    private synchronized void finishDiagnostic(int attempt,String result,String reason){
        if(diagnosticAttempt!=null && diagnosticGeneration==attempt)
            diagnosticAttempt.finish(result,reason,System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime());
    }
    private void failedDiagnostic(int attempt,Exception failure){
        finishDiagnostic(attempt,DiagnosticOperation.failureResult(failure),failure.getClass().getSimpleName());
    }
    private volatile String identityDiagnostics="";
    String identityDiagnostics(){return identityDiagnostics;}
    private final Context context;
    private final Status status;
    private volatile AdbConnection connection;
    private volatile Closeable transport;
    private final ScheduledExecutorService timer = createTimer();
    private static ScheduledExecutorService createTimer() {
        ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(1, r -> { Thread t = new Thread(r, "quiet-adb-timer"); t.setDaemon(true); return t; });
        pool.setKeepAliveTime(30L, TimeUnit.SECONDS);
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
    private volatile boolean closed;
    private final java.util.concurrent.atomic.AtomicInteger generation=new java.util.concurrent.atomic.AtomicInteger();
    int user = -1;
    String host = "";
    private volatile int connectedPort;
    int connectedPort(){return connected()?connectedPort:0;}
    ShellCapabilities capabilities=ShellCapabilities.NONE;
    AdbController(Context context, Status status) { this.context=context.getApplicationContext(); this.status=status; }
    boolean connected() { AdbConnection c=connection;return stage==Stage.CONNECTED && c!=null && c.isConnectionEstablished() && user>=0; }
    void validateUser() throws Exception {
        final int request=generation.get(),expectedUser=user;
        if(!connected())throw new IOException("需要连接 ADB");
        int actual=currentUser();
        synchronized(this){
            if(generation.get()!=request)throw new IOException("查询已取消，请重新连接");
            if(actual!=expectedUser || expectedUser!=android.os.Process.myUid()/100000){failure=Failure.USER;disconnect();throw new IOException("当前用户已改变，请重新连接");}
        }
    }
    static int parseShellUser(String output) throws IOException {
        int uid=AdbIdentity.uid(output);
        if(uid<0)throw new IOException("无法核对当前用户");
        return uid/100000;
    }
    static boolean legacySingleUserApi(int sdk,int expectedUser){
        return sdk>=19 && sdk<=23 && expectedUser==0;
    }
    private int currentUser() throws Exception {
        if(Build.VERSION.SDK_INT>=24)return Integer.parseInt(shell("am get-current-user").trim());
        // Lightweight user check without full dumpsys activity output.
        String output;boolean usedFallback=false;
        try{output=shell("id -u");}catch(CommandFailure unsupported){output=shell("id");usedFallback=true;}
        if(!usedFallback && AdbIdentity.uid(output)<0)output=shell("id");
        return parseShellUser(output);
    }
    private boolean legacySingleUser(int expectedUser) throws Exception {
        if(!legacySingleUserApi(Build.VERSION.SDK_INT,expectedUser))return false;
        try{return ShellCapabilities.onlySystemUser(shell("pm list users"));}
        catch(SocketTimeoutException e){throw e;}
        catch(IOException unavailable){return false;}
    }
    String formatPackageCommand(String command,int expectedUser,String target) throws Exception {
        ShellCapabilities current=capabilities;
        if(command.isEmpty())throw new IOException("系统不支持此应用操作");
        if(!current.hasUserOption(command) && (expectedUser!=user || !legacySingleUser(expectedUser)))
            throw new IOException("无法确认系统只有一个用户，未执行无用户参数的应用操作");
        return current.formatUserCommand(command,expectedUser,target);
    }
    static int parseForegroundUser(String output) throws IOException {
        java.util.regex.Matcher match=java.util.regex.Pattern.compile("mResumedActivity:[ \\t]*ActivityRecord\\{[^\\r\\n}]*\\bu([0-9]+)\\b").matcher(output);
        int found=-1;
        while(match.find()){int value=Integer.parseInt(match.group(1));if(found>=0 && found!=value)throw new IOException("前台用户状态不唯一");found=value;}
        if(found<0)throw new IOException("无法核对前台用户，请返回 Quiet TV 后重试");return found;
    }
    static boolean localAddress(InetAddress address){
        if(address==null)return false;if(address.isLoopbackAddress())return true;
        try{for(NetworkInterface nic:Collections.list(NetworkInterface.getNetworkInterfaces()))if(nic.isUp())for(InetAddress local:Collections.list(nic.getInetAddresses()))if(local.equals(address))return true;}catch(SocketException ignored){}return false;
    }
    void connect(int port) throws Exception {connect(port,prepare());}
    void connect(int port,int attempt) throws Exception {
        connect(port,attempt,true);
    }
    void connect(int port,int attempt,boolean requestAuthorization) throws Exception {
        try{connectAttempt(port,attempt,requestAuthorization);}catch(Exception failure){synchronized(this){if(diagnosticGeneration==attempt)connectionTimedOut="TIMEOUT".equals(DiagnosticOperation.failureResult(failure));}failedDiagnostic(attempt,failure);throw failure;}
    }
    private void connectAttempt(int port,int attempt,boolean requestAuthorization) throws Exception {
        if(port<1 || port>65535)throw new IOException("端口必须在 1～65535 之间");
        if(closed || generation.get()!=attempt)throw new IOException("连接已取消");
        List<String> hosts=new ArrayList<>();hosts.add("127.0.0.1");
        for(NetworkInterface nic:Collections.list(NetworkInterface.getNetworkInterfaces()))
            if(nic.isUp() && !nic.isLoopback())for(InetAddress address:Collections.list(nic.getInetAddresses()))
                if(address instanceof Inet4Address)hosts.add(address.getHostAddress());
        Exception failure=null;
        String stage="连接端口";
        publish(Stage.KEYS,"正在读取本机连接密钥",attempt);
        KeyStore keys;
        try{keys=loadKeys();}catch(Exception e){this.failure=Failure.KEYS;throw new IOException("读取本机连接密钥失败",e);}
        for(String candidate:hosts){
            if(closed || generation.get()!=attempt)throw new IOException("连接已取消");
            publish(Stage.PORT,"连接中  "+candidate+":"+port,attempt);
            // One actual daemon connection, with a bounded connect and cancellation support.
            Socket socket=new Socket();attach(socket::close,attempt);
            if(closed || generation.get()!=attempt)throw new IOException("连接已取消");
            try{socket.connect(new InetSocketAddress(candidate,port),2000);}
            catch(IOException e){socket.close();transport=null;if(closed || generation.get()!=attempt)throw new IOException("连接已取消",e);failure=e;continue;}
            stage="ADB 握手／授权";
            try{
                PairingTransport relay=new PairingTransport(socket);attach(relay,attempt);
                if(closed || generation.get()!=attempt)throw new IOException("连接已取消");
                AdbConnection c=new AdbConnection.Builder("127.0.0.1",relay.port()).setApi(Build.VERSION.SDK_INT)
                        .setDeviceName("QuietTV").setPrivateKey(privateKey(keys))
                        .setCertificate(keys.getCertificate("adb")).build();
                synchronized(this){if(closed || generation.get()!=attempt){c.close();throw new IOException("连接已取消");}connection=c;}
                if(closed || generation.get()!=attempt)throw new IOException("连接已取消");
                synchronized(this){
                    if(closed || generation.get()!=attempt)throw new IOException("连接已取消");
                    authorizationRequested=requestAuthorization;authorizationDeadline=android.os.SystemClock.elapsedRealtime()+60000;
                    publish(Stage.HANDSHAKE,requestAuthorization?"等待电视系统调试授权（最多 60 秒）":"正在核对已有 ADB 授权",attempt);
                }
                try{handshake(c,relay,timer,requestAuthorization);}
                catch(io.github.muntashirakon.adb.AdbAuthenticationFailedException unauthorized){throw new IOException("Quiet TV 尚未获得本机 ADB 授权，请主动连接并在电视系统窗口允许",unauthorized);}
                synchronized(this){if(generation.get()==attempt)authorizationDeadline=0;}
                stage="本机身份核对";publish(Stage.LOCAL,"正在核对本机身份",attempt);
                verifyLocalDevice();
                stage="ADB 身份核对";publish(Stage.SHELL,"正在核对 ADB shell 身份",attempt);
                String output;
                try{output=shell("id -u");}catch(CommandFailure unsupported){output=shell("id");}
                int uid=AdbIdentity.uid(output);String identity="",secure="",debuggable="";
                if(uid<0 || uid==0){
                    identity=shell("id");if(uid<0)uid=AdbIdentity.uid(identity);
                    if(uid==0){secure=shell("getprop ro.secure");debuggable=shell("getprop ro.debuggable");}
                }
                boolean accepted=AdbIdentity.accepted(uid,Build.BRAND,Build.MANUFACTURER,Build.MODEL,Build.FINGERPRINT,
                        Build.VERSION.SDK_INT,identity,secure,debuggable);
                boolean jmFactory=false;
                if(!accepted && uid==0 && Build.VERSION.SDK_INT==33 && "t950s_be311".equals(Build.MODEL)){
                    boolean systemRouter=false;
                    try{android.content.pm.ApplicationInfo router=context.getPackageManager().getApplicationInfo("com.jm.jmlauncher",0);
                        systemRouter=router.enabled && (router.flags&android.content.pm.ApplicationInfo.FLAG_SYSTEM)!=0;
                    }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
                    jmFactory=AdbIdentity.jmFactory(uid,Build.VERSION.SDK_INT,Build.MODEL,shell("getprop ro.board.platform"),shell("getprop ro.jm.model.name"),systemRouter);
                    accepted=jmFactory;
                }
                String identityProfile=jmFactory?"jm_factory":accepted && uid==0
                        ?identity.matches("(?s).*\\bcontext=u:r:hsc:s0\\s*$")?"hisense_hsc":"hisense_hshell":"shell";
                DiagnosticLog.info("adb.identity","attempt="+diagnosticId(attempt)+" generation="+attempt+" uid="+uid
                        +" profile="+identityProfile+" accepted="+accepted);
                if(!accepted){
                    identityContext(attempt);
                    throw new IOException("ADB 身份不受支持；仅接受普通 shell 或已匹配的工厂接口");
                }
                stage="前台用户核对";publish(Stage.USER,"正在核对当前用户",attempt);
                user=currentUser();
                if(user!=android.os.Process.myUid()/100000)throw new IOException("前台用户已切换，请重新打开「应用与图标」");
                stage="管理能力核对";publish(Stage.CAPABILITIES,"正在核对管理能力",attempt);
                String pmHelp="",cmdHelp="",roleHelp="";
                try{pmHelp=shell("pm help 2>&1 || true");}catch(SocketTimeoutException e){throw e;}catch(IOException ignored){}
                try{cmdHelp=shell("cmd package help 2>&1 || true");}catch(SocketTimeoutException e){throw e;}catch(IOException ignored){}
                if(Build.VERSION.SDK_INT>=29)try{roleHelp=shell("cmd role help 2>&1 || true");}catch(SocketTimeoutException e){throw e;}catch(IOException ignored){}
                capabilities=new ShellCapabilities(pmHelp,cmdHelp,roleHelp,legacySingleUser(user));
                DiagnosticLog.info("adb.capabilities","attempt="+diagnosticId(attempt)+" generation="+attempt
                        +" enable="+capabilities.enable+" disable="+capabilities.disable
                        +" uninstall="+capabilities.uninstall+" defaultState="+capabilities.defaultState
                        +" restore="+!capabilities.restore.isEmpty()+" sdk="+Build.VERSION.SDK_INT+" user="+user);
                host=candidate;connectedPort=port;
                if(closed || generation.get()!=attempt)throw new IOException("连接已取消");
                if(!c.isConnectionEstablished())throw new IOException("ADB 连接已断开，请重新连接");
                publish(Stage.CONNECTED,"已连接  本机  用户 "+user,attempt);
                return;
            }catch(Exception e){boolean cancelled=closed || generation.get()!=attempt;failure=e;if(!cancelled){failedDiagnostic(attempt,e);this.failure=failureFor(this.stage);disconnect();}if(cancelled)throw new IOException("连接已取消",e);break;}
        }
        if(this.failure==Failure.NONE)this.failure=Failure.PORT;
        DiagnosticLog.error("adb.connection_failed."+this.failure.name(),failure);
        throw new IOException("连接失败（"+stage+"）："+(failure==null?"本机未开放 TCP ADB":(failure.getMessage()==null?failure.getClass().getSimpleName():failure.getMessage())),failure);
    }

    // libadb's internal wait uses wall time; also bound socket I/O independently of TV clock changes.
    static void handshake(AdbConnection c,Closeable relay,ScheduledExecutorService timer) throws Exception {handshake(c,relay,timer,true);}
    static void handshake(AdbConnection c,Closeable relay,ScheduledExecutorService timer,boolean requestAuthorization) throws Exception {
        try(AdbTimeout timeout=new AdbTimeout(timer,relay,60000)){
            boolean ready;
            try{ready=c.connect(60,TimeUnit.SECONDS,!requestAuthorization);}
            catch(Exception e){timeout.close();if(timeout.expired())throw handshakeTimeout();throw e;}
            timeout.close();
            if(!ready || timeout.expired())throw handshakeTimeout();
        }
    }
    private static SocketTimeoutException handshakeTimeout(){
        DiagnosticLog.info("adb.timeout","stage=HANDSHAKE limit_ms=60000");
        return new SocketTimeoutException("ADB 握手／授权超时（60 秒），已关闭本次连接；请检查网络调试与授权后重试");
    }

    // Only after local-device verification, on the existing transport; never grant or change anything.
    private void identityContext(int attempt){
        for(String command:new String[]{"id","getprop ro.secure","getprop ro.debuggable","getprop service.adb.root"}){
            AdbConnection current=connection;
            if(closed || generation.get()!=attempt || current==null || !current.isConnectionEstablished())return;
            try{shell(command);}catch(Exception ignored){} // Each unavailable query is recorded by shell().
        }
    }
    // Never log arbitrary shell commands, app data, boot IDs, local challenges or pairing values.
    static String identityResult(String command,String status,Integer exit,String output){
        if(!Arrays.asList("id -u","id","getprop ro.secure","getprop ro.debuggable","getprop service.adb.root").contains(command))return "";
        String escaped=output.replace("\\","\\\\").replace("\r","\\r").replace("\n","\\n").replace("\t","\\t");
        String cleaned=DiagnosticJournal.clean(escaped);boolean truncated=escaped.length()>1000 || cleaned.length()>400;
        if(cleaned.length()>400)cleaned=cleaned.substring(0,400);
        return "command="+command+" status="+status+" exit="+(exit==null?"unknown":exit)+" output=["+cleaned+"]"+(truncated?" truncated=true":"");
    }
    private synchronized void recordIdentityResult(int attempt,String command,String status,Integer exit,String output){
        String detail=identityResult(command,status,exit,output);if(detail.isEmpty() || generation.get()!=attempt)return;
        String entry="attempt="+(diagnosticAttempt==null?Integer.toString(attempt):diagnosticAttempt.id)+" generation="+attempt+" time_ms="+System.currentTimeMillis()+" "+detail;
        identityDiagnostics+=entry+"\n";
        DiagnosticLog.info("adb.shell.result",entry);
    }
    private synchronized String diagnosticId(int attempt){return diagnosticAttempt!=null && diagnosticGeneration==attempt?diagnosticAttempt.id:Integer.toString(attempt);}

    private void verifyLocalDevice() throws Exception {
        String localBoot;
        try(BufferedReader input=new BufferedReader(new InputStreamReader(new FileInputStream("/proc/sys/kernel/random/boot_id"),Charsets.UTF_8))){String value=input.readLine();localBoot=value==null?"":value.trim();}
        catch(IOException unavailable){
            // Older SELinux policies hide boot_id from apps. A fresh local-file challenge still
            // rejects accidentally forwarded connections to another device; no model-name fallback.
            File directory=context.getExternalFilesDir(null);
            if(directory==null)throw new IOException("无法读取本机标识，且本机校验目录不可用");
            File marker=File.createTempFile("quiet-adb-probe-",".txt",directory);
            try{
                String challenge=UUID.randomUUID().toString()+UUID.randomUUID().toString();
                try(FileOutputStream out=new FileOutputStream(marker)){out.write(challenge.getBytes(Charsets.UTF_8));out.getFD().sync();}
                String path="'"+marker.getAbsolutePath().replace("'","'\\''")+"'";
                if(!challenge.equals(shell("cat "+path).trim()))throw new IOException("连接目标不是当前电视，已停止");
            }finally{
                // Exactly the one ephemeral marker created by this attempt; never scan or bulk-clean.
                if(!marker.delete())android.util.Log.w("QuietTVAdb","Temporary local identity marker retained");
            }
            return;
        }
        String remoteBoot=shell("cat /proc/sys/kernel/random/boot_id").trim();
        if(localBoot.isEmpty() || !localBoot.equals(remoteBoot))throw new IOException("连接目标不是当前电视，已停止");
    }

    String shell(String command) throws Exception {
        return shell(command,0);
    }
    String runtimeMemoryShell() throws Exception {
        if(!connected())throw new IOException("需要连接 ADB");
        return shell("ps -A -n -o PID,UID && dumpsys -t 15 meminfo --local",512*1024);
    }
    // Raw dumps stay in memory. identityResult already refuses these commands' output.
    String diagnosticShell(String command) throws Exception {
        if(!Arrays.asList("dumpsys activity activities","dumpsys window windows","dumpsys activity top").contains(command))throw new IllegalArgumentException("Unsupported diagnostic query");
        return shell(command,512*1024);
    }
    String inputDiagnosticShell(String command) throws Exception {
        if(!Arrays.asList("dumpsys activity activities","dumpsys window windows","dumpsys activity top",
                "dumpsys tv_input","dumpsys hdmi_control","dumpsys -l","am help","logcat --help",
                "logcat -d -t 200 -v threadtime ActivityManager:I ActivityTaskManager:I TvInputManagerService:I HdmiControlService:I *:S").contains(command))
            throw new IllegalArgumentException("Unsupported input diagnostic query");
        String output=shell(command,512*1024);
        if(output.contains("Permission Denial")||output.contains("Permission denied"))throw new SecurityException("Input query restricted");
        if(output.contains("Can't find service")||output.startsWith("Unknown command"))throw new InputAdb.UnsupportedQuery("Input query unsupported");
        return output;
    }
    String bluetoothDiagnosticShell(String command) throws Exception {
        if(!bluetoothDiagnosticQuery(command,"")&&!bluetoothDiagnosticQuery(command,DeviceMaintenanceReceiver.original(context)))
            throw new IllegalArgumentException("Unsupported Bluetooth diagnostic query");
        String output=shell(command,512*1024,3000);
        String unavailable=BluetoothDiagnosticEvidence.queryFailure(output);
        if("permission".equals(unavailable))throw new SecurityException("Bluetooth query restricted");
        if(!unavailable.isEmpty())throw new IOException("Bluetooth query unsupported");
        return output;
    }
    static boolean bluetoothDiagnosticQuery(String command,String original){
        if(Arrays.asList("logcat --help","dumpsys bluetooth_manager","dumpsys bluetooth","dumpsys input","dumpsys accessibility",
                "dumpsys activity services com.android.bluetooth",BluetoothSystemCapture.LOGCAT,BluetoothSystemCapture.LOGCAT_CRASH,BluetoothSystemCapture.LOGCAT_DEFAULT).contains(command))return true;
        String stock=original.contains("/")?original.substring(0,original.indexOf('/')):"";
        return stock.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")&&(("dumpsys activity services "+stock).equals(command)||("dumpsys package "+stock).equals(command));
    }
    private String shell(String command,int maximumBytes) throws Exception {
        return shell(command,maximumBytes,20000);
    }
    private static final class ExposedBuffer extends ByteArrayOutputStream {
        byte[] raw(){return buf;}
    }
    static int findMarker(byte[] data,int length,byte[] marker,int from){
        int start=Math.max(0,from);
        int limit=length-marker.length;
        for(int i=start;i<=limit;i++){
            boolean match=true;
            for(int j=0;j<marker.length;j++){if(data[i+j]!=marker[j]){match=false;break;}}
            if(match){
                for(int k=i+marker.length;k<length;k++)if(data[k]=='\n')return i;
            }
        }
        return -1;
    }
    private String shell(String command,int maximumBytes,int timeoutMs) throws Exception {
        int request=generation.get();AdbConnection c=connection;if(c==null)throw new IOException("需要连接 ADB");
        // A timeout closes the transport. Mutating commands are never automatically retried.
        Closeable active=transport;if(active==null)throw new IOException("ADB 连接已断开，请重新连接");
        AdbTimeout timeout=new AdbTimeout(timer,active,timeoutMs);
        String marker="__QUIET_EXIT_"+UUID.randomUUID().toString().replace("-","")+"=";
        byte[] markerBytes=marker.getBytes(Charsets.UTF_8);
        // Android 5 toolbox does not provide printf; echo is a shell builtin there.
        String wrapped="( "+command+" ); quiet_result=$?; echo; echo \""+marker+"$quiet_result\"";
        ExposedBuffer output=new ExposedBuffer();boolean recorded=false;
        try(AdbStream stream=c.open("shell:"+wrapped);InputStream input=stream.openInputStream()){
            byte[] buffer=new byte[8192];int size;
            while(true){
                try{size=input.read(buffer);}catch(IOException e){if(findMarker(output.raw(),output.size(),markerBytes,0)<0)throw e;break;}
                if(size<0)break;
                if(maximumBytes>0 && output.size()+size>maximumBytes)throw new IOException("Diagnostic output exceeds limit");
                int prevSize=output.size();
                output.write(buffer,0,size);
                if(findMarker(output.raw(),output.size(),markerBytes,prevSize-markerBytes.length-16)>=0)break;
            }
            timeout.close();
            if(timeout.expired())throw new SocketTimeoutException("ADB 命令响应超时（"+(timeoutMs/1000)+" 秒），已关闭本次连接，请重新连接");
            String value=output.toString("UTF-8");int position=value.lastIndexOf(marker);
            if(position<0){recordIdentityResult(request,command,"incomplete",null,value);recorded=true;throw new IOException("ADB 结果不完整，请重新连接并查询状态");}
            if(generation.get()!=request)throw new IOException("查询已取消，请重新连接");
            int exit=Integer.parseInt(value.substring(position+marker.length()).trim());
            String body=value.substring(0,position).trim();
            recordIdentityResult(request,command,"complete",exit,body);recorded=true;
            if(exit!=0)throw new CommandFailure(exit,body);
            return body;
        }catch(Exception e){
            timeout.close();
            if(timeout.expired()){
                finishDiagnostic(request,"TIMEOUT","shell_deadline");
                DiagnosticLog.info("adb.timeout","stage="+stage+" limit_ms="+timeoutMs);
                e=new SocketTimeoutException("ADB 命令响应超时（"+(timeoutMs/1000)+" 秒），已关闭本次连接，请重新连接");
            }
            if(!recorded)recordIdentityResult(request,command,"failed_"+e.getClass().getSimpleName(),null,output.toString("UTF-8"));
            throw e;
        }finally{timeout.close();}
    }

    static PrivateKey privateKey(KeyStore keys) throws Exception {
        // libadb destroys its private-key instance on close. Keep cached credentials
        // intact and give each connection/pairing an independent RSA key object.
        return KeyFactory.getInstance("RSA").generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(keys.getKey("adb",new char[0]).getEncoded()));
    }
    private KeyStore loadKeys() throws Exception {
        synchronized(KEY_LOCK){if(cachedKeys!=null)return cachedKeys;
            KeyStore loaded=readKeys();cachedKeys=loaded;return loaded;
        }
    }
    private KeyStore readKeys() throws Exception {
        AtomicFile file=new AtomicFile(new File(context.getFilesDir(),"local-adb.p12"));
        KeyStore store=KeyStore.getInstance("PKCS12");
        if(file.getBaseFile().exists()){
            try(InputStream input=file.openRead()){store.load(input,new char[0]);}
        }else{
            store.load(null,new char[0]);
            KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");generator.initialize(2048);
            KeyPair pair=generator.generateKeyPair();long now=System.currentTimeMillis();
            X500Name name=new X500Name("CN=QuietTV");
            X509Certificate certificate=new JcaX509CertificateConverter().getCertificate(
                new JcaX509v3CertificateBuilder(name,new BigInteger(64,new SecureRandom()),new Date(now-60000),
                    new Date(now+10L*365*86400000),name,pair.getPublic())
                    .build(new JcaContentSignerBuilder("SHA256withRSA").build(pair.getPrivate())));
            store.setKeyEntry("adb",pair.getPrivate(),new char[0],new java.security.cert.Certificate[]{certificate});
            FileOutputStream output=file.startWrite();
            try{store.store(output,new char[0]);file.finishWrite(output);}catch(Exception e){file.failWrite(output);throw e;}
        }
        return store;
    }
    private static Failure failureFor(Stage stage){
        switch(stage){case KEYS:return Failure.KEYS;case HANDSHAKE:return Failure.HANDSHAKE;case LOCAL:return Failure.LOCAL;case SHELL:return Failure.SHELL;case USER:return Failure.USER;case CAPABILITIES:return Failure.CAPABILITIES;default:return Failure.PORT;}
    }
    synchronized void disconnect(){finishDiagnostic(diagnosticGeneration,"CANCELLED","disconnect");generation.incrementAndGet();user=-1;capabilities=ShellCapabilities.NONE;Closeable active=transport;transport=null;if(active!=null)try{active.close();}catch(IOException ignored){}AdbConnection c=connection;connection=null;if(c!=null)try{c.close();}catch(IOException ignored){}publish(Stage.IDLE,"未连接");}
    @Override public void close(){closed=true;disconnect();timer.shutdownNow();}
}
