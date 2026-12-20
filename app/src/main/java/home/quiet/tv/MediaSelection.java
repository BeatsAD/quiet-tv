package home.quiet.tv;

import java.util.*;
import org.json.*;

/** Ordered references to shared files. A disabled choice is remembered for the next edit. */
final class MediaSelection {
    static final MediaSelection EMPTY=new MediaSelection(Collections.emptyList(),false);
    final List<String> ids;
    final boolean enabled;

    private MediaSelection(Collection<String> ids,boolean enabled){
        this.ids=Collections.unmodifiableList(new ArrayList<>(ids));
        this.enabled=enabled&&ids.size()>1;
    }
    MediaSelection off(){return enabled?new MediaSelection(ids,false):this;}
    static MediaSelection choose(List<String> ids,WallpaperCatalog catalog,boolean saver){
        MediaSelection result=new MediaSelection(ids,true);
        if(ids.isEmpty()||result.available(catalog,saver)!=result)
            throw new IllegalArgumentException("素材已变化，请重新选择 / Select the media again");
        return result;
    }
    MediaSelection available(WallpaperCatalog catalog,boolean saver){
        if(ids.isEmpty())return this;
        Set<String> valid=new HashSet<>();
        if(!catalog.builtinHidden(WallpaperCatalog.BUILTIN,saver))valid.add(WallpaperCatalog.BUILTIN);
        for(WallpaperCatalog.Entry e:catalog.custom)valid.add(e.id);
        List<String> kept=new ArrayList<>();
        for(String id:ids)if(valid.remove(id))kept.add(id);
        return kept.size()==ids.size()?this:new MediaSelection(kept,enabled);
    }
    String next(String current,Set<String> failed){
        int i=ids.indexOf(current);
        for(int offset=1;offset<=ids.size();offset++){
            String id=ids.get((i+offset)%ids.size());
            if(!failed.contains(id))return id;
        }
        return null;
    }
    boolean has(WallpaperCatalog catalog,boolean video){
        if(!video&&ids.contains(WallpaperCatalog.BUILTIN))return true;
        Set<String> selected=new HashSet<>(ids);
        for(WallpaperCatalog.Entry item:catalog.custom)
            if(item.video()==video&&selected.contains(item.id))return true;
        return false;
    }
    // A lone built-in image is hidden, never deleted. Its normal visibility fallback still applies.
    boolean needsFallback(String id){
        return enabled||ids.size()==1&&ids.get(0).equals(id)&&!WallpaperCatalog.BUILTIN.equals(id);
    }
    void write(JSONObject json)throws JSONException{
        if(!ids.isEmpty())json.put("rotationIds",new JSONArray(ids)).put("useRotationIds",enabled);
    }
    static MediaSelection read(JSONObject json)throws JSONException{
        if(!json.has("rotationIds"))return EMPTY;
        JSONArray array=json.getJSONArray("rotationIds");
        List<String> ids=new ArrayList<>();
        for(int i=0;i<array.length();i++)ids.add(array.getString(i));
        return new MediaSelection(ids,json.optBoolean("useRotationIds"));
    }
}
