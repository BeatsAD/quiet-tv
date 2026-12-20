package home.quiet.tv;

import java.io.*;
import java.net.URLDecoder;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** A session-only server: explicit assets, bounded connections, one streamed file at a time. */
final class WallpaperUploadServer extends PairingServer {
    static final long MAX_UPLOAD=60L*1024*1024;
    interface Active { boolean valid(); }
    interface Importer { String accept(InputStream input,long length,String name,Active active) throws IOException;
        default String acceptImage(InputStream input,long length,String name,String shape,Active active)throws IOException{return accept(input,length,name,active);}
        default String acceptVideo(InputStream input,long length,String name,Active active) throws IOException {throw new IOException("此入口只支持图片 / Images only");}
        default String acceptVideo(InputStream input,long length,String name,Active active,long upload) throws IOException {return acceptVideo(input,length,name,active);} }
    private static final AtomicBoolean IMPORTING=new AtomicBoolean();
    private final Importer importer;
    private final long maximum;
    private final boolean videos;
    private final String information;
    private final Map<String,String[]> receipts=new LinkedHashMap<>();

    WallpaperUploadServer(String host,int port,Assets assets,Importer importer) {
        this(host,port,assets,importer,MAX_UPLOAD,null);
    }
    WallpaperUploadServer(String host,int port,Assets assets,Importer importer,long maximum,String information) {
        this(host,port,assets,importer,maximum,information,false);
    }
    WallpaperUploadServer(String host,int port,Assets assets,Importer importer,long maximum,String information,boolean videos) {
        this(host,port,assets,importer,maximum,information,videos,6);
    }
    WallpaperUploadServer(String host,int port,Assets assets,Importer importer,long maximum,String information,boolean videos,int codeDigits) {
        super(host,port,assets,"wallpaper_upload","wallpaper-http",codeDigits);
        this.videos=videos;this.maximum=maximum;this.information=information;this.importer=importer;
    }
    @Override public Response serve(IHTTPSession session) {
        String prefix="/"+token+"/",uri=session.getUri();
        if(closed || expired())return error(Response.Status.GONE,"上传会话已结束，请在电视重新打开 / Session expired");
        boolean authorized=uri.startsWith(prefix);
        boolean publicAsset="/".equals(uri)||"/app.js".equals(uri)||"/styles.css".equals(uri);
        boolean connecting="/connect".equals(uri)&&session.getMethod()==Method.POST;
        if(!authorized&&!publicAsset&&!connecting)return error(Response.Status.NOT_FOUND,"未找到页面 / Not found");
        String route=authorized?uri.substring(prefix.length()):uri.substring(1);
        if(!allowedRequest(session))return errorResponse(Response.Status.FORBIDDEN,"无效的上传来源 / Invalid origin");
        if(connecting)return connect(session);
        if(authorized)touched=System.nanoTime();
        if(session.getMethod()==Method.GET) {
            if(authorized&&route.startsWith("uploads/")){String id=route.substring(8);if(!id.matches("[a-f0-9]{32}"))return error(Response.Status.BAD_REQUEST,"Invalid upload identity");synchronized(receipts){String[] receipt=receipts.get(id);return receipt==null?error(Response.Status.NOT_FOUND,"上传结果尚未确认 / Upload not confirmed"):secure(newFixedLengthResponse(Response.Status.OK,"application/json; charset=utf-8",receipt[1]));}}

            if(authorized&&"info".equals(route)&&information!=null)return secure(newFixedLengthResponse(Response.Status.OK,"application/json; charset=utf-8",information));
            String name,mime;
            switch(route){case"":name="index.html";mime="text/html; charset=utf-8";break;case"app.js":name="app.js";mime="application/javascript; charset=utf-8";break;case"styles.css":name="styles.css";mime="text/css; charset=utf-8";break;default:return error(Response.Status.NOT_FOUND,"Not found");}
            return serveAsset(name,mime,"上传页面不可用 / Upload page unavailable");
        }
        if(!authorized||session.getMethod()!=Method.POST || !"upload".equals(route))return error(Response.Status.METHOD_NOT_ALLOWED,"Method not allowed");
        String kind=session.getHeaders().get("x-wallpaper-kind");
        if(kind==null)kind="image";
        if(!"image".equals(kind)&&!(videos&&"video".equals(kind)))return error(Response.Status.BAD_REQUEST,"此入口不支持这种文件 / Unsupported media type");
        boolean video="video".equals(kind);long upload=video?VideoDiagnostics.nextUpload():0;long limit=video?0:maximum;
        long length;
        try { length=Long.parseLong(session.getHeaders().get("content-length")); }
        catch(NumberFormatException e){return uploadError(video,upload,Response.Status.LENGTH_REQUIRED,"missing_length","需要文件长度 / Content-Length required");}
        if(length<=0)return uploadError(video,upload,Response.Status.BAD_REQUEST,"empty_file","文件不能为空 / File must not be empty");
        if(limit>0&&length>limit)return uploadError(video,upload,Response.Status.PAYLOAD_TOO_LARGE,"file_size_limit","文件不能超过 "+(limit/(1024*1024))+" MB / Maximum file size: "+(limit/(1024*1024))+" MB");
        if(session.getHeaders().containsKey("transfer-encoding"))return uploadError(video,upload,Response.Status.BAD_REQUEST,"transfer_encoding_unsupported","Unsupported transfer encoding");
        if(!IMPORTING.compareAndSet(false,true))return uploadError(video,upload,Response.Status.SERVICE_UNAVAILABLE,"import_busy","正在处理另一个文件，请稍后重试 / Another upload is in progress");
        home.quiet.components.ComponentRepository.beginForegroundTransfer();
        try {
            String request=session.getHeaders().get("x-wallpaper-request");if(request!=null&&!request.matches("[a-f0-9]{32}"))return error(Response.Status.BAD_REQUEST,"Invalid upload identity");
            String name=session.getHeaders().get("x-wallpaper-name");
            if(name==null || name.length()>1024)return uploadError(video,upload,Response.Status.BAD_REQUEST,"invalid_name_header","无效的文件名称 / Invalid file name");
            name=URLDecoder.decode(name,"UTF-8");
            String shape=session.getHeaders().get("x-quiet-icon-shape");
            String fingerprint=kind+"\n"+length+"\n"+name+(shape==null?"":"\n"+shape);
            if(request!=null)synchronized(receipts){String[] previous=receipts.get(request);if(previous!=null)return previous[0].equals(fingerprint)?secure(newFixedLengthResponse(Response.Status.CREATED,"application/json; charset=utf-8",previous[1])):error(Response.Status.CONFLICT,"上传编号已用于其他文件 / Upload identity conflict");}
            long deadline=System.nanoTime()+60000000000L;
            Active active=()->{if(video)touched=System.nanoTime();return !closed&&(video||deadline-System.nanoTime()>0);};
            String result=video?importer.acceptVideo(session.getInputStream(),length,name,active,upload):importer.acceptImage(session.getInputStream(),length,name,shape,active);
            if(request!=null)synchronized(receipts){if(receipts.size()>=256)receipts.remove(receipts.keySet().iterator().next());receipts.put(request,new String[]{fingerprint,result});}
            return secure(newFixedLengthResponse(Response.Status.CREATED,"application/json; charset=utf-8",result));
        } catch(IOException|IllegalArgumentException e){
            if(video)DiagnosticLog.error("wallpaper.upload.response_failed","upload="+upload+" "+VideoDiagnostics.failureDetails(e),e);
            return error(Response.Status.BAD_REQUEST,e.getMessage()==null?"上传失败，请重试 / Upload failed":e.getMessage());}
        finally {home.quiet.components.ComponentRepository.endForegroundTransfer();IMPORTING.set(false);touched=System.nanoTime();}
    }
    private Response uploadError(boolean video,long upload,Response.Status status,String reason,String message){
        if(video)DiagnosticLog.info("wallpaper.upload.rejected","upload="+upload+" stage=request reason="+reason+" http="+status.getRequestStatus());
        return error(status,message);
    }
    private Response connect(IHTTPSession session) {
        int digits=code.length();
        return secure(verifyConnect(session,false,false,
            "尝试过于频繁，请稍等 30 秒后重试 / Too many attempts. Wait 30 seconds.",
            "尝试过于频繁，请稍等 30 秒后重试 / Too many attempts. Wait 30 seconds.",
            "请输入 "+digits+" 位连接码 / Enter the "+digits+"-digit code",
            "连接码不正确，请查看电视后重试 / Incorrect code. Check your TV.",
            "",
            "连接码传输未完成，请重试 / Incomplete connection code"));
    }
    private Response error(Response.Status status,String message) {
        return errorResponse(status,message);
    }
    @Override String contentSecurityPolicy(){
        return "default-src 'none'; script-src 'self'; style-src 'self'; img-src blob: data:; "+(videos?"media-src blob:; ":"")+"connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'";
    }
}
