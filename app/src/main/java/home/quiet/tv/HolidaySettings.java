package home.quiet.tv;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** TV-owned configuration and durable playback identity, independent of the desktop backup whitelist. */
final class HolidaySettings {
    static final Object LOCK=new Object();
    static final int DEFAULT_MINUTE=19*60;
    private static final int MAX_CUSTOM=64;
    private static final String CONFIG="configuration", PLAYED="played";
    private final SharedPreferences prefs;

    HolidaySettings(Context context){prefs=context.getApplicationContext().getSharedPreferences("holiday-greetings",Context.MODE_PRIVATE);}

    static final class Greeting {
        final String text,wish;
        final HolidayTheme theme;
        Greeting(String text,String wish,HolidayTheme theme){this.text=text;this.wish=wish;this.theme=theme;}
    }

    static final class Event {
        final String id,name,message;
        final HolidayTheme theme;
        final boolean enabled,lunar,leap,annual;
        final int year,month,day,minute;
        final LocalDate first;

        Event(String id,String name,String message,HolidayTheme theme,boolean enabled,boolean lunar,boolean leap,
              boolean annual,int year,int month,int day,int minute,LocalDate first){
            this.id=id;this.name=name;this.message=message;this.theme=theme;this.enabled=enabled;
            this.lunar=lunar;this.leap=leap;this.annual=annual;this.year=year;this.month=month;this.day=day;
            this.minute=minute;this.first=first;
        }

        static Event read(JSONObject json,String id,LocalDate first)throws JSONException{
            String name=text(requireString(json,"name"),24,true);
            String wish=text(requireString(json,"message"),64,false);
            HolidayTheme theme=HolidayTheme.custom(requireString(json,"theme"));
            boolean enabled=requireBoolean(json.opt("enabled")),lunar=requireBoolean(json.opt("lunar"));
            boolean annual=requireBoolean(json.opt("annual")),leap=requireBoolean(json.opt("leap"))&&lunar;
            int year=annual?0:number(json.opt("year"),1901,9999);
            int month=number(json.opt("month"),1,12),day=number(json.opt("day"),1,lunar?30:31);
            int minute=number(json.opt("minute"),0,1439);
            if(!lunar)HolidayCalendar.gregorian(annual?2000:year,month,day,false);
            if(lunar&&!annual&&LunarDate.resolve(year,month,day,leap,false)==null)
                throw new IllegalArgumentException("此农历日期不存在");
            return new Event(id,name,wish,theme,enabled,lunar,leap,annual,year,month,day,minute,first);
        }

        JSONObject json()throws JSONException{
            JSONObject body=new JSONObject().put("id",id).put("name",name).put("message",message).put("theme",theme.id)
                .put("enabled",enabled).put("lunar",lunar).put("leap",leap).put("annual",annual)
                .put("year",year).put("month",month).put("day",day).put("minute",minute);
            if(first!=null)body.put("first",first.toString());
            return body;
        }

        Greeting greeting(boolean chinese){return theme.customGreeting(message.isEmpty()?name:message,chinese);}

        boolean sameSchedule(Event other){
            return other!=null&&lunar==other.lunar&&leap==other.leap&&annual==other.annual
                &&year==other.year&&month==other.month&&day==other.day&&minute==other.minute;
        }

        LocalDate date(int requestedYear){
            if(!annual&&year!=requestedYear)return null;
            return lunar?LunarDate.resolve(requestedYear,month,day,leap,annual)
                :HolidayCalendar.gregorian(requestedYear,month,day,annual);
        }

        LocalDate next(LocalDate from){
            LocalDate lower=first!=null&&first.isAfter(from)?first:from;
            int start=annual?(lunar?Math.max(1901,lower.getYear()-1):lower.getYear()):year;
            int end=!annual?year:lunar?(leap?2100:Math.min(2100,lower.getYear()+1)):Math.min(9999,lower.getYear()+1);
            for(int y=start;y<=end;y++){
                LocalDate date=date(y);
                if(date!=null&&!date.isBefore(lower))return date;
            }
            return null;
        }
    }

    static final class Occurrence {
        final String id,name;
        final LocalDate date;
        final int minute;
        final Greeting greeting;
        final boolean custom;
        Occurrence(String id,String name,LocalDate date,int minute,Greeting greeting,boolean custom){
            this.id=id;this.name=name;this.date=date;this.minute=minute;this.greeting=greeting;this.custom=custom;
        }
        String key(){return id+"/"+date;}
        JSONObject json()throws JSONException{return new JSONObject().put("id",id).put("name",name).put("theme",greeting.theme==null?"":greeting.theme.id).put("title",greeting.text).put("wish",greeting.wish).put("date",date.toString()).put("minute",minute);}
    }

