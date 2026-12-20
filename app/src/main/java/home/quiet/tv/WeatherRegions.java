package home.quiet.tv;

import java.io.*;
import java.util.*;
import org.json.*;

/** Independent, bundled administrative data; never caches QWeather GeoAPI responses. */
final class WeatherRegions {
    private static final java.util.regex.Pattern ADCODE=java.util.regex.Pattern.compile("[0-9]{6}");
    private static WeatherRegions bundled;
    static synchronized WeatherRegions load(android.content.Context context){
        if(bundled==null)try(InputStream input=context.getAssets().open("weather/regions.json");InputStream places=context.getAssets().open("weather/places.json")){bundled=new WeatherRegions(input);bundled.addPlaces(places);}
        catch(IOException|JSONException e){throw new IllegalStateException("Invalid bundled weather regions",e);}
        return bundled;
    }
    static final class Region {
        final String code,name,province,city,parent;
        final int level;
        final double latitude,longitude;
        final String adcode,aliases;
        private String searchPath,searchName;
        Region(String code,String name,String province,String city,String parent,int level){
            this(code,name,province,city,parent,level,Double.NaN,Double.NaN,ADCODE.matcher(code).matches()?code:"","");
        }
        Region(String code,String name,String province,String city,String parent,int level,double latitude,double longitude,String adcode,String aliases){
            this.code=code;this.name=name;this.province=province;this.city=city;this.parent=parent;this.level=level;
            this.latitude=latitude;this.longitude=longitude;this.adcode=adcode;this.aliases=aliases;
        }
        private String path(){
            if(searchPath==null)searchPath=fold(province+city+name+aliases)+" "+code;
            return searchPath;
        }
        boolean located(){return coordinates(latitude,longitude);}
        Region at(double lat,double lon){return new Region(code,name,province,city,parent,level,lat,lon,adcode,aliases);}
        String area(){return province+(city.isEmpty()||city.equals(province)||city.equals(name)?"":"  "+city);}
        String label(){return name+(area().isEmpty()||area().equals(name)?"":"  "+area());}
    }
    private final List<Region> all=new ArrayList<>();
    private final Map<String,Region> byCode=new HashMap<>();
    WeatherRegions(InputStream input)throws IOException,JSONException{
        JSONArray provinces=new JSONArray(Charsets.readUtf8(input));
        for(int p=0;p<provinces.length();p++){
            JSONObject province=provinces.getJSONObject(p);String provinceName=province.getString("name"),provinceCode=province.getString("code")+"0000";
            add(new Region(provinceCode,provinceName,provinceName,"","",0));
            JSONArray cities=province.getJSONArray("children");
            for(int c=0;c<cities.length();c++){
                JSONObject city=cities.getJSONObject(c);String cityName=city.getString("name"),cityCode=city.getString("code")+"00";
                // Municipalities and province-administered counties have a synthetic middle level.
                if(cityName.equals("市辖区")||cityName.equals("县"))cityName=provinceName;
                add(new Region(cityCode,cityName,provinceName,cityName,provinceCode,1));
                JSONArray districts=city.optJSONArray("children");if(districts==null)continue;
                for(int d=0;d<districts.length();d++){
                    JSONObject district=districts.getJSONObject(d);String code=district.getString("code");
                    if(code.length()==6)add(new Region(code,district.getString("name"),provinceName,cityName,cityCode,2));
                }
            }
        }
    }
    static boolean coordinates(double lat,double lon){return !Double.isNaN(lat)&&!Double.isInfinite(lat)&&!Double.isNaN(lon)&&!Double.isInfinite(lon)&&Math.abs(lat)<=90&&Math.abs(lon)<=180;}
    void addPlaces(InputStream input)throws IOException,JSONException{
        JSONArray places=new JSONArray(Charsets.readUtf8(input));
        for(int i=0;i<places.length();i++){
            JSONObject place=places.getJSONObject(i);Region city=find(place.getString("cityCode")),province=city==null?null:find(city.parent);
            if(city==null||province==null)throw new JSONException("Invalid weather place parent");
            double lat=place.getDouble("latitude"),lon=place.getDouble("longitude");if(!coordinates(lat,lon))throw new JSONException("Invalid place coordinates");
            Region region=new Region(place.getString("id"),place.getString("name"),province.name,city.name,city.code,2,lat,lon,"",place.getJSONArray("aliases").join(" ").replace("\"",""));add(region);
            JSONArray legacy=place.optJSONArray("legacyCodes");if(legacy!=null)for(int n=0;n<legacy.length();n++)byCode.put(legacy.getString(n),region);
        }
    }
    static Region readPlace(JSONObject json)throws JSONException{
        String code=json.getString("code"),name=json.getString("name"),adcode=json.optString("adcode","");
        if(code.length()>100||name.trim().isEmpty()||name.length()>120||(!adcode.isEmpty()&&!ADCODE.matcher(adcode).matches()))throw new JSONException("Invalid weather place");
        double lat=json.optDouble("latitude",Double.NaN),lon=json.optDouble("longitude",Double.NaN);
        if(json.has("latitude")||json.has("longitude")){if(!coordinates(lat,lon))throw new JSONException("Invalid place coordinates");}
        return new Region(code,name,json.optString("province",""),json.optString("city",""),json.optString("parent",""),json.optInt("level",2),lat,lon,adcode,"");
    }
    static JSONObject placeJson(Region region)throws JSONException{
        JSONObject json=new JSONObject().put("code",region.code).put("name",region.name).put("province",region.province).put("city",region.city).put("parent",region.parent).put("level",region.level).put("adcode",region.adcode);
        if(region.located())json.put("latitude",region.latitude).put("longitude",region.longitude);return json;
    }
    private final Map<String,List<Region>> byParent=new HashMap<>();
    private final Map<String,List<Region>> index=new LinkedHashMap<String,List<Region>>(64,0.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,List<Region>> entry){return size()>64;}
    };
    private void add(Region region){
        all.add(region);byCode.put(region.code,region);index.clear();
        List<Region> siblings=byParent.get(region.parent);
        if(siblings==null)byParent.put(region.parent,siblings=new ArrayList<>());
        siblings.add(region);
    }
    Region find(String code){return byCode.get(code);}
    List<Region> children(String parent){
        List<Region> rows=byParent.get(parent);
        return rows==null?new ArrayList<>():new ArrayList<>(rows);
    }
    // Index the final one or two characters of a term. Verify all words before ranking.
    private List<Region> candidates(String term){
        String suffix=term.substring(Math.max(0,term.length()-2));
        char ch=suffix.isEmpty()?0:suffix.charAt(suffix.length()-1);
        List<Region> rows=index.get(suffix);
        if(rows!=null)return rows;
        rows=new ArrayList<>();
        for(Region row:all)if(row.level!=0){
            // Folding can't introduce Han characters or decimal digits.
            if((ch>='\u4e00'&&ch<='\u9fff'||ch>='0'&&ch<='9')&&row.province.indexOf(ch)<0&&row.city.indexOf(ch)<0
                &&row.name.indexOf(ch)<0&&row.aliases.indexOf(ch)<0&&row.code.indexOf(ch)<0)continue;
            if(row.path().contains(suffix))rows.add(row);
        }
        index.put(suffix,rows);
        return rows;
    }
    synchronized List<Region> search(String query,int limit){
        if(query==null||limit<=0)return Collections.emptyList();
        String trimmed=query.trim();if(trimmed.isEmpty()||trimmed.length()>60)return Collections.emptyList();
        String key=fold(trimmed);if(key.isEmpty())return Collections.emptyList();String[] words=key.split("\\s+");
        List<Region> candidates=candidates(words.length==0?"":words[words.length-1]);
        List<Region> exact=new ArrayList<>(),partial=new ArrayList<>(),other=new ArrayList<>();
        next:for(Region row:candidates){
            for(String word:words)if(!row.path().contains(word))continue next;
            if(row.searchName==null)row.searchName=fold(row.name);
            List<Region> bucket=row.searchName.equals(key)?exact:row.name.contains(trimmed)?partial:other;
            if(bucket.size()<limit)bucket.add(row);
        }
        exact.addAll(partial);exact.addAll(other);
        return new ArrayList<>(exact.subList(0,Math.min(limit,exact.size())));
    }
    static String fold(String value){return value.toLowerCase(Locale.ROOT).replace("省","").replace("市","").replace("区","").replace("县","").replace("　"," ").trim();}
    static String administrativeName(String value){return value.replaceFirst("(特别行政区|维吾尔自治区|壮族自治区|回族自治区|自治区|省|市|区|县)$","");}
    JSONObject item(Region region)throws JSONException{
        Region city=region.level==2?find(region.parent):region;
        String cityCode=city==null?"":city.code,provinceCode=city==null?"":city.parent;
        return new JSONObject().put("code",region.code).put("name",region.name).put("area",region.area()).put("level",region.level)
            .put("provinceCode",region.level==0?region.code:provinceCode).put("cityCode",region.level==0?"":cityCode);
    }
    JSONArray items(List<Region> regions)throws JSONException{JSONArray result=new JSONArray();for(Region region:regions)result.put(item(region));return result;}
}
