package home.quiet.tv;

import org.json.JSONException;
import org.json.JSONObject;

/** Optional observations, in explicit SI units. NaN means unknown; zero is real data. */
final class WeatherAtmosphere {
    static final WeatherAtmosphere EMPTY=new WeatherAtmosphere(new JSONObject());
    final String condition;
    final double humidity,cloudCover,windSpeed,windFrom,gust,precipitation,windHeightMetres;
    final int precipitationSeconds;
    WeatherAtmosphere(JSONObject json){this(json,"");}
    WeatherAtmosphere(JSONObject json,String condition){
        this.condition=condition;
        humidity=number(json,"relativeHumidity",0,1);
        windHeightMetres=number(json,"windHeightMetres",0,500);cloudCover=number(json,"cloudCover",0,1);windSpeed=number(json,"windSpeedMs",0,100);
        double direction=number(json,"windFromDegrees",0,360);windFrom=direction==360?0:direction;
        gust=number(json,"windGustMs",0,150);precipitation=number(json,"precipitationMm",0,500);
        double interval=number(json,"precipitationSeconds",1,86400);precipitationSeconds=Double.isNaN(interval)?0:(int)interval;
    }
    static double number(JSONObject json,String key,double min,double max){double n=json.optDouble(key,Double.NaN);return Double.isNaN(n)||Double.isInfinite(n)||n<min||n>max?Double.NaN:n;}
    double rainPerHour(){return precipitationSeconds==0?Double.NaN:precipitation*3600/precipitationSeconds;}
    void write(JSONObject json)throws JSONException{
        put(json,"relativeHumidity",humidity);put(json,"windHeightMetres",windHeightMetres);put(json,"cloudCover",cloudCover);put(json,"windSpeedMs",windSpeed);put(json,"windFromDegrees",windFrom);put(json,"windGustMs",gust);
        if(precipitationSeconds>0&&!Double.isNaN(precipitation)){json.put("precipitationMm",precipitation).put("precipitationSeconds",precipitationSeconds);}
    }
    private static void put(JSONObject json,String key,double n)throws JSONException{if(!Double.isNaN(n))json.put(key,n);}
    static WeatherAtmosphere openMeteo(JSONObject current,JSONObject units)throws JSONException{
        JSONObject data=new JSONObject().put("windHeightMetres",10);
        if("%".equals(units.optString("relative_humidity_2m")))put(data,"relativeHumidity",number(current,"relative_humidity_2m",0,100)/100);
        if("%".equals(units.optString("cloud_cover")))put(data,"cloudCover",number(current,"cloud_cover",0,100)/100);
        if("m/s".equals(units.optString("wind_speed_10m")))put(data,"windSpeedMs",number(current,"wind_speed_10m",0,100));
        if("°".equals(units.optString("wind_direction_10m")))put(data,"windFromDegrees",number(current,"wind_direction_10m",0,360));
        if("m/s".equals(units.optString("wind_gusts_10m")))put(data,"windGustMs",number(current,"wind_gusts_10m",0,150));
        if("mm".equals(units.optString("precipitation"))&&"seconds".equals(units.optString("interval"))){put(data,"precipitationMm",number(current,"precipitation",0,500));put(data,"precipitationSeconds",number(current,"interval",1,86400));}
        return new WeatherAtmosphere(data);
    }
    static WeatherAtmosphere openWeather(JSONObject response)throws JSONException{
        JSONObject data=new JSONObject(),wind=response.optJSONObject("wind"),clouds=response.optJSONObject("clouds");
        if(wind!=null){put(data,"windSpeedMs",number(wind,"speed",0,100));put(data,"windFromDegrees",number(wind,"deg",0,360));put(data,"windGustMs",number(wind,"gust",0,150));}
        JSONObject main=response.optJSONObject("main");
        if(main!=null)put(data,"relativeHumidity",number(main,"humidity",0,100)/100);
        if(clouds!=null)put(data,"cloudCover",number(clouds,"all",0,100)/100);
        // This provider documents 1h amounts in mm. Missing precipitation stays unknown.
        JSONObject rain=response.optJSONObject("rain"),snow=response.optJSONObject("snow");
        double r=rain==null?Double.NaN:number(rain,"1h",0,500),s=snow==null?Double.NaN:number(snow,"1h",0,500);
        if(!Double.isNaN(r)||!Double.isNaN(s))data.put("precipitationMm",(Double.isNaN(r)?0:r)+(Double.isNaN(s)?0:s)).put("precipitationSeconds",3600);
        return new WeatherAtmosphere(data);
    }
    private static double metres(JSONObject speed){
        return speed!=null&&"m/s".equals(speed.optString("unit"))?number(speed,"value",0,150):Double.NaN;
    }
    static WeatherAtmosphere qweather(JSONObject response)throws JSONException{
        JSONObject data=new JSONObject(),wind=response.optJSONObject("wind");
        if(wind!=null){
            put(data,"windSpeedMs",metres(wind.optJSONObject("speed")));
            JSONObject direction=wind.optJSONObject("direction");
            if(direction!=null)put(data,"windFromDegrees",number(direction,"degree",0,360));
        }
        put(data,"relativeHumidity",number(response,"humidity",0,1));
        put(data,"cloudCover",number(response,"cloudCover",0,1));
        put(data,"windGustMs",metres(response.optJSONObject("windGust")));
        return new WeatherAtmosphere(data);
    }
    static WeatherAtmosphere uapi(JSONObject response)throws JSONException{
        // UAPI currently exposes compass text and Beaufort class, not measured m/s.
        String[] names={"北风","东北风","东风","东南风","南风","西南风","西风","西北风"};
        JSONObject data=new JSONObject();for(int i=0;i<names.length;i++)if(names[i].equals(response.optString("wind_direction")))data.put("windFromDegrees",i*45);
        put(data,"relativeHumidity",number(response,"humidity",0,100)/100);
        // UAPI gives a force class. Use its representative speed only for animation.
        String force=response.optString("wind_power").trim();
        double[] metres={0,0.9,2.4,4.4,6.7,9.4,12.3,15.5,18.9,22.6,26.4,30.5,33};
        if("微风".equals(force))data.put("windSpeedMs",2.4);
        else if("无风".equals(force))data.put("windSpeedMs",0);
        else if(force.matches("[0-9]{1,2}([~-][0-9]{1,2})?级?")){
            String[] range=force.replace("级","").split("[~-]");
            int lo=Integer.parseInt(range[0]),hi=Integer.parseInt(range[range.length-1]);
            if(lo<=hi&&hi<metres.length)data.put("windSpeedMs",(metres[lo]+metres[hi])*.5);
        }
        return new WeatherAtmosphere(data);
    }
}
