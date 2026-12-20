package home.quiet.tv;

import fi.iki.elonen.NanoHTTPD;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import org.json.*;

/** A fixed entry with durable browser pairing and separately bounded active connections. */
final class PhoneSettingsServer extends NanoHTTPD {
    static final long IDLE_MS=10L*60*1000;
    private static final java.util.regex.Pattern PUBLIC_ASSET=java.util.regex.Pattern.compile("assets/[A-Za-z0-9_-]+\\.(png|webp|svg|wav)");
    private static final java.util.regex.Pattern UUID_ID=java.util.regex.Pattern.compile("[a-f0-9-]{36}");
    private static final java.util.regex.Pattern REQUEST_ID=java.util.regex.Pattern.compile("[A-Za-z0-9_-]{8,80}");
    private static final java.util.regex.Pattern PAIR_CODE=java.util.regex.Pattern.compile("[0-9]{8}");
    private static final java.util.regex.Pattern RESOURCE_VERSION=java.util.regex.Pattern.compile("[A-Za-z0-9._-]{1,120}");
    private static final long DOWNLOAD_AUTH_CHECK_NS=250_000_000L;
    private static final class CachedAsset {
        final byte[] bytes,gzipBytes;final String etag,gzipEtag;
        CachedAsset(byte[] bytes,String etag,byte[] gzipBytes,String gzipEtag){this.bytes=bytes;this.etag=etag;this.gzipBytes=gzipBytes;this.gzipEtag=gzipEtag;}
    }
    private final java.util.concurrent.ConcurrentHashMap<String,CachedAsset> assetCache=new java.util.concurrent.ConcurrentHashMap<>();
    private static final int PAIRING_ATTEMPT_LIMIT=5;
    private static final long PAIRING_RETRY_MS=30_000;
    interface Assets {InputStream open(String name)throws IOException;}
    interface Active {boolean valid();default String childManagement(){return "";}}
    interface BackendFactory {Backend create();}
    static final class Download{final InputStream input;final long bytes;final String name,mime;Download(InputStream input,long bytes,String name,String mime){this.input=input;this.bytes=bytes;this.name=name;this.mime=mime;}}
    interface Backend {
        JSONObject snapshot()throws IOException;
        JSONObject change(String field,Object value,String revision,Active active)throws IOException;
        byte[] thumbnail(String id)throws IOException;
        PhoneSettingsState protocol();
        PhoneSettingsConfiguration configuration();
        default byte[] resource(String route)throws IOException{return configuration().resource(route);}
        default Download download(String route)throws IOException{return configuration().download(route);}
        void connectionEnded();
        byte[] holidayDesktop(HolidayScene.Placement placement)throws IOException;
        byte[] previewImage(String id)throws IOException;
    }
    static final class Conflict extends IOException {Conflict(){super("电视设置已变化，请重新读取后再保存");}}
    static final class BadInput extends IOException {BadInput(){super("Invalid request");}}
    static final class Ended extends IOException {Ended(){super("连接已结束，请重新打开收藏的网址");}}
    static final class Rejected extends IOException {Rejected(String message){super(message);}}
    private final String diagnosticSession=UUID.randomUUID().toString();
    private void diagnosticState(){DiagnosticLog.info("phone.session.state","session="+diagnosticSession+" state="+(Arrays.asList("waiting","connected","qr-expired","expired","ended","network-changed").contains(state)?state:"other"));}
    private final String host;private final PhonePairing pairing;private final Assets assets;private final BackendFactory backends;private final Runnable changed;
    private final java.util.concurrent.atomic.AtomicBoolean transferring=new java.util.concurrent.atomic.AtomicBoolean();
    private void endTransfer(){
        home.quiet.components.ComponentRepository.endForegroundTransfer();
        transferring.set(false);
    }
    private final Set<ClientHandler> clients=new HashSet<>();
    private static final class BrowserConnection {
        final Backend backend;long touched=System.nanoTime();BrowserConnection(Backend backend){this.backend=backend;}
    }
    private final Map<String,BrowserConnection> connections=new HashMap<>();
    private final Set<String> adbTokens=new HashSet<>();
    private static final String PHONE_CSP="default-src 'none'; script-src 'self'; style-src 'self'; font-src data:; connect-src 'self'; img-src 'self' blob:; media-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'";
    private String pairingCode="",state="waiting";
    private long codeCreated;
    private final LocalHttpSupport.AttemptLimiter pairingLimiter=new LocalHttpSupport.AttemptLimiter(PAIRING_ATTEMPT_LIMIT,PAIRING_RETRY_MS*1_000_000L);
    private volatile boolean closed;
    PhoneSettingsServer(String host,int port,PhonePairing pairing,Assets assets,BackendFactory backends,Runnable changed,Runnable onBroken){
        super(null,port);this.host=host;this.pairing=pairing;this.assets=assets;this.backends=backends;this.changed=changed;
        setServerSocketFactory(LocalServerSocketFactory.plain("phone_settings",onBroken));
        diagnosticState();
        final java.util.concurrent.ThreadPoolExecutor httpPool=new java.util.concurrent.ThreadPoolExecutor(2,12,30L,java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.SynchronousQueue<>(),r->{Thread t=new Thread(r,"phone-settings-http");t.setDaemon(true);return t;});
        httpPool.allowCoreThreadTimeOut(true);
        setAsyncRunner(new AsyncRunner(){
            public void exec(ClientHandler handler){
                synchronized(clients){if(closed||clients.size()>=12){handler.close();return;}clients.add(handler);}
                try{httpPool.execute(handler);}
                catch(java.util.concurrent.RejectedExecutionException full){synchronized(clients){clients.remove(handler);}handler.close();}
            }
            public void closed(ClientHandler handler){synchronized(clients){clients.remove(handler);}}
            public void closeAll(){synchronized(clients){for(ClientHandler handler:new ArrayList<>(clients))handler.close();clients.clear();}httpPool.shutdownNow();}
        });
    }
    void listen()throws IOException {start(15000,true);}
    String address(){return origin()+"/";}
    synchronized String qrAddress(){
        if(closed)return "";
        return pairing.paired()?address():address()+"#pair="+pairingCode();
    }
    String host(){return host;}
    boolean isClosed(){return closed||(wasStarted()&&!isAlive());}
    synchronized String openAdbSession(){
        if(closed)throw new IllegalStateException("手机设置服务已关闭");
        expire();
        String token=LocalHttpSupport.randomHexToken(32);
        adbTokens.add(token);
        connect(token);
        return token;
    }
    private String origin(){return "http://"+host+":"+getListeningPort();}
    synchronized String pairingCode(){
        if(closed)return "";
        if(pairingCode.isEmpty()){
            pairingCode=PhonePairing.code();
            codeCreated=System.nanoTime();
        }
        return pairingCode;
    }
    synchronized String state(){
        expire();
        if(codeExpired()){pairingCode="";changed.run();}
        return state;
    }
    private boolean codeExpired(){return !pairingCode.isEmpty()&&(System.nanoTime()-codeCreated)/1000000>=IDLE_MS;}
    synchronized void reopen(){end("waiting");}
    synchronized void revokePairing()throws IOException {pairing.revoke();reopen();}
    private void expire(){
        long now=System.nanoTime();boolean expired=false;
        for(Iterator<Map.Entry<String,BrowserConnection>> entries=connections.entrySet().iterator();entries.hasNext();){
            Map.Entry<String,BrowserConnection> entry=entries.next();
            if((now-entry.getValue().touched)/1000000>IDLE_MS){entries.remove();adbTokens.remove(entry.getKey());entry.getValue().backend.connectionEnded();expired=true;}
        }
        if(expired){if(connections.isEmpty())state="expired";diagnosticState();changed.run();}
    }
    synchronized void end(){end("ended");}
    synchronized void end(String reason){for(BrowserConnection value:connections.values())value.backend.connectionEnded();connections.clear();adbTokens.clear();pairingCode="";state=reason;diagnosticState();changed.run();}
    @Override public void stop(){synchronized(this){closed=true;if(!connections.isEmpty()||"waiting".equals(state))end();}super.stop();}
    private synchronized boolean authorized(String browser,BrowserConnection expected){expire();return !closed&&expected!=null&&connections.get(browser)==expected&&(pairing.accepts(browser)||adbTokens.contains(browser));}
    private String browser(IHTTPSession session){String cookie=session.getHeaders().get("cookie");if(cookie!=null)for(String item:cookie.split(";")){String value=item.trim();if(value.startsWith("quiet_phone="))return value.substring(12);}return "";}
    @Override protected boolean useGzipWhenAccepted(Response response){return false;}
    @Override public Response serve(IHTTPSession session){
        if(closed)return error(Response.Status.GONE,"连接已结束，请重新扫码");
        String requestOrigin=session.getHeaders().get("origin");
        if(!LocalServerSocketFactory.allowedRequest(host,getListeningPort(),session.getHeaders().get("host"),requestOrigin))return error(Response.Status.FORBIDDEN,"请求来源无效");
        String uri=session.getUri(),browser=browser(session);
        if(session.getMethod()==Method.GET&&uri.startsWith("/pair/"))return landing();
        if(session.getMethod()==Method.POST&&uri.equals("/pair"))return pair(session,browser);
        String route=uri.equals("/")?"":uri.substring(1);
        boolean publicAsset=PUBLIC_ASSET.matcher(route).matches();
        if((session.getMethod()==Method.GET||session.getMethod()==Method.HEAD)&&(route.isEmpty()||route.equals("app.js")||route.equals("styles.css")||route.equals("tmdb.svg")||publicAsset)){
            boolean trusted=session.getMethod()==Method.GET&&route.isEmpty()&&pairing.accepts(browser);
            if(trusted)synchronized(this){expire();if(pairing.accepts(browser))connect(browser);else trusted=false;}
            try{
                Response response;
                if(route.isEmpty()){
                    response=secure(settingsPage());
                }else{
                    String file=HolidayTheme.phoneAsset(route);
                    CachedAsset cached=cachedAsset(file);
                    String mime=file.endsWith(".js")?"application/javascript; charset=utf-8":file.endsWith(".png")?"image/png":file.endsWith(".webp")?"image/webp":file.endsWith(".svg")?"image/svg+xml":file.endsWith(".wav")?"audio/wav":"text/css; charset=utf-8";
                    boolean useGzip=cached.gzipBytes!=null&&LocalHttpSupport.acceptsGzip(session);
                    String etag=useGzip?cached.gzipEtag:cached.etag;
                    String ifNoneMatch=session.getHeaders().get("if-none-match");
                    if(ifNoneMatch!=null&&ifNoneMatch.equals(etag)){
                        response=secureCacheable(newFixedLengthResponse(Response.Status.NOT_MODIFIED,mime,""),etag);
                    }else if(useGzip){
                        response=secureCacheable(newFixedLengthResponse(Response.Status.OK,mime,new ByteArrayInputStream(cached.gzipBytes),cached.gzipBytes.length),etag);
                        response.setGzipEncoding(false);
                        response.addHeader("Content-Encoding","gzip");
                    }else{
                        response=secureCacheable(newFixedLengthResponse(Response.Status.OK,mime,new ByteArrayInputStream(cached.bytes),cached.bytes.length),etag);
                    }
                    if(cached.gzipBytes!=null)response.addHeader("Vary","Accept-Encoding");
                }
                if(trusted)cookie(response,browser);
                return response;
            }catch(IOException failure){return error(Response.Status.INTERNAL_ERROR,"设置页面暂不可用");}
        }
        if(session.getMethod()==Method.GET&&route.equals("status")){
            synchronized(this){
                expire();
                if(!pairing.accepts(browser))return json(Response.Status.OK,object("state","pairing"));
                connect(browser);return connected(browser);
            }
        }
        final BrowserConnection expected; synchronized(this){expected=connections.get(browser);}
        if(!authorized(browser,expected))return error(Response.Status.GONE,"连接已结束，请重新打开收藏的网址；若已解除配对，请重新扫码");
        final Backend backend=expected.backend;
        final PhoneSettingsConfiguration configuration=backend.configuration();
        String managementToken=session.getHeaders().get("x-quiet-child-management");
        Active active=new Active(){
            public boolean valid(){return authorized(browser,expected);}
            public String childManagement(){return managementToken==null?"":managementToken;}
        };
        try{
            if(session.getMethod()==Method.GET&&route.equals("api/holiday/desktop")){
                HolidayScene.Placement placement=new HolidayScene.Placement();
                byte[] image;
                try{image=backend.holidayDesktop(placement);}
                catch(IOException unavailable){return error(Response.Status.SERVICE_UNAVAILABLE,"请让电视回到 Quiet TV 首屏后重试");}
                if(!authorized(browser,expected))throw new Ended();
                Response response=newFixedLengthResponse(Response.Status.OK,"image/jpeg",new ByteArrayInputStream(image),image.length);
                // Keep the old particle mask disabled for open pages. Text offset is in design pixels.
                response.addHeader("X-Quiet-Greeting",placement.x+","+placement.y+","+placement.scale+",0,"+placement.textOffset);
                return secure(response);
            }
            if(session.getMethod()==Method.GET&&route.startsWith("api/preview-image/")){
                String id=java.net.URLDecoder.decode(route.substring("api/preview-image/".length()),"UTF-8");
                byte[] image=backend.previewImage(id);
                if(!authorized(browser,expected))throw new Ended();
                String mime=id.startsWith("saver-library/hd/")?"image/webp":"image/jpeg";
                return secure(newFixedLengthResponse(Response.Status.OK,mime,new ByteArrayInputStream(image),image.length));
            }
            boolean filePreview=route.startsWith("api/preview-file/");
            if((session.getMethod()==Method.GET||session.getMethod()==Method.HEAD)&&(filePreview||route.startsWith("api/preview-video/"))){
                Download file=filePreview?configuration.previewFile(route.substring("api/preview-file/".length()))
                    :configuration.previewVideo(route.substring("api/preview-video/".length()));
                return secure(PhoneSettingsVideo.response(file,session.getHeaders().get("range"),session.getMethod()==Method.HEAD,()->authorized(browser,expected)));
            }
            if(session.getMethod()==Method.GET&&route.startsWith("api/downloads/")){
                if(!transferring.compareAndSet(false,true))throw new Rejected("已有文件正在传输，请稍后再试");
                home.quiet.components.ComponentRepository.beginForegroundTransfer();
                try{
                    Download file=backend.download(route.substring(14));
                    if(!authorized(browser,expected)){file.input.close();throw new Ended();}
                    InputStream checked=new FilterInputStream(file.input){
                        private volatile boolean closed;
                        private long lastAuthCheck;
                        // Only the credential lookup is throttled. Never reuse a revoked or replaced session.
                        private void checkConnection()throws Ended{
                            synchronized(PhoneSettingsServer.this){
                                if(closed||PhoneSettingsServer.this.closed||connections.get(browser)!=expected)throw new Ended();
                            }
                        }
                        private void valid()throws IOException{
                            checkConnection();
                            long now=System.nanoTime();
                            if(lastAuthCheck!=0&&now-lastAuthCheck<DOWNLOAD_AUTH_CHECK_NS)return;
                            if(!authorized(browser,expected))throw new Ended();
                            touch(expected);lastAuthCheck=now;
                        }
                        // Reading a slow file must not hold the server lock or outlive revocation.
                        public int read()throws IOException{valid();int n=in.read();checkConnection();return n;}
                        public int read(byte[] b,int off,int count)throws IOException{valid();int n=in.read(b,off,count);checkConnection();return n;}
                        public synchronized void close()throws IOException{if(closed)return;closed=true;try{super.close();}finally{endTransfer();}}
                    };
                    Response result=file.bytes<0?newChunkedResponse(Response.Status.OK,file.mime,checked):newFixedLengthResponse(Response.Status.OK,file.mime,checked,file.bytes);
                    result.addHeader("Content-Disposition","attachment; filename*=UTF-8''"+java.net.URLEncoder.encode(file.name,"UTF-8").replace("+","%20"));
                    return secure(result);
                }catch(IOException|RuntimeException e){endTransfer();throw e;}
            }
            if(session.getMethod()==Method.GET&&(route.equals("api/about/device")||route.equals("api/about/runtime"))){
                JSONObject result=configuration.about(route.equals("api/about/runtime"));
                if(!authorized(browser,expected))throw new Ended();
                return json(Response.Status.OK,result);
            }
            if(session.getMethod()==Method.GET&&route.equals("api/places")){JSONObject result=configuration.places(session.getParms().get("q"));if(!authorized(browser,expected))throw new Ended();return json(Response.Status.OK,result);}
            if(session.getMethod()==Method.POST&&route.equals("api/holiday/date")){
                JSONObject date=configuration.holidayDate(read(session,1024));
                if(!authorized(browser,expected))throw new Ended();
                return json(Response.Status.OK,date);
            }
            if(session.getMethod()==Method.POST&&route.equals("api/parent")){JSONObject result=configuration.parent(read(session,4096),active);if(!authorized(browser,expected))throw new Ended();touch(expected);return json(Response.Status.OK,result);}
            if(session.getMethod()==Method.POST&&route.equals("api/movie-wall/connect")){
                JSONObject result=configuration.connectMovieWall(read(session,8192),()->authorized(browser,expected));
                if(!authorized(browser,expected))throw new Ended();
                touch(expected);
                return json(Response.Status.ACCEPTED,result);
            }
            if(session.getMethod()==Method.GET&&route.startsWith("api/tasks/")){
                String id=route.substring("api/tasks/".length());if(!UUID_ID.matcher(id).matches())throw new BadInput();JSONObject task=configuration.task(id);if(!authorized(browser,expected))throw new Ended();return json(Response.Status.OK,task);
            }
            if(session.getMethod()==Method.POST&&route.startsWith("api/media-packs/")){
                String id=route.substring("api/media-packs/".length());
                if(session.getHeaders().containsKey("transfer-encoding")||
                   !"application/octet-stream".equals(session.getHeaders().get("content-type")))throw new BadInput();
                long length;
                try{length=Long.parseLong(session.getHeaders().get("content-length"));}catch(NumberFormatException e){throw new BadInput();}
                if(!transferring.compareAndSet(false,true))throw new Rejected("已有文件正在传输");
                home.quiet.components.ComponentRepository.beginForegroundTransfer();
                try{configuration.importMedia(id,session.getInputStream(),length,active);}
                catch(Ended|Rejected e){throw e;}
                catch(IOException e){throw new Rejected("导入失败，请检查文件版本和电视存储空间");}
                finally{endTransfer();}
                if(!authorized(browser,expected))throw new Ended();
                return json(Response.Status.OK,new JSONObject().put("installed",true));
            }
            if(session.getMethod()==Method.POST&&route.startsWith("api/uploads/")){
                String id=route.substring("api/uploads/".length());if(!UUID_ID.matcher(id).matches()||session.getHeaders().containsKey("transfer-encoding"))throw new BadInput();
                long length;try{length=Long.parseLong(session.getHeaders().get("content-length"));}catch(NumberFormatException e){throw new BadInput();}if(length<1)throw new BadInput();
                if(!transferring.compareAndSet(false,true))throw new Rejected("已有文件正在传输，请稍后再试");
                home.quiet.components.ComponentRepository.beginForegroundTransfer();
                JSONObject result;try{result=configuration.upload(id,session.getInputStream(),length,()->{if(!authorized(browser,expected))return false;touch(expected);return true;});}finally{endTransfer();}if(!authorized(browser,expected))throw new Ended();touch(expected);return json(Response.Status.OK,result);
            }
            if(session.getMethod()==Method.GET&&route.startsWith("api/resources/")){
                String mime=route.startsWith("api/resources/quiz-art/")?"image/svg+xml":route.startsWith("api/resources/movie-wall/")?"image/jpeg":"image/png";
                String version=session.getParms().get("v");
                String etag=version!=null&&RESOURCE_VERSION.matcher(version).matches()?"\"r-"+version+"\"":null;
                if(etag!=null){
                    String ifNoneMatch=session.getHeaders().get("if-none-match");
                    if(etag.equals(ifNoneMatch)){
                        Response cached=newFixedLengthResponse(Response.Status.NOT_MODIFIED,mime,"");
                        cached.addHeader("ETag",etag);
                        return LocalHttpSupport.secureHeaders(cached,PHONE_CSP,"private, no-cache");
                    }
                }
                byte[] image=backend.resource(route.substring("api/resources/".length()));
                if(!authorized(browser,expected))throw new Ended();
                Response response=newFixedLengthResponse(Response.Status.OK,mime,new ByteArrayInputStream(image),image.length);
                if(etag!=null){
                    response.addHeader("ETag",etag);
                    return LocalHttpSupport.secureHeaders(response,PHONE_CSP,"private, no-cache");
                }
                return secure(response);
            }
            PhoneSettingsState protocol=backend.protocol();
            if(protocol!=null&&route.startsWith("api/")){
                JSONObject result;
                if(session.getMethod()==Method.GET&&route.equals("api/bootstrap")){touch(expected);result=protocol.bootstrap();}
                else if(session.getMethod()==Method.GET&&route.equals("api/state")){
                    touch(expected);result=protocol.changes(session.getParms().get("since"));
                    if(result==null){if(!authorized(browser,expected))throw new Ended();return secure(newFixedLengthResponse(Response.Status.NO_CONTENT,"application/json",""));}
                }else if(session.getMethod()==Method.GET&&route.startsWith("api/requests/")){
                    String id=route.substring("api/requests/".length());if(!REQUEST_ID.matcher(id).matches())throw new BadInput();
                    touch(expected);result=protocol.request(id);if(result==null)return error(Response.Status.NOT_FOUND,"请求结果已不可查询，请核对当前设置");
                }else if(session.getMethod()==Method.POST&&route.equals("api/settings")){
                    result=protocol.apply(read(session,65536),active);touch(expected);
                }else return error(Response.Status.NOT_FOUND,"Not found");
                if(!authorized(browser,expected))throw new Ended();JSONObject operation=result.optJSONObject("operation");Response.Status status=operation!=null&&operation.has("taskId")?Response.Status.ACCEPTED:Response.Status.OK;
                if(operation!=null&&operation.has("afterReceipt")){String id=operation.optString("afterReceipt");if(!UUID_ID.matcher(id).matches())throw new BadInput();byte[] bytes=result.toString().getBytes(Charsets.UTF_8);return secure(new Response(status,"application/json; charset=utf-8",new ByteArrayInputStream(bytes),bytes.length){@Override protected void send(OutputStream output){final boolean[] failed={false};OutputStream tracked=new FilterOutputStream(output){public void write(int value)throws IOException{try{out.write(value);}catch(IOException e){failed[0]=true;throw e;}}public void write(byte[] values,int off,int count)throws IOException{try{out.write(values,off,count);}catch(IOException e){failed[0]=true;throw e;}}public void flush()throws IOException{try{out.flush();}catch(IOException e){failed[0]=true;throw e;}}};super.send(tracked);if(!failed[0]&&authorized(browser,expected))configuration.delivered(id);}});}
                return json(status,result);
            }
            if(session.getMethod()==Method.GET&&route.equals("settings")){JSONObject data=backend.snapshot();if(!authorized(browser,expected))throw new Ended();return json(Response.Status.OK,data);}
            if(session.getMethod()==Method.GET&&route.startsWith("wallpaper/")){String id=java.net.URLDecoder.decode(route.substring(10),"UTF-8");byte[] image=backend.thumbnail(id);if(!authorized(browser,expected))throw new Ended();return secure(newFixedLengthResponse(Response.Status.OK,"image/jpeg",new ByteArrayInputStream(image),image.length));}
            if(session.getMethod()!=Method.POST||!route.equals("setting"))return error(Response.Status.METHOD_NOT_ALLOWED,"Method not allowed");
            JSONObject data=read(session);Object field=data.opt("field"),revision=data.opt("revision");if(data.length()!=3||!(field instanceof String)||!(revision instanceof String)||!data.has("value"))return error(Response.Status.BAD_REQUEST,"设置内容无效");
            if(!Arrays.asList("keySounds","brightness","wallpaper","greeting").contains(field))return error(Response.Status.BAD_REQUEST,"此设置不可修改");
            JSONObject result=backend.change((String)field,data.get("value"),(String)revision,()->authorized(browser,expected));touch(expected);return json(Response.Status.OK,result);
        }catch(Conflict conflict){return error(Response.Status.CONFLICT,conflict.getMessage());}catch(Ended ended){return error(Response.Status.GONE,ended.getMessage());}catch(Rejected rejected){return error(Response.Status.BAD_REQUEST,rejected.getMessage());}catch(BadInput|JSONException|IllegalArgumentException error){return error(Response.Status.BAD_REQUEST,"设置内容无效");}catch(IOException error){return error(Response.Status.INTERNAL_ERROR,"保存未确认，输入已保留");}
    }
    private CachedAsset cachedAsset(String name)throws IOException {
        boolean holiday=name.startsWith("assets/holiday-");
        CachedAsset existing=holiday?null:assetCache.get(name);
        if(existing!=null)return existing;
        byte[] data;
        try(InputStream input=assets.open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[8192];int count;
            while((count=input.read(buffer))!=-1)out.write(buffer,0,count);
            data=out.toByteArray();
        }
        String etag;
        try{
            byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(data);
            etag='"'+Hex.encode(digest).substring(0,32)+'"';
        }catch(java.security.NoSuchAlgorithmException e){etag="\""+data.length+"\"";}
        byte[] gzipBytes=null;String gzipEtag=null;
        if(name.endsWith(".js")||name.endsWith(".css")||name.endsWith(".svg")){
            byte[] candidate=LocalHttpSupport.gzipIfSmaller(data);
            if(candidate!=null){
                gzipBytes=candidate;
                gzipEtag=etag.substring(0,etag.length()-1)+"-gz\"";
            }
        }
        CachedAsset created=new CachedAsset(data,etag,gzipBytes,gzipEtag);
        if(!holiday)assetCache.putIfAbsent(name,created);
        return created;
    }
    private Response settingsPage()throws IOException {
        CachedAsset page=cachedAsset("index.html");
        // Share clients need full URLs. Use the same bound LAN origin as the QR code.
        String html=new String(page.bytes,Charsets.UTF_8)
                .replace("property=\"og:url\" content=\"/\"", "property=\"og:url\" content=\""+address()+"\"")
                .replace("property=\"og:image\" content=\"./", "property=\"og:image\" content=\""+address());
        return newFixedLengthResponse(Response.Status.OK,"text/html; charset=utf-8",html);
    }
    private Response secureCacheable(Response response,String etag){
        response.addHeader("ETag",etag);
        return LocalHttpSupport.secureHeaders(response,PHONE_CSP,"no-cache");
    }
    private Response landing(){Response response=secure(newFixedLengthResponse(Response.Status.FOUND,"text/plain; charset=utf-8",""));response.addHeader("Location","/");return response;}
    private Response pair(IHTTPSession session,String browser){
        try{
            JSONObject request=read(session,512);
            Object code=request.opt("code");
            if(request.length()!=1||!(code instanceof String)||!PAIR_CODE.matcher((String)code).matches())throw new BadInput();
            synchronized(this){
                if(closed)return error(Response.Status.GONE,"连接已结束，请重新打开收藏的网址");
                if(pairing.accepts(browser)){connect(browser);return connected(browser);}
                if(pairingCode.isEmpty()||codeExpired())return error(Response.Status.GONE,"请在电视打开扫码入口，查看当前配对码");
                long now=System.nanoTime();
                if(pairingLimiter.isBlocked(now))
                    return error(Response.Status.FORBIDDEN,"尝试次数过多，请在 30 秒后重试");
                if(!pairingCode.equals(code)){
                    pairingLimiter.recordFailure(now);
                    return error(Response.Status.FORBIDDEN,"配对码不正确，请核对电视上的配对码");
                }
                String credential=pairing.pair();
                pairingLimiter.reset();connect(credential);return connected(credential);
            }
        }catch(BadInput invalid){return error(Response.Status.BAD_REQUEST,"请输入电视上的 8 位配对码");}
        catch(IOException failure){return error(Response.Status.INTERNAL_ERROR,"手机配对信息保存失败，请重试");}
    }
    private Response connected(String browser){
        Response response=json(Response.Status.OK,object("state","connected"));cookie(response,browser);return response;
    }
    private void cookie(Response response,String credential){response.addHeader("Set-Cookie","quiet_phone="+credential+"; HttpOnly; SameSite=Strict; Max-Age=31536000; Path=/");}
    private void connect(String browser){
        BrowserConnection value=connections.get(browser);
        if(value==null){value=new BrowserConnection(backends.create());connections.put(browser,value);state="connected";diagnosticState();changed.run();}
        value.touched=System.nanoTime();
    }
    private synchronized void touch(BrowserConnection expected){expected.touched=System.nanoTime();}
    private JSONObject read(IHTTPSession session)throws IOException {return read(session,8192);}
    private JSONObject read(IHTTPSession session,int limit)throws IOException {
        if(!LocalHttpSupport.isJsonContentType(session))throw new BadInput();
        try{return new JSONObject(LocalHttpSupport.readUtf8Body(session,limit));}
        catch(IOException|JSONException error){throw new BadInput();}
    }
    private static JSONObject object(String key,Object value){try{return new JSONObject().put(key,value);}catch(JSONException error){throw new IllegalStateException(error);}}
    private Response error(Response.Status status,String message){return json(status,object("message",message));}
    private Response json(Response.Status status,JSONObject value){return secure(newFixedLengthResponse(status,"application/json; charset=utf-8",value.toString()));}
    private Response secure(Response response){return LocalHttpSupport.secureHeaders(response,PHONE_CSP,"no-store");}
}
