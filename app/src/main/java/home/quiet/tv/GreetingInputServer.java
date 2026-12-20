package home.quiet.tv;

import java.io.*;
import org.json.*;

/** A short-lived, single-submission text session. Never writes desktop preferences. */
final class GreetingInputServer extends PairingServer {
    static final int MAX_BODY=8192;
    static final int MAX_TEXT=8;
    interface Receiver { boolean accept(String text) throws IOException; }
    private final Receiver receiver;
    private final String draft;
    private boolean received;

    GreetingInputServer(String host,int port,String draft,Assets assets,Receiver receiver){
        super(host,port,assets,"greeting_input","greeting-http",6);
        this.draft=draft;this.receiver=receiver;
    }
    @Override public Response serve(IHTTPSession session){
        if(closed||expired())return errorResponse(Response.Status.GONE,"会话已结束，请在电视重新打开 / Session ended");
        String uri=session.getUri(),prefix="/"+token+"/";
        if(!allowedRequest(session))return errorResponse(Response.Status.FORBIDDEN,"无效的请求来源 / Invalid origin");
        if("/connect".equals(uri)&&session.getMethod()==Method.POST)return connect(session);
        boolean authorized=uri.startsWith(prefix);
        String route=authorized?uri.substring(prefix.length()):uri.substring(1);
        if(session.getMethod()==Method.GET){
            if("draft".equals(route)&&authorized){synchronized(this){if(received)return errorResponse(Response.Status.GONE,"文字已接收，请在电视保存 / Text already received");}touched=System.nanoTime();return jsonResponse(Response.Status.OK,"text",draft);}
            String mime;
            switch(route){case "":route="index.html";mime="text/html; charset=utf-8";break;case "app.js":mime="application/javascript; charset=utf-8";break;case "styles.css":mime="text/css; charset=utf-8";break;default:return errorResponse(Response.Status.NOT_FOUND,"Not found");}
            if(!authorized&&!uri.equals("/")&&!uri.equals("/app.js")&&!uri.equals("/styles.css"))return errorResponse(Response.Status.NOT_FOUND,"Not found");
            if(authorized)touched=System.nanoTime();
            return serveAsset(route,mime,"输入页面不可用 / Input page unavailable");
        }
        if(!authorized)return errorResponse(Response.Status.NOT_FOUND,"Not found");
        if(session.getMethod()!=Method.POST||!"text".equals(route))return errorResponse(Response.Status.METHOD_NOT_ALLOWED,"Method not allowed");
        if(!isJsonContentType(session))return errorResponse(Response.Status.BAD_REQUEST,"需要 JSON 文字 / JSON required");
        try{
            String body=readUtf8Body(session,MAX_BODY);
            JSONObject object=new JSONObject(body);Object value=object.opt("text");
            if(object.length()!=1||!(value instanceof String))return errorResponse(Response.Status.BAD_REQUEST,"无效的文字 / Invalid text");
            String text=((String)value).replace('\r',' ').replace('\n',' ').replace('\t',' ');
            for(int i=0;i<text.length();i++){
                char c=text.charAt(i);if(c<32||c==127)return errorResponse(Response.Status.BAD_REQUEST,"文字包含不支持的控制字符 / Unsupported control character");
                if(Character.isHighSurrogate(c)){if(i+1>=text.length()||!Character.isLowSurrogate(text.charAt(++i)))return errorResponse(Response.Status.BAD_REQUEST,"无效的文字编码 / Invalid text encoding");}
                else if(Character.isLowSurrogate(c))return errorResponse(Response.Status.BAD_REQUEST,"无效的文字编码 / Invalid text encoding");
            }
            text=text.trim();
            if(text.length()>MAX_TEXT)return errorResponse(Response.Status.BAD_REQUEST,"问候语最多8个字 / Maximum 8 characters");
            synchronized(this){
                if(closed||expired())return errorResponse(Response.Status.GONE,"会话已结束 / Session ended");
                if(received)return errorResponse(Response.Status.CONFLICT,"文字已接收，请在电视保存 / Text already received");
                if(!receiver.accept(text))return errorResponse(Response.Status.GONE,"会话已结束 / Session ended");
                received=true;touched=System.nanoTime();
            }
            return jsonResponse(Response.Status.OK,"accepted",true);
        }catch(BodyTooLarge e){return errorResponse(Response.Status.PAYLOAD_TOO_LARGE,"文字过长，请精简后重试 / Text is too long");}
        catch(IOException|JSONException e){return errorResponse(Response.Status.BAD_REQUEST,"文字未能接收，请检查连接后重试 / Unable to receive text");}
    }
    private synchronized Response connect(IHTTPSession session){
        return secure(verifyConnect(session,closed||received,true,
            "尝试过于频繁，请稍后重试 / Too many attempts",null,
            "请输入 6 位连接码 / Enter the six-digit code",
            "连接码不正确 / Incorrect connection code",
            "会话已结束 / Session ended",
            "请输入 6 位连接码 / Enter the six-digit code"));
    }
}