    static final class Snapshot {
        final boolean enabled,simple,southern;
        final int minute;
        final long revision;
        final List<Event> events;
        final Set<String> played;
        private final JSONObject saved,flags;

        Snapshot(JSONObject saved,Set<String> played)throws JSONException{
            this.saved=saved;this.played=played;
            enabled=saved.optBoolean("enabled",false);
            simple=saved.optBoolean("simple",false);southern=saved.optBoolean("southern",false);
            minute=saved.optInt("minute",DEFAULT_MINUTE);revision=saved.optLong("revision",0);
            JSONObject choices=saved.optJSONObject("builtin");
            flags=choices!=null?choices:new JSONObject();
            JSONArray list=saved.optJSONArray("events");
            List<Event> entries=new ArrayList<>();
            if(list!=null)for(int i=0;i<list.length();i++){
                JSONObject event=list.getJSONObject(i);
                String first=event.optString("first","");
                entries.add(Event.read(event,event.getString("id"),first.isEmpty()?null:LocalDate.parse(first)));
            }
            events=Collections.unmodifiableList(entries);
        }

        boolean enabled(HolidayCalendar.Builtin item){
            boolean existingEve=item==HolidayCalendar.Builtin.EVE&&revision>0&&!saved.has("silentVersion");
            return flags.optBoolean(item.id,item.defaultEnabled||existingEve);
        }
        boolean visible(HolidayCalendar.Builtin item){return item.theme!=null||flags.has(item.id)||enabled(item);}
        Event event(String id){for(Event event:events)if(event.id.equals(id))return event;return null;}
        Greeting greeting(String id,boolean chinese){
            Event custom=event(id);
            if(custom!=null)return custom.greeting(chinese);
            if(id.equals("birthday")||id.equals("wedding"))return HolidayTheme.custom(id).sample(chinese);
            HolidayCalendar.Builtin item=HolidayCalendar.Builtin.find(id);
            if(item==null)throw new IllegalArgumentException("节日已不存在");
            return item.greeting(chinese);
        }

        private Occurrence builtin(HolidayCalendar.Builtin item,LocalDate from,boolean chinese){
            int year=from.getYear();
            for(int y=year-1;y<=year+1;y++){
                if(y<1||y>9999)continue;
                LocalDate date=item.date(y,southern);
                if(date!=null&&!date.isBefore(from))
                    return new Occurrence(item.id,item.name(chinese),date,minute,item.greeting(chinese),false);
            }
            return null;
        }

        private Occurrence custom(Event event,LocalDate from,boolean chinese){
            LocalDate date=event.next(from);
            return date==null?null:new Occurrence(event.id,event.name,date,event.minute,event.greeting(chinese),true);
        }

        List<Occurrence> due(LocalDateTime now,boolean chinese){
            List<Occurrence> result=new ArrayList<>();
            if(!enabled)return result;
            LocalDate day=now.toLocalDate();
            int clock=minute(now);
            for(Event event:events)if(event.enabled&&event.minute<=clock)addDue(result,custom(event,day,chinese),day);
            if(minute<=clock)for(HolidayCalendar.Builtin item:HolidayCalendar.Builtin.values())
                if(enabled(item))addDue(result,builtin(item,day,chinese),day);
            result.sort(Comparator.comparing((Occurrence a)->!a.custom).thenComparingInt(a->a.minute));
            return result;
        }

        private void addDue(List<Occurrence> result,Occurrence event,LocalDate today){
            if(event!=null&&event.date.equals(today)&&!played.contains(event.key()))result.add(event);
        }

        LocalDate nextCustomDate(Event event,LocalDate from){
            LocalDate date=event.next(from);
            while(date!=null&&played.contains(event.id+"/"+date))date=event.next(date.plusDays(1));
            return date;
        }

        Occurrence next(LocalDate today,boolean chinese){
            if(!enabled)return null;
            Occurrence nearest=null;
            for(Event event:events)if(event.enabled){
                LocalDate date=nextCustomDate(event,today);
                if(date!=null)nearest=earlier(nearest,new Occurrence(event.id,event.name,date,event.minute,event.greeting(chinese),true));
            }
            for(HolidayCalendar.Builtin item:HolidayCalendar.Builtin.values())if(enabled(item)){
                Occurrence candidate=builtin(item,today,chinese);
                while(candidate!=null&&played.contains(candidate.key()))candidate=builtin(item,candidate.date.plusDays(1),chinese);
                nearest=earlier(nearest,candidate);
            }
            return nearest;
        }

