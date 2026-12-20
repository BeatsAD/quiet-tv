package home.quiet.tv;

import java.io.*;
import java.util.*;
import org.json.*;

/** LAN-only city selection. The phone never receives weather credentials or writes preferences. */
final class WeatherInputServer extends PairingServer {
    interface Search { List<WeatherRegions.Region> find(String query)throws IOException,JSONException; }
    interface Receiver { boolean accept(WeatherRegions.Region region)throws IOException; }
    private final WeatherRegions regions;
    private final Receiver receiver;
    private final Search search;
    private final Map<String,WeatherRegions.Region> offered=new LinkedHashMap<>();
    private boolean received;
    WeatherInputServer(String host,Assets assets,WeatherRegions regions,Receiver receiver){
        this(host,assets,regions,null,receiver);
    }
    WeatherInputServer(String host,Assets assets,WeatherRegions regions,Search search,Receiver receiver){
        super(host,0,assets,"weather_input","weather-input-http",6);
        this.search=search;this.regions=regions;this.receiver=receiver;
    }
    @Override void listen()throws IOException{start(5000,true);}
    @Override public Response serve(IHTTPSession session){
        if(closed||expired())return errorResponse(Response.Status.GONE,"会话已结束，请在电视重新打开 / Session ended");
        if(!allowedRequest(session))return errorResponse(Response.Status.FORBIDDEN,"无效的请求来源 / Invalid origin");
        String uri=session.getUri(),prefix="/"+token+"/";
        if(uri.equals("/connect")&&session.getMethod()==Method.POST)return connect(session);
        boolean authorized=uri.startsWith(prefix);String route=authorized?uri.substring(prefix.length()):uri.substring(1);
        if(session.getMethod()==Method.GET){
            if(authorized&&(route.equals("search")||route.equals("children"))){
                synchronized(this){if(received)return errorResponse(Response.Status.GONE,"已发送，请在电视确认 / Already sent");}
                try{
                    String query=session.getParms().get(route.equals("search")?"q":"parent");if(query==null)query="";
                    if(query.length()>60)return errorResponse(Response.Status.BAD_REQUEST,"查询文字过长 / Query too long");
                    List<WeatherRegions.Region> matches=route.equals("search")?regions.search(query,40):regions.children(query);
                    if(route.equals("search")&&"1".equals(session.getParms().get("online"))&&search!=null){
                        LinkedHashMap<String,WeatherRegions.Region> merged=new LinkedHashMap<>();for(WeatherRegions.Region region:matches)merged.put(region.code,region);
                        for(WeatherRegions.Region region:search.find(query))merged.put(region.code,region);
                        matches=new ArrayList<>(merged.values());synchronized(offered){for(WeatherRegions.Region region:matches){offered.put(region.code,region);if(offered.size()>200)offered.remove(offered.keySet().iterator().next());}}
                    }
                    touched=System.nanoTime();return jsonResponse(Response.Status.OK,"results",regions.items(matches));
                }catch(IOException|JSONException e){return errorResponse(Response.Status.INTERNAL_ERROR,"联网搜索暂不可用，请重试或使用本地搜索 / Online search unavailable");}
            }
            if(!authorized&&!uri.equals("/")&&!uri.equals("/app.js")&&!uri.equals("/styles.css")&&!uri.equals("/weather.css"))return errorResponse(Response.Status.NOT_FOUND,"Not found");
            String file,mime;
            switch(route){case "":file="weather-input/index.html";mime="text/html; charset=utf-8";break;case "app.js":file="weather-input/app.js";mime="application/javascript; charset=utf-8";break;case "styles.css":file="greeting-input/styles.css";mime="text/css; charset=utf-8";break;case "weather.css":file="weather-input/weather.css";mime="text/css; charset=utf-8";break;default:return errorResponse(Response.Status.NOT_FOUND,"Not found");}
            if(authorized)touched=System.nanoTime();
            return serveAsset(file,mime,"页面不可用 / Page unavailable");
        }
        if(!authorized)return errorResponse(Response.Status.NOT_FOUND,"Not found");
        if(session.getMethod()!=Method.POST||!route.equals("select"))return errorResponse(Response.Status.METHOD_NOT_ALLOWED,"Method not allowed");
        if(!isJsonContentType(session))return errorResponse(Response.Status.BAD_REQUEST,"JSON required");
        try{
            JSONObject body=new JSONObject(readUtf8Body(session,128));Object selected=body.opt("code");
            WeatherRegions.Region region; synchronized(offered){region=selected instanceof String?offered.get((String)selected):null;}
            if(region==null&&selected instanceof String)region=regions.find((String)selected);
            if(body.length()!=1||region==null||region.level==0)return errorResponse(Response.Status.BAD_REQUEST,"请选择城市或区县 / Select a city or district");
            synchronized(this){
                if(closed||received||expired())return errorResponse(Response.Status.GONE,"会话已结束 / Session ended");
                if(!receiver.accept(region))return errorResponse(Response.Status.GONE,"会话已结束 / Session ended");
                received=true;touched=System.nanoTime();
            }
            return jsonResponse(Response.Status.OK,"accepted",true);
        }catch(IOException|JSONException e){return errorResponse(Response.Status.BAD_REQUEST,"未能发送，请检查连接 / Unable to send");}
    }
    private synchronized Response connect(IHTTPSession session){
        return secure(verifyConnect(session,closed||received,true,
            "尝试过于频繁，请稍后重试 / Too many attempts",null,
            "请输入 6 位连接码 / Enter the six-digit code",
            "连接码不正确 / Incorrect code",
            "会话已结束 / Session ended",
            "请输入 6 位连接码 / Enter the six-digit code"));
    }
}
