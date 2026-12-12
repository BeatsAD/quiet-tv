package home.quiet.tv;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A pair of consecutive civil days at the forecast location, independent of the TV time zone. */
final class WeatherForecast {
    final long fetchedAt,dayStart,dayEnd;
    final Day today,tomorrow;

    static final class Day {
        final String condition,icon;
        final int low,high;
        Day(String text,String icon,double low,double high)throws JSONException{
            this.condition=text.trim();
            if(condition.isEmpty()||condition.length()>64||"null".equals(condition)||!(low>=-100&&high<=80&&high>=low))
                throw new JSONException("Invalid daily forecast");
            this.icon=icon;
            this.low=(int)Math.round(low);
            this.high=(int)Math.round(high);
        }
        Day(JSONObject data)throws JSONException{
            this(data.getString("condition"),data.getString("icon"),data.getDouble("low"),data.getDouble("high"));
        }
        String range(){return low+" – "+high+"°C";}
        JSONObject json()throws JSONException{
            return new JSONObject().put("condition",condition).put("icon",icon).put("low",low).put("high",high);
        }
    }

    static String source(String provider){return "openmeteo".equals(provider)?"Open-Meteo":"UAPI";}
    private WeatherForecast(long fetchedAt,long start,long end,Day today,Day tomorrow){
        this.fetchedAt=fetchedAt;dayStart=start;dayEnd=end;this.today=today;this.tomorrow=tomorrow;
    }
    boolean usable(long now){
        return dayStart<=now&&now<dayEnd&&now>=fetchedAt&&now-fetchedAt<WeatherData.EXPIRE_MS;
    }
    JSONObject json()throws JSONException{
        return new JSONObject().put("fetchedAt",fetchedAt).put("start",dayStart).put("end",dayEnd)
            .put("today",today.json()).put("tomorrow",tomorrow.json());
    }
    static WeatherForecast read(JSONObject json)throws JSONException{
        return new WeatherForecast(json.getLong("fetchedAt"),json.getLong("start"),json.getLong("end"),
            new Day(json.getJSONObject("today")),new Day(json.getJSONObject("tomorrow")));
    }

    static WeatherForecast parse(JSONObject response,boolean meteo,boolean chinese,long now)throws JSONException{
        TimeZone zone=TimeZone.getTimeZone(meteo?response.getString("timezone"):"Asia/Shanghai");
        Calendar calendar=Calendar.getInstance(zone,Locale.US);
        calendar.setTimeInMillis(now);
        calendar.set(Calendar.HOUR_OF_DAY,0);calendar.set(Calendar.MINUTE,0);
        calendar.set(Calendar.SECOND,0);calendar.set(Calendar.MILLISECOND,0);
        long start=calendar.getTimeInMillis();
        SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd",Locale.US);
        format.setTimeZone(zone);
        String first=format.format(calendar.getTime());
        calendar.add(Calendar.DAY_OF_MONTH,1);
        String second=format.format(calendar.getTime());
        Day today,tomorrow;
        if(meteo){
            JSONObject daily=response.getJSONObject("daily"),units=response.getJSONObject("daily_units");
            if(!"°C".equals(units.getString("temperature_2m_min"))||!"°C".equals(units.getString("temperature_2m_max")))
                throw new JSONException("Unexpected forecast units");
            today=meteoDay(daily,0,first,chinese);tomorrow=meteoDay(daily,1,second,chinese);
        }else{
            JSONArray days=response.getJSONArray("forecast");
            today=uapiDay(days.getJSONObject(0),first);tomorrow=uapiDay(days.getJSONObject(1),second);
        }
        return new WeatherForecast(now,start,calendar.getTimeInMillis(),today,tomorrow);
    }
    private static Day meteoDay(JSONObject data,int index,String date,boolean chinese)throws JSONException{
        if(!date.equals(data.getJSONArray("time").getString(index)))throw new JSONException("Forecast date mismatch");
        String[] label=WeatherClient.meteoCondition(data.getJSONArray("weather_code").getInt(index),true,chinese);
        return new Day(label[0],label[1],data.getJSONArray("temperature_2m_min").getDouble(index),
            data.getJSONArray("temperature_2m_max").getDouble(index));
    }
    private static Day uapiDay(JSONObject day,String date)throws JSONException{
        if(!date.equals(day.getString("date")))throw new JSONException("Forecast date mismatch");
        String text=day.getString("weather_day");
        String key=WeatherWallpaperScene.core(WeatherWallpaperScene.condition("uapi",-1,text,"999"));
        String icon;
        switch(key){
            case "sunny":icon="100";break;
            case "storm":case "hail":icon="302";break;
            case "lightRain":case "rain":case "heavyRain":case "torrentialRain":icon="305";break;
            case "flurries":case "snow":case "heavySnow":case "blizzard":case "wintryMix":icon="401";break;
            case "fog":icon="501";break;
            default:icon="101";
        }
        return new Day(text,icon,day.getDouble("temp_min"),day.getDouble("temp_max"));
    }
}
