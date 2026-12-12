package home.quiet.components;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The signed pack owns the weather aliases and solar anchors. */
public final class StaticWeatherPack {
    static final int MAX_INDEX_BYTES=64*1024;
    private static final String[] REQUIRED={"sunny","cloudy","overcast","fog","lightRain","rain",
        "heavyRain","torrentialRain","storm","hail","flurries","snow","heavySnow","blizzard","wintryMix"};

    public static final class Frames {
        public final String group,first,second;
        public final float alpha;
        private Frames(String group,String first,String second,float alpha){
            this.group=group;this.first=first;this.second=second;this.alpha=alpha;
        }
    }

    private static final class Anchor {
        final double altitude;
        final String file;
        Anchor(double altitude,String file){this.altitude=altitude;this.file=file;}
    }

    private static final class Group {
        final String day;
        final List<String> days=new ArrayList<>();
        final List<Anchor> morning=new ArrayList<>(),evening=new ArrayList<>();
        Group(String day){this.day=day;days.add(day);}
        String daylight(long utc){return days.get((int)(Math.max(0L,utc)/1_800_000L%days.size()));}
    }

    private final Map<String,String> mapping=new HashMap<>();
    private final Map<String,Group> groups=new HashMap<>();

    private StaticWeatherPack(JSONObject json,String version,Set<String> files)throws JSONException,IOException{
        if(json.getInt("schema")!=1||!version.equals(json.getString("packVersion")))throw invalid();
        JSONObject definitions=json.getJSONObject("groups");
        JSONObject aliases=json.getJSONObject("weatherMapping");
        if(definitions.length()<1||definitions.length()>32||aliases.length()>64)throw invalid();
        for(Iterator<String> keys=definitions.keys();keys.hasNext();){
            String key=keys.next();
            if(!key.matches("[a-zA-Z0-9_]{1,48}"))throw invalid();
            JSONObject definition=definitions.getJSONObject(key);
            Group group=new Group(frame(definition.getString("dayDefault"),files));
            if(definition.has("dayAlternates")){
                JSONArray alternatives=definition.getJSONArray("dayAlternates");
                if(alternatives.length()>15)throw invalid();
                for(int i=0;i<alternatives.length();i++){
                    String file=frame(alternatives.getString(i),files);
                    if(group.days.contains(file))throw invalid();
                    group.days.add(file);
                }
            }
            JSONArray keyframes=definition.getJSONArray("keyframes");
            if(keyframes.length()<4||keyframes.length()>24)throw invalid();
            for(int i=0;i<keyframes.length();i++){
                JSONObject item=keyframes.getJSONObject(i);
                double altitude=item.getDouble("altitude");
                if(Double.isNaN(altitude)||altitude< -90||altitude>90||!(item.get("rising") instanceof Boolean))throw invalid();
                (item.getBoolean("rising")?group.morning:group.evening)
                    .add(new Anchor(altitude,frame(item.getString("file"),files)));
            }
            sortAnchors(group.morning);
            sortAnchors(group.evening);
            if(!group.morning.get(0).file.equals(group.evening.get(0).file)
                ||!group.morning.get(group.morning.size()-1).file.equals(group.evening.get(group.evening.size()-1).file))throw invalid();
            groups.put(key,group);
        }
        for(Iterator<String> keys=aliases.keys();keys.hasNext();){
            String key=keys.next(),group=aliases.getString(key);
            if(!groups.containsKey(group))throw invalid();
            mapping.put(key,group);
        }
        for(String key:REQUIRED)if(!mapping.containsKey(key))throw invalid();
    }

    public static StaticWeatherPack read(InputStream input,String version,Set<String> files)throws IOException{
        try{
            String json=new String(ComponentFiles.read(input,MAX_INDEX_BYTES),Charset.forName("UTF-8"));
            return new StaticWeatherPack(new JSONObject(json),version,files);
        }catch(JSONException error){throw new IOException("静态天气图包索引无效",error);}
    }

    public Frames frames(String condition,double altitude,boolean rising,boolean followDayNight){
        return frames(condition,altitude,rising,followDayNight,0);
    }

    public Frames frames(String condition,double altitude,boolean rising,boolean followDayNight,long utc){
        String key=mapping.containsKey(condition)?mapping.get(condition):mapping.get("cloudy");
        Group group=groups.get(key);
        if(!followDayNight||Double.isNaN(altitude))return single(key,group.daylight(utc));
        List<Anchor> anchors=rising?group.morning:group.evening;
        // Keep dawn and dusk on the matching default composition until the sky is fully lit.
        Anchor daylight=anchors.get(anchors.size()-1);
        if(altitude>=daylight.altitude&&daylight.file.equals(group.day))return single(key,group.daylight(utc));
        Anchor previous=anchors.get(0);
        if(altitude<=previous.altitude)return single(key,previous.file);
        for(int i=1;i<anchors.size();i++){
            Anchor next=anchors.get(i);
            if(altitude==next.altitude)return single(key,next.file);
            if(altitude<next.altitude){
                if(previous.file.equals(next.file))return single(key,next.file);
                double u=(altitude-previous.altitude)/(next.altitude-previous.altitude);
                return new Frames(key,previous.file,next.file,(float)(u*u*(3-2*u)));
            }
            previous=next;
        }
        return single(key,previous.file);
    }

    private static Frames single(String group,String file){return new Frames(group,file,file,0f);}

    private static void sortAnchors(List<Anchor> anchors)throws IOException{
        if(anchors.size()<2)throw invalid();
        Collections.sort(anchors,Comparator.comparingDouble(anchor->anchor.altitude));
        for(int i=1;i<anchors.size();i++)if(anchors.get(i-1).altitude==anchors.get(i).altitude)throw invalid();
    }

    private static String frame(String name,Set<String> files)throws IOException{
        if(!name.endsWith(".jpg")||!files.contains(name)||!ComponentManifest.staticWeatherFile(name))throw invalid();
        return name;
    }

    private static IOException invalid(){return new IOException("静态天气图包索引无效");}
}
