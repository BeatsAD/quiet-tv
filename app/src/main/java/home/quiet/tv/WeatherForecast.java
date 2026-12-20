package home.quiet.tv;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.ArrayList;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Consecutive civil days at the forecast location, independent of the TV time zone. */
final class WeatherForecast {
    final long fetchedAt,dayStart,dayEnd;
    final Day[] days;
    final int firstWeekday;
    final boolean legacy;
    private static final String[] WEEK={"周日","周一","周二","周三","周四","周五","周六"};
    private static final String[] WEEK_EN={"Sun","Mon","Tue","Wed","Thu","Fri","Sat"};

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
    private WeatherForecast(long fetchedAt,long start,long end,Day[] days,int firstWeekday,boolean legacy){
        this.fetchedAt=fetchedAt;dayStart=start;dayEnd=end;this.days=days;this.firstWeekday=firstWeekday;this.legacy=legacy;
    }
    String label(int index,boolean chinese){
        if(index==0)return chinese?"今天":"Today";
        if(index==1)return chinese?"明天":"Tomorrow";
        return (chinese?WEEK:WEEK_EN)[(firstWeekday+index)%7];
    }
    boolean usable(long now){
        return dayStart<=now&&now<dayEnd&&now>=fetchedAt&&now-fetchedAt<WeatherData.EXPIRE_MS;
    }
    JSONObject json()throws JSONException{
        JSONArray entries=new JSONArray();
        for(int i=0;i<days.length;i++)entries.put(days[i].json().put("label",label(i,true)));
        JSONObject result=new JSONObject().put("fetchedAt",fetchedAt).put("start",dayStart).put("end",dayEnd)
            .put("firstWeekday",firstWeekday).put("days",entries).put("today",entries.get(0));
        if(days.length>1)result.put("tomorrow",entries.get(1));
        return result;
    }
    static WeatherForecast read(JSONObject json)throws JSONException{
        boolean legacy=!json.has("days");
        JSONArray entries=legacy?new JSONArray().put(json.getJSONObject("today")).put(json.getJSONObject("tomorrow")):json.getJSONArray("days");
        int weekday=legacy?0:json.getInt("firstWeekday");
        if(weekday<0||weekday>6||entries.length()<1||entries.length()>7)throw new JSONException("Invalid forecast days");
        Day[] days=new Day[entries.length()];
        for(int i=0;i<days.length;i++)days[i]=new Day(entries.getJSONObject(i));
        return new WeatherForecast(json.getLong("fetchedAt"),json.getLong("start"),json.getLong("end"),days,weekday,legacy);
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
        int weekday=calendar.get(Calendar.DAY_OF_WEEK)-Calendar.SUNDAY;
        JSONObject daily=meteo?response.getJSONObject("daily"):null;
        JSONArray entries=meteo?daily.getJSONArray("time"):response.getJSONArray("forecast");
        if(meteo){
            JSONObject units=response.getJSONObject("daily_units");
            if(!"°C".equals(units.getString("temperature_2m_min"))||!"°C".equals(units.getString("temperature_2m_max")))
                throw new JSONException("Unexpected forecast units");
        }
        long end=0;
        ArrayList<Day> days=new ArrayList<>();
        for(int i=0;i<Math.min(7,entries.length());i++){
            String date=format.format(calendar.getTime());
            try{days.add(meteo?meteoDay(daily,i,date,chinese):uapiDay(entries.getJSONObject(i),date));}
            catch(JSONException invalid){if(i==0)throw invalid;break;}
            calendar.add(Calendar.DAY_OF_MONTH,1);
            if(i==0)end=calendar.getTimeInMillis();
        }
        if(days.isEmpty())throw new JSONException("Empty forecast");
        return new WeatherForecast(now,start,end,days.toArray(new Day[0]),weekday,false);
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
