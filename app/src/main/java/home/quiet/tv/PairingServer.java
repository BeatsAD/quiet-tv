package home.quiet.tv;

import fi.iki.elonen.NanoHTTPD;
import java.io.*;
import java.util.*;
import org.json.*;

/** One LAN pairing session. Each endpoint retains its own request and response policy. */
abstract class PairingServer extends NanoHTTPD {
    interface Assets {InputStream open(String name)throws IOException;}
    static final long IDLE_MS=10L*60*1000;
    final String host,token,code;
    final Assets assets;
    final long started=System.nanoTime();
    volatile long touched=started;
    volatile boolean closed;
    private final Set<ClientHandler> clients=new HashSet<>();
    private boolean draining;
    private final LocalHttpSupport.AttemptLimiter limiter=new LocalHttpSupport.AttemptLimiter(5,30_000_000_000L);

    PairingServer(String host,int port,Assets assets,String tag,String threadName,int codeDigits){
        super(host,port);
        this.host=host;this.assets=assets;
        setServerSocketFactory(LocalServerSocketFactory.plain(tag,null));
        token=LocalHttpSupport.randomHexToken(16);
        code=LocalHttpSupport.randomDigits(codeDigits);
        setAsyncRunner(new AsyncRunner(){
            @Override public void exec(ClientHandler client){
                synchronized(clients){
                    if(closed||clients.size()>=4){client.close();return;}
                    clients.add(client);
                }
                Thread thread=new Thread(client,threadName);thread.setDaemon(true);thread.start();
            }
            @Override public void closed(ClientHandler client){
                boolean finish;
                synchronized(clients){clients.remove(client);finish=draining&&clients.isEmpty();}
                if(finish)PairingServer.super.stop();
            }
            @Override public void closeAll(){
                synchronized(clients){for(ClientHandler client:new ArrayList<>(clients))client.close();clients.clear();}
            }
        });
    }
    void listen()throws IOException{start(15000,true);}
    String shortAddress(){return "http://"+host+":"+getListeningPort();}
    String address(){return shortAddress()+"/"+token+"/";}
    String connectionCode(){return code;}
    boolean expired(){return (System.nanoTime()-touched)/1000000>IDLE_MS;}
    void invalidate(){closed=true;}
    @Override public void stop(){invalidate();super.stop();}

    /** Stop admitting requests immediately, then let the accepted response drain. */
    void finishAfterResponse(){
        boolean finish;
        synchronized(clients){closed=true;draining=true;finish=clients.isEmpty();}
        if(finish)super.stop();
    }

    // The entire connect transaction, including body validation, runs under the server lock.
    final boolean blocked(long now){return limiter.isBlocked(now);}
    final boolean failedAttempt(long now){return limiter.recordFailure(now);}
    final void resetAttempts(){limiter.reset();}

    static final class BodyTooLarge extends LocalHttpSupport.BodyTooLarge {}

    final boolean allowedRequest(IHTTPSession session){
        return LocalServerSocketFactory.allowedRequest(host,getListeningPort(),session.getHeaders().get("host"),session.getHeaders().get("origin"));
    }
    final boolean isJsonContentType(IHTTPSession session){
        return LocalHttpSupport.isJsonContentType(session);
    }
    final String readUtf8Body(IHTTPSession session,int limit)throws IOException{
        try{return LocalHttpSupport.readUtf8Body(session,limit);}
        catch(LocalHttpSupport.BodyTooLarge tooLarge){throw new BodyTooLarge();}
    }
    final synchronized Response verifyConnect(
            IHTTPSession session,
            boolean ended,
            boolean checkEndedAfterCode,
            String blockedMsg,
            String blockedOnLimitMsg,
            String badCodeMsg,
            String wrongCodeMsg,
            String endedMsg,
            String incompleteMsg){
        long now=System.nanoTime();
        if(blocked(now))return errorBody(Response.Status.FORBIDDEN,blockedMsg);
        int digits=code.length();
        String submitted;
        try{submitted=readUtf8Body(session,digits);}
        catch(BodyTooLarge e){return errorBody(Response.Status.BAD_REQUEST,badCodeMsg);}
        catch(IOException e){return errorBody(Response.Status.BAD_REQUEST,incompleteMsg);}
        if(submitted.length()!=digits)return errorBody(Response.Status.BAD_REQUEST,badCodeMsg);
        if(!code.equals(submitted)){
            boolean limited=failedAttempt(now);
            return errorBody(Response.Status.FORBIDDEN,limited&&blockedOnLimitMsg!=null?blockedOnLimitMsg:wrongCodeMsg);
        }
        if(checkEndedAfterCode&&ended)return errorBody(Response.Status.GONE,endedMsg);
        resetAttempts();
        touched=System.nanoTime();
        return jsonBody(Response.Status.OK,"path","/"+token+"/");
    }
    final Response serveAsset(String assetPath,String mime,String errorMsg){
        try{return secure(newChunkedResponse(Response.Status.OK,mime,assets.open(assetPath)));}
        catch(IOException e){return errorResponse(Response.Status.INTERNAL_ERROR,errorMsg);}
    }
    static Response jsonBody(Response.Status status,JSONObject value){
        return LocalHttpSupport.jsonBody(status,value);
    }
    static Response jsonBody(Response.Status status,String key,Object value){
        return LocalHttpSupport.jsonBody(status,key,value);
    }
    static Response errorBody(Response.Status status,String message){
        return LocalHttpSupport.errorBody(status,message);
    }
    final Response jsonResponse(Response.Status status,JSONObject value){return secure(jsonBody(status,value));}
    final Response jsonResponse(Response.Status status,String key,Object value){return secure(jsonBody(status,key,value));}
    final Response errorResponse(Response.Status status,String message){return secure(errorBody(status,message));}
    final Response pathResponse(){return jsonResponse(Response.Status.OK,"path","/"+token+"/");}

    String contentSecurityPolicy(){
        return "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'";
    }
    final Response secure(Response response){
        return LocalHttpSupport.secureHeaders(response,contentSecurityPolicy(),"no-store");
    }
}
