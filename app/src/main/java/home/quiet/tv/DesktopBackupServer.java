package home.quiet.tv;

import home.quiet.components.ComponentRepository;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;

/** One explicit backup transfer. A capability exposes one export or one pending import. */
final class DesktopBackupServer extends PairingServer {
    interface Importer {JSONObject read(InputStream input,long length,String name,DesktopBackupArchive.Active active)throws IOException;}
    interface Listener {void started(String name,long length);void progress(long bytes,long length);void finished(String error);}
    private final String name;
    private final File download;
    private final boolean media;
    private final long maximum;
    private final Importer importer;
    private final Listener listener;
    private final AtomicBoolean busy=new AtomicBoolean();
    private volatile boolean imported;
    DesktopBackupServer(String host,File download,String name,boolean media,long maximum,Assets assets,Importer importer,Listener listener){
        super(host,0,assets,"desktop_backup","backup-transfer-http",6);
        this.download=download;this.name=name;this.media=media;this.maximum=maximum;this.importer=importer;this.listener=listener;
    }
    String code(){return code;}
    @Override boolean expired(){return closed||!busy.get()&&(System.nanoTime()-touched)/1_000_000>=FileTransferPolicy.SESSION_MS;}
    @Override protected boolean useGzipWhenAccepted(Response response){return false;}
    @Override public Response serve(IHTTPSession session){try{return secure(route(session));}catch(IOException|JSONException|IllegalArgumentException failure){return secure(errorBody(Response.Status.BAD_REQUEST,failure.getMessage()==null?"备份传输未完成，请重试":failure.getMessage()));}}
    private Response route(IHTTPSession session)throws IOException,JSONException{
        if(expired())return errorBody(Response.Status.GONE,"连接已结束，请在电视重新开启");if(!allowedRequest(session))return errorBody(Response.Status.FORBIDDEN,"请求来源无效");String uri=session.getUri(),prefix="/"+token+"/";boolean authorized=uri.startsWith(prefix);String route=authorized?uri.substring(prefix.length()):uri.substring(1);
        if(session.getMethod()==Method.POST&&uri.equals("/connect"))return connect(session);
        if(session.getMethod()==Method.GET&&(route.isEmpty()||route.equals("app.js")||route.equals("styles.css")))return newChunkedResponse(Response.Status.OK,route.endsWith("js")?"text/javascript; charset=utf-8":route.endsWith("css")?"text/css; charset=utf-8":"text/html; charset=utf-8",assets.open(route.isEmpty()?"index.html":route));
        if(!authorized)return errorBody(Response.Status.NOT_FOUND,"页面不存在");touched=System.nanoTime();
        if(session.getMethod()==Method.GET&&route.equals("info")){JSONObject info=new JSONObject().put("mode",download==null?"import":"export").put("name",name).put("bytes",download==null?0:download.length()).put("media",media).put("maximum",maximum);return jsonBody(Response.Status.OK,info);}
        if((session.getMethod()==Method.GET||session.getMethod()==Method.HEAD)&&route.equals("download")&&download!=null){DesktopBackupRecord.require(download.isFile()&&download.length()>0,"备份文件已不可用，请重新导出");InputStream stream=session.getMethod()==Method.HEAD?new ByteArrayInputStream(new byte[0]):backupStream();Response response=newFixedLengthResponse(Response.Status.OK,"application/octet-stream",stream,download.length());response.addHeader("Content-Disposition","attachment; filename=\""+name.replace("备份","backup")+"\"; filename*=UTF-8''"+URLEncoder.encode(name,"UTF-8").replace("+","%20"));return response;}
        if(session.getMethod()!=Method.POST||!route.equals("upload")||importer==null)return errorBody(Response.Status.METHOD_NOT_ALLOWED,"不支持此操作");
        if(imported)return errorBody(Response.Status.CONFLICT,"备份已接收，请在电视确认；如需再次传入，请重新开启连接");
        if(session.getHeaders().containsKey("transfer-encoding"))return errorBody(Response.Status.BAD_REQUEST,"需要明确文件长度");long length;try{length=Long.parseLong(session.getHeaders().get("content-length"));}catch(Exception missing){return errorBody(Response.Status.LENGTH_REQUIRED,"需要文件长度");}if(length<=0||length>maximum)return errorBody(Response.Status.PAYLOAD_TOO_LARGE,"备份文件超过电视可用空间");String encoded=session.getHeaders().get("x-file-name");if(encoded==null||encoded.length()>2048)return errorBody(Response.Status.BAD_REQUEST,"文件名无效");String name=FileTransferPolicy.name(URLDecoder.decode(encoded,"UTF-8"));if(!name.toLowerCase(Locale.ROOT).matches(".*\\.(json|zip)$"))return errorBody(Response.Status.BAD_REQUEST,"请选择 JSON 或 ZIP 桌面备份");if(!busy.compareAndSet(false,true))return errorBody(Response.Status.CONFLICT,"已有备份正在传输");ComponentRepository.beginForegroundTransfer();String failure="";
        try{listener.started(name,length);InputStream stream=new FilterInputStream(session.getInputStream()){@Override public void close(){}long bytes;@Override public int read(byte[] buffer,int offset,int count)throws IOException{if(closed)throw new IOException("连接已结束");int read=super.read(buffer,offset,count);if(read>0){bytes+=read;touched=System.nanoTime();listener.progress(bytes,length);}return read;}@Override public int read()throws IOException{byte[] value=new byte[1];return read(value,0,1)<0?-1:value[0]&255;}};JSONObject received=importer.read(stream,length,name,()->!closed);DesktopBackupRecord.require(!closed,"连接已结束");imported=true;return newFixedLengthResponse(Response.Status.CREATED,"application/json; charset=utf-8",received.toString());}catch(IOException invalid){failure=invalid.getMessage();throw invalid;}finally{ComponentRepository.endForegroundTransfer();busy.set(false);touched=System.nanoTime();listener.finished(failure);}
    }
    private InputStream backupStream()throws IOException{
        FileInputStream file=new FileInputStream(download);
        ComponentRepository.beginForegroundTransfer();
        return new FilterInputStream(file){
            private boolean released;
            private void active()throws IOException{
                if(closed)throw new IOException("连接已结束");
                touched=System.nanoTime();
            }
            @Override public int read(byte[] bytes,int offset,int count)throws IOException{active();return super.read(bytes,offset,count);}
            @Override public int read()throws IOException{active();return super.read();}
            @Override public synchronized void close()throws IOException{
                if(released)return;
                released=true;
                try{super.close();}finally{ComponentRepository.endForegroundTransfer();}
            }
        };
    }
    private Response connect(IHTTPSession session){
        return verifyConnect(session,false,false,
            "尝试过多，请稍后重试",null,"请输入六位连接码","连接码不正确","", "请输入六位连接码");
    }
}
