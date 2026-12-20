package home.quiet.tv;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;

/** One explicit LAN session; only files offered on the TV can be downloaded. */
final class FileTransferServer extends PairingServer {
    interface Listener {void progress(long bytes,long expected);void received(FileTransferStore.Entry entry);default void started(){}default void started(String name,long expected){started();}default void finished(boolean success){}}
    private final FileTransferStore store;
    private final Listener listener;
    private final Set<String> offered=Collections.synchronizedSet(new LinkedHashSet<>());
    private final AtomicBoolean uploading=new AtomicBoolean();
    private final AtomicInteger uploadGeneration=new AtomicInteger();
    FileTransferServer(String host,FileTransferStore store,Assets assets,Listener listener){
        super(host,0,assets,"file_transfer","file-transfer-http",6);
        this.store=store;this.listener=listener;
    }
    String code(){return code;}
    @Override boolean expired(){return closed||(System.nanoTime()-started)/1000000>=FileTransferPolicy.SESSION_MS;}
    void offer(String id)throws IOException{store.entry(id);offered.add(id);}
    void cancelCurrent(){uploadGeneration.incrementAndGet();}
    @Override void invalidate(){super.invalidate();cancelCurrent();}
    @Override protected boolean useGzipWhenAccepted(Response response){return false;}
    @Override public Response serve(IHTTPSession request){
        try{return secure(route(request));}
        catch(IOException|JSONException|IllegalArgumentException failure){return secure(errorBody(Response.Status.BAD_REQUEST,failure instanceof FileNotFoundException?"文件不存在或已移除":"操作未完成，请检查文件、空间或连接后重试"));}
    }
    private Response route(IHTTPSession request)throws IOException,JSONException{
        if(expired())return errorBody(Response.Status.GONE,"传输已结束，请在电视重新开启");
        if(!allowedRequest(request))return errorBody(Response.Status.FORBIDDEN,"请求来源无效");
        String uri=request.getUri(),prefix="/"+token+"/";
        if("/connect".equals(uri)&&request.getMethod()==Method.POST)return connect(request);
        boolean authorized=uri.startsWith(prefix);String route=authorized?uri.substring(prefix.length()):uri.substring(1);
        if(request.getMethod()==Method.GET&&(route.isEmpty()||route.equals("app.js")||route.equals("styles.css")))return newChunkedResponse(Response.Status.OK,route.endsWith("js")?"text/javascript; charset=utf-8":route.endsWith("css")?"text/css; charset=utf-8":"text/html; charset=utf-8",assets.open(route.isEmpty()?"index.html":route));
        if(!authorized)return errorBody(Response.Status.NOT_FOUND,"页面不存在");
        if(request.getMethod()==Method.GET&&route.equals("files")){
            JSONArray files=new JSONArray();List<String> ids;synchronized(offered){ids=new ArrayList<>(offered);}
            for(String id:ids)try{files.put(store.entry(id).json());}catch(IOException removed){offered.remove(id);}
            return jsonBody(Response.Status.OK,new JSONObject().put("files",files));
        }
        if((request.getMethod()==Method.GET||request.getMethod()==Method.HEAD)&&route.startsWith("file/")){
            String id=route.substring(5);if(!offered.contains(id))return errorBody(Response.Status.NOT_FOUND,"文件未加入下载列表");
            FileTransferStore.Entry entry=store.entry(id);InputStream input=request.getMethod()==Method.HEAD?new ByteArrayInputStream(new byte[0]):new FileInputStream(store.file(id));
            Response response=newFixedLengthResponse(Response.Status.OK,"application/octet-stream",input,entry.bytes);
            response.addHeader("Content-Disposition","attachment; filename=\"download\"; filename*=UTF-8''"+URLEncoder.encode(entry.name,"UTF-8").replace("+","%20"));return response;
        }
        if(request.getMethod()==Method.POST&&route.equals("upload")){
            if(request.getHeaders().containsKey("transfer-encoding"))return errorBody(Response.Status.BAD_REQUEST,"需要明确文件长度");
            long length;try{length=Long.parseLong(request.getHeaders().get("content-length"));}catch(Exception e){return errorBody(Response.Status.LENGTH_REQUIRED,"需要文件长度");}
            if(length<=0||length>FileTransferPolicy.MAX_FILE)return errorBody(Response.Status.PAYLOAD_TOO_LARGE,"单文件最大 200 MB");
            String encoded=request.getHeaders().get("x-file-name");if(encoded==null||encoded.length()>2048)return errorBody(Response.Status.BAD_REQUEST,"文件名无效");
            String name=FileTransferPolicy.name(URLDecoder.decode(encoded,"UTF-8"));
            if(!uploading.compareAndSet(false,true))return errorBody(Response.Status.CONFLICT,"已有文件正在传输，请稍后再试");
            int generation=uploadGeneration.incrementAndGet();long deadline=System.nanoTime()+600000000000L;
            listener.started(name,length);boolean success=false;
            try{FileTransferStore.Entry entry=store.receive(request.getInputStream(),length,name,()->!closed&&generation==uploadGeneration.get()&&deadline-System.nanoTime()>0,listener::progress);
                listener.received(entry);success=true;return newFixedLengthResponse(Response.Status.CREATED,"application/json; charset=utf-8",entry.json().toString());
            }finally{uploading.set(false);listener.finished(success);}
        }
        return errorBody(request.getMethod()==Method.GET?Response.Status.NOT_FOUND:Response.Status.METHOD_NOT_ALLOWED,"不支持此操作");
    }
    private Response connect(IHTTPSession request){
        return verifyConnect(request,false,false,
            "尝试过多，请稍后重试",null,"请输入六位连接码","连接码不正确","", "请输入六位连接码");
    }
}