        private static Occurrence earlier(Occurrence a,Occurrence b){
            if(b==null)return a;
            if(a==null||b.date.isBefore(a.date)||b.date.equals(a.date)&&b.minute<a.minute)return b;
            return a;
        }

        JSONObject phone(LocalDate today,boolean chinese)throws JSONException{
            JSONArray custom=new JSONArray(),builtin=new JSONArray();
            for(Event item:events){
                LocalDate date=nextCustomDate(item,today);
                custom.put(item.json().put("date",date==null?"":date.toString()).put("playedToday",played.contains(item.id+"/"+today)));
            }
            for(HolidayCalendar.Builtin item:HolidayCalendar.Builtin.values()){
                if(!visible(item))continue;
                Occurrence next=builtin(item,today,chinese);
                builtin.put(new JSONObject().put("id",item.id).put("name",item.name(chinese))
                    .put("international",item.international).put("enabled",enabled(item))
                    .put("rule",item.description(chinese,southern)).put("date",next==null?"":next.date.toString()));
            }
            Occurrence next=next(today,chinese);
            return new JSONObject().put("enabled",enabled).put("simple",simple).put("minute",minute)
                .put("southern",southern).put("revision",revision).put("today",today.toString()).put("events",custom)
                .put("builtin",builtin).put("next",next==null?JSONObject.NULL:next.json());
        }
    }

    Snapshot read()throws IOException{
        synchronized(LOCK){
            try{return new Snapshot(new JSONObject(prefs.getString(CONFIG,"{}")),new HashSet<>(prefs.getStringSet(PLAYED,Collections.emptySet())));}
            catch(JSONException|IllegalArgumentException|DateTimeException e){throw new IOException("节日配置无法读取",e);}
        }
    }

    Snapshot change(long expected,String field,Object value,LocalDateTime now)throws IOException{
        synchronized(LOCK){
            Snapshot current=read();
            if(expected!=current.revision)throw new PhoneSettingsServer.Conflict();
            try{
                JSONObject saved=current.saved;
                if(!saved.has("silentVersion")){
                    if(current.enabled(HolidayCalendar.Builtin.EVE))
                        saved.put("builtin",current.flags.put("eve",true));
                    saved.put("silentVersion",1);
                }
                switch(field){
                    case "enabled":case "simple":saved.put(field,requireBoolean(value));break;
                    case "minute":saved.put(field,number(value,0,1439));break;
                    case "builtin":{
                        JSONObject request=object(value);
                        HolidayCalendar.Builtin item=HolidayCalendar.Builtin.find(requireString(request,"id"));
                        if(item==null)throw new IllegalArgumentException("此节日不可用");
                        boolean enabled=requireBoolean(request.opt("enabled"));
                        if(item==HolidayCalendar.Builtin.SMALL_YEAR&&enabled)
                            saved.put("southern",requireBoolean(request.opt("southern")));
                        saved.put("builtin",current.flags.put(item.id,enabled));
                        break;
                    }
                    case "save":{
                        JSONObject form=object(value);
                        if(form.has("editRevision")&&form.optLong("editRevision",-1)!=current.revision)
                            throw new PhoneSettingsServer.Conflict();
                        save(current,form,now);
                        break;
                    }
                    case "delete":{
                        if(!(value instanceof String)||current.event((String)value)==null)throw new IllegalArgumentException("此节日已不存在");
                        JSONArray changed=new JSONArray();
                        for(Event event:current.events)if(!event.id.equals(value))changed.put(event.json());
                        saved.put("events",changed);
                        break;
                    }
                    default:throw new IllegalArgumentException("此设置不可用");
                }
                saved.put("revision",current.revision+1);
                if(!prefs.edit().putString(CONFIG,saved.toString()).commit())throw new IOException("节日设置未保存");
                return new Snapshot(saved,current.played);
            }catch(JSONException|DateTimeException e){throw new IllegalArgumentException("日期或设置无效",e);}
        }
    }

