package home.quiet.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import org.json.*;
import java.io.IOException;
import java.util.*;

/** Folder membership and the dock are committed together. Package order in the grid is retained. */
final class AppFolderStore {
    static final String KEY="app-folders", PREFIX="quiet:folder:";
    private static final java.util.regex.Pattern ID=java.util.regex.Pattern.compile(PREFIX+"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private final Context context;
    private final SharedPreferences prefs;

    static final class Folder {
        final String id;
        String name;
        final ArrayList<String> apps;
        Folder(String id,String name,ArrayList<String> apps){this.id=id;this.name=name;this.apps=apps;}
    }

    static final class State {
        boolean enabled;
        final LinkedHashMap<String,Folder> folders=new LinkedHashMap<>();
        final ArrayList<String> parked=new ArrayList<>();
        final HashMap<String,Folder> membership=new HashMap<>();

        Folder member(String pkg){return membership.get(pkg);}
        State copy(){
            State cloned=new State();
            cloned.enabled=enabled;
            cloned.parked.addAll(parked);
            for(Folder folder:folders.values()){
                Folder copied=new Folder(folder.id,folder.name,new ArrayList<>(folder.apps));
                cloned.folders.put(copied.id,copied);
                for(String pkg:copied.apps)cloned.membership.put(pkg,copied);
            }
            return cloned;
        }
        List<String> catalogPins(List<String> pins){
            ArrayList<String> included=new ArrayList<>(pins);
            included.addAll(membership.keySet());
            return included;
        }
        ArrayList<HomeAppCatalog.Entry> project(List<HomeAppCatalog.Entry> raw){
            ArrayList<HomeAppCatalog.Entry> result=new ArrayList<>();
            for(HomeAppCatalog.Entry entry:raw)if(!enabled||!membership.containsKey(entry.id))result.add(entry);
            if(enabled)for(Folder folder:folders.values())result.add(new HomeAppCatalog.Entry(folder.id,folder.name,null));
            return result;
        }
        JSONObject json()throws JSONException{
            JSONArray list=new JSONArray();
            for(Folder folder:folders.values())list.put(new JSONObject().put("id",folder.id).put("name",folder.name).put("apps",new JSONArray(folder.apps)));
            return new JSONObject().put("enabled",enabled).put("folders",list).put("parked",new JSONArray(parked));
        }
    }

    AppFolderStore(Context context){this.context=context;prefs=context.getSharedPreferences("dock",0);}
    static boolean isFolder(String id){return id!=null&&id.startsWith(PREFIX);}
    static boolean validId(String id){return id!=null&&ID.matcher(id).matches();}
    private static String cachedSignature;
    private static State cachedState;
    String signature(){return prefs.getString(KEY,"");}
    State read(){
        String saved=signature();
        if(saved.isEmpty())return new State();
        synchronized(AppFolderStore.class){
            if(saved.equals(cachedSignature)&&cachedState!=null)return cachedState.copy();
        }
        try{
            State parsed=parse(saved);
            synchronized(AppFolderStore.class){cachedSignature=saved;cachedState=parsed;}
            return parsed.copy();
        }catch(JSONException invalid){throw new IllegalStateException("Invalid app folders",invalid);}
    }

    static State parse(String data)throws JSONException{
        State state=new State();
        JSONObject json=new JSONObject(data);
        if(!(json.get("enabled") instanceof Boolean))throw new JSONException("Invalid folder switch");
        state.enabled=json.getBoolean("enabled");
        JSONArray list=json.getJSONArray("folders");
        Set<String> names=new HashSet<>();
        for(int i=0;i<list.length();i++){
            JSONObject item=list.getJSONObject(i);
            if(!(item.get("id") instanceof String)||!(item.get("name") instanceof String))throw new JSONException("Invalid folder type");
            String id=item.getString("id"),name=item.getString("name");
            if(!validId(id)||!validName(name)||!names.add(name.toLowerCase(Locale.ROOT))||state.folders.containsKey(id))throw new JSONException("Invalid folder");
            Folder folder=new Folder(id,name,new ArrayList<>());
            JSONArray apps=item.getJSONArray("apps");
            for(int j=0;j<apps.length();j++){
                if(!(apps.get(j) instanceof String))throw new JSONException("Invalid app type");
                String pkg=apps.getString(j);
                if(!AppCoverStore.packageName(pkg)||state.membership.put(pkg,folder)!=null)throw new JSONException("Invalid folder app");
                folder.apps.add(pkg);
            }
            state.folders.put(id,folder);
        }
        JSONArray parked=json.getJSONArray("parked");
        Set<String> seen=new HashSet<>();
        if(parked.length()>DockStore.CAPACITY)throw new JSONException("Invalid folder positions");
        for(int i=0;i<parked.length();i++){
            String id=parked.getString(i);
            if(!seen.add(id)||isFolder(id)&&!state.folders.containsKey(id)
                ||!isFolder(id)&&!AppCoverStore.packageName(id)&&!HomeAppCatalog.WATCH_TV.equals(id)
                &&!HomeAppCatalog.WALLPAPER.equals(id)&&!HomeAppCatalog.DESKTOP_SETTINGS.equals(id))throw new JSONException("Invalid folder position");
            state.parked.add(id);
        }
        return state;
    }

    static boolean validName(String name){return !name.isEmpty()&&name.equals(name.trim())&&name.codePointCount(0,name.length())<=20;}
    boolean canGroup(State state,String pkg){
        return state.enabled&&AppCoverStore.packageName(pkg)&&!pkg.equals(context.getPackageName())
            &&!new HomeVisibilityStore(context).hidden(pkg)&&!new ChildModeStore(context).hidden(pkg)&&new HomeAppCatalog(context).find(pkg)!=null;
    }
    ArrayList<HomeAppCatalog.Entry> choices(State state){
        return new HomeAppCatalog(context).load(state.catalogPins(new DockStore(context).load()));
    }

    static final class Rejected extends IOException {
        Rejected(String message){super(message);}
    }

    String change(String action,String id,String value)throws IOException{
        synchronized(DesktopSettingsStore.MUTATIONS){
            DockStore dock=new DockStore(context);
            ArrayList<String> pins=dock.load();
            State state=read();
            Folder folder=state.folders.get(id);
            String focus=id;
            if("enable".equals(action)){
                boolean enabled=Boolean.parseBoolean(value);
                if(state.enabled==enabled)return "";
                if(enabled){
                    pins.removeAll(state.membership.keySet());
                    state.enabled=true;
                    List<String> available=HomeAppCatalog.pinnedIds(state.project(choices(state)),pins);
                    for(int i=0;i<state.parked.size();i++){
                        String parked=state.parked.get(i);
                        if(!isFolder(parked)||available.size()>=dock.capacity())continue;
                        if(pins.size()==DockStore.CAPACITY){
                            for(int j=pins.size()-1;j>=0;j--)if(!available.contains(pins.get(j))){pins.remove(j);break;}
                        }
                        if(pins.size()<DockStore.CAPACITY){
                            pins.add(Math.min(i,pins.size()),parked);
                            available.add(parked);
                        }
                    }
                    state.parked.clear();
                }else{
                    state.parked.clear();
                    for(String pin:pins)if(state.parked.size()<DockStore.CAPACITY&&!state.parked.contains(pin))state.parked.add(pin);
                    pins.removeAll(state.folders.keySet());
                }
                state.enabled=enabled;
            }else if("uninstall".equals(action)){
                Folder previous=state.member(value);
                if(previous==null)return "";
                previous.apps.remove(value);
                state.parked.remove(value);
            }else{
                if(!state.enabled)throw new Rejected("请先在工具中开启应用文件夹");
                if("create".equals(action)||"createMove".equals(action)){
                    folder=new Folder(PREFIX+UUID.randomUUID(),name(state,null,value),new ArrayList<>());
                    state.folders.put(folder.id,folder);
                    if("createMove".equals(action))move(state,folder,id,pins);
                    focus=folder.id;
                }else{
                    if(folder==null)throw new Rejected("文件夹已删除，请重新选择");
                    switch(action){
                        case "rename": folder.name=name(state,folder,value);break;
                        case "delete": state.folders.remove(id);pins.remove(id);focus="";break;
                        case "move": move(state,folder,value,pins);break;
                        case "remove":
                            if(!folder.apps.remove(value))throw new Rejected("应用已移出，请刷新后重试");
                            break;
                        case "earlier": case "later":
                            int index=folder.apps.indexOf(value), next=index+("earlier".equals(action)?-1:1);
                            if(index<0||next<0||next>=folder.apps.size())throw new Rejected("应用顺序已变化，请刷新后重试");
                            Collections.swap(folder.apps,index,next);break;
                        case "pin":
                            if(!pins.contains(id)){
                                List<String> visible=HomeAppCatalog.pinnedIds(state.project(choices(state)),pins);
                                if(visible.size()>=dock.capacity())throw new Rejected("首页已满，请先腾出一个位置");
                                if(pins.size()==DockStore.CAPACITY){
                                    for(int i=pins.size()-1;i>=0;i--)if(!visible.contains(pins.get(i))){pins.remove(i);break;}
                                }
                                pins.add(id);
                            }
                            break;
                        case "unpin": pins.remove(id);break;
                        default: throw new Rejected("无效的文件夹操作");
                    }
                }
            }
            save(state,pins);
            return focus;
        }
    }

    private static String name(State state,Folder current,String value)throws Rejected{
        String name=value.trim();
        if(!validName(name))throw new Rejected("请输入 1 到 20 个字符的文件夹名称");
        for(Folder other:state.folders.values())if(other!=current&&other.name.equalsIgnoreCase(name))throw new Rejected("这个名称已被使用");
        return name;
    }
    private void move(State state,Folder destination,String pkg,List<String> pins)throws Rejected{
        if(!canGroup(state,pkg))throw new Rejected("应用暂不可移动，请重新选择");
        Folder source=state.member(pkg);
        if(source==destination)return;
        if(source!=null)source.apps.remove(pkg);
        destination.apps.add(pkg);
        state.membership.put(pkg,destination);
        pins.remove(pkg);
    }
    private void save(State state,List<String> pins)throws IOException{
        String previous=prefs.getString(KEY,null),previousPins=prefs.getString("packages","[]");
        try{
            if(!prefs.edit().putString(KEY,state.json().toString()).putString("packages",new JSONArray(pins).toString()).commit()){
                prefs.edit().putString(KEY,previous).putString("packages",previousPins).apply();
                throw new IOException("保存文件夹失败，请重试");
            }
        }catch(JSONException failure){throw new IOException("文件夹配置无效",failure);}
    }

    void removeUninstalled(String pkg)throws IOException{
        if(read().member(pkg)==null)return;
        try{context.getPackageManager().getPackageInfo(pkg,0);return;}
        catch(PackageManager.NameNotFoundException ignored){}
        change("uninstall","",pkg);
    }
}
