package home.quiet.tv;

import org.json.JSONException;
import org.json.JSONObject;

/** A persistent screensaver composition, independent of the dated HOME greetings. */
final class SaverGreeting {
    static final String[] THEMES={"wedding","birthday","anniversary","custom"};
    static final String[] LABELS={"婚礼","生日","纪念日","自定义"};
    static final String[] ENGLISH={"Wedding","Birthday","Anniversary","Custom"};
    static final int TITLE_LIMIT=24, MESSAGE_LIMIT=64;
    static final SaverGreeting DEFAULT=new SaverGreeting(THEMES[0],"","");
    final String theme,title,message,artwork;
    final boolean sample;

    SaverGreeting(String theme,String title,String message){this(theme,title,message,"",message.isEmpty());}
    private SaverGreeting(String theme,String title,String message,String artwork,boolean sample){
        if(!artwork.isEmpty()&&!SaverLibraryCatalog.validId(artwork))throw new IllegalArgumentException("屏保编号无效");
        this.artwork=artwork;this.sample=sample;
        if(!java.util.Arrays.asList(THEMES).contains(theme))throw new IllegalArgumentException("请选择祝福场景");
        this.theme=theme;
        this.title=clean(title,TITLE_LIMIT);
        this.message=clean(message,MESSAGE_LIMIT);
    }
    private static String clean(String text,int limit){
        if(text.length()>limit)throw new IllegalArgumentException("祝福文字过长");
        return text.replaceAll("[\\p{Cntrl}\\u2028\\u2029]+"," ").trim();
    }
    String heading(boolean chinese){
        if(!title.isEmpty())return title;
        switch(theme){
            case "wedding":return chinese?"新婚快乐":"Just Married";
            case "birthday":return chinese?"生日快乐":"Happy Birthday";
            case "anniversary":return chinese?"纪念日快乐":"Happy Anniversary";
            default:return chinese?"美好如期而至":"Best Wishes";
        }
    }
    SaverGreeting artwork(SaverLibraryCatalog.Item item){
        return new SaverGreeting(item.theme,title,sample?item.message:message,item.id,sample);
    }
    SaverGreeting builtin(String next){
        return new SaverGreeting(next,title,sample?"":message,"",sample);
    }
    SaverGreeting text(String heading,String wish){
        return new SaverGreeting(theme,heading,wish,artwork,sample&&message.equals(wish));
    }
    SaverGreeting edit(String field,String value){
        switch(field){
            case "saverGreetingTheme":return builtin(value);
            case "saverGreetingTitle":return text(value,message);
            case "saverGreetingMessage":return text(title,value);
            default:throw new IllegalArgumentException();
        }
    }
    JSONObject json()throws JSONException{
        JSONObject value=new JSONObject().put("theme",theme).put("title",title).put("message",message);
        if(!artwork.isEmpty())value.put("artwork",artwork);
        if(sample!=message.isEmpty())value.put("sample",sample);
        return value;
    }
    static SaverGreeting read(JSONObject settings)throws JSONException{
        if(!settings.has("greeting"))return DEFAULT;
        JSONObject value=settings.getJSONObject("greeting");
        if(!(value.opt("title") instanceof String)||!(value.opt("message") instanceof String))
            throw new JSONException("Invalid greeting");
        String message=value.getString("message");
        return new SaverGreeting(value.getString("theme"),value.getString("title"),message,
            value.optString("artwork",""),value.optBoolean("sample",message.isEmpty()));
    }
}