    private static void save(Snapshot current,JSONObject input,LocalDateTime now)throws JSONException{
        String id=requireString(input,"id");
        Event previous=id.isEmpty()?null:current.event(id);
        if(previous==null&&!id.isEmpty())throw new IllegalArgumentException("此节日已不存在");
        if(previous==null&&current.events.size()>=MAX_CUSTOM)throw new IllegalArgumentException("最多保存 64 个专属节日");
        if(previous==null)id="custom-"+UUID.randomUUID();
        Event incoming=Event.read(input,id,null);
        LocalDate today=now.toLocalDate();
        LocalDate first=previous==null?null:previous.first;
        if(!incoming.sameSchedule(previous)){
            LocalDate next=incoming.next(today);
            if(next==null||!incoming.annual&&next.equals(today)&&incoming.minute<minute(now))
                throw new IllegalArgumentException("播放时间已过去，请选择将来的时间");
            if(incoming.annual&&next.equals(today)&&incoming.minute<minute(now)){
                first=today.plusDays(1);
                if(incoming.next(first)==null)throw new IllegalArgumentException("暂无可播放日期");
            }
            else first=null;
        }
        JSONObject saved=incoming.json();
        if(first!=null)saved.put("first",first.toString());
        JSONArray changed=new JSONArray();
        for(Event event:current.events)changed.put(event==previous?saved:event.json());
        if(previous==null)changed.put(saved);
        current.saved.put("events",changed);
    }

    boolean claim(Occurrence event,long revision)throws IOException{
        synchronized(LOCK){
            Snapshot current=read();
            if(!current.enabled||current.revision!=revision||current.played.contains(event.key()))return false;
            Set<String> history=new HashSet<>(current.played);
            history.add(event.key());
            if(!prefs.edit().putStringSet(PLAYED,history).commit())throw new IOException("节日播放记录未保存");
            return true;
        }
    }

    void unclaim(Occurrence event){
        synchronized(LOCK){
            Set<String> history=new HashSet<>(prefs.getStringSet(PLAYED,Collections.emptySet()));
            if(history.remove(event.key()))prefs.edit().putStringSet(PLAYED,history).commit();
        }
    }

    static LocalDate draftDate(JSONObject form,LocalDateTime now)throws JSONException{
        JSONObject input=new JSONObject(form.toString()).put("name","Date").put("message","")
            .put("theme",HolidayTheme.BIRTHDAY.id).put("enabled",true);
        Event draft=Event.read(input,"",null);
        LocalDate today=now.toLocalDate(),date=draft.next(today);
        if(date!=null&&date.equals(today)&&draft.minute<minute(now))date=draft.next(today.plusDays(1));
        return date;
    }

    static Greeting draft(JSONObject form,boolean chinese){
        String name=text(requireString(form,"name"),24,true);
        String wish=text(requireString(form,"message"),64,false);
        return HolidayTheme.custom(requireString(form,"theme")).customGreeting(wish.isEmpty()?name:wish,chinese);
    }

    private static JSONObject object(Object value){
        if(!(value instanceof JSONObject))throw new IllegalArgumentException("设置内容无效");
        return (JSONObject)value;
    }
    private static String requireString(JSONObject object,String key){
        Object value=object.opt(key);
        if(!(value instanceof String))throw new IllegalArgumentException("设置内容无效");
        return (String)value;
    }
    private static String text(String value,int max,boolean nonEmpty){
        String text=value.trim().replaceAll("[\\r\\n\\t]+"," ");
        if(text.codePointCount(0,text.length())>max||nonEmpty&&text.isEmpty())
            throw new IllegalArgumentException(nonEmpty?"请输入节日名称，最多 24 个字符":"祝福语最多 64 个字符");
        return text;
    }
    private static boolean requireBoolean(Object value){
        if(!(value instanceof Boolean))throw new IllegalArgumentException("设置内容无效");
        return (Boolean)value;
    }
    private static int number(Object value,int min,int max){
        if(!(value instanceof Number))throw new IllegalArgumentException("请输入有效数字");
        int n=((Number)value).intValue();
        if(n<min||n>max||((Number)value).doubleValue()!=n)throw new IllegalArgumentException("日期或时间超出范围");
        return n;
    }
    static int minute(LocalDateTime now){return now.getHour()*60+now.getMinute();}
    static String time(int minute){return String.format(Locale.ROOT,"%02d:%02d",minute/60,minute%60);}
    static String date(LocalDate day,boolean chinese){return chinese?day.getMonthValue()+"月"+day.getDayOfMonth()+"日":day.toString();}
}
