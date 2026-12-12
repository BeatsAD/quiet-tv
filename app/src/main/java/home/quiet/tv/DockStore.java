package home.quiet.tv;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.io.*;
import java.util.*;

/** An explicit empty array is a user choice and must never re-import bundled defaults. */
final class DockStore {
    static final int CAPACITY = 12;
    static final int INITIAL_DEFAULT_LIMIT = 5;
    static final class Candidate {
        final String id;
        final boolean leanback, system;
        Candidate(String id, boolean leanback, boolean system) {
            this.id = id;
            this.leanback = leanback;
            this.system = system;
        }
    }
    private static final Set<String> EXCLUDED_INITIAL_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.settings", "com.android.tv.settings", "com.sony.dtv.settings",
            "com.xiaomi.mitv.settings", "com.android.packageinstaller", "com.google.android.packageinstaller"
    ));

    int capacity(){return new DesktopSettingsStore(context).appearance("dock-limit");}
    private final Context context;
    private final SharedPreferences preferences;
    DockStore(Context context){
        this.context=context;
        preferences=context.getSharedPreferences("dock",0);
    }
    private synchronized void ensureInitialized(){
        if(preferences.contains("packages"))return;
        try(InputStream input=context.getAssets().open("launcher.json");ByteArrayOutputStream output=new ByteArrayOutputStream()){
            byte[] bytes=new byte[4096];int n;while((n=input.read(bytes))!=-1)output.write(bytes,0,n);
            JSONArray defaults=new JSONObject(output.toString("UTF-8")).getJSONArray("dock");
            ArrayList<String> preferred=new ArrayList<>();for(int i=0;i<defaults.length();i++)preferred.add(defaults.getString(i));
            List<Candidate> candidates=new HomeAppCatalog(context).initialDockCandidates(preferred);
            save(selectInitialPackages(preferred,candidates,INITIAL_DEFAULT_LIMIT));
        }catch(IOException|JSONException e){throw new IllegalStateException("Invalid bundled Dock",e);}
    }

    /** Picks matching bundled favorites first, then fills remaining slots with installed TV/user apps. */
    static ArrayList<String> selectInitialPackages(List<String> preferred, List<Candidate> installed, int limit) {
        int cap = Math.max(0, Math.min(CAPACITY, limit));
        ArrayList<String> result = new ArrayList<>();
        if (cap == 0) return result;
        if (installed == null || installed.isEmpty()) {
            if (preferred != null) {
                for (String id : preferred) {
                    if (id != null && !id.isEmpty() && !result.contains(id)) {
                        result.add(id);
                        if (result.size() >= cap) break;
                    }
                }
            }
            return result;
        }
        HashSet<String> available = new HashSet<>();
        for (Candidate candidate : installed) {
            if (candidate != null && candidate.id != null && !candidate.id.isEmpty()) available.add(candidate.id);
        }
        if (preferred != null) {
            for (String id : preferred) {
                if (available.contains(id) && !result.contains(id)) {
                    result.add(id);
                    if (result.size() >= cap) return result;
                }
            }
        }
        for (int pass = 0; pass < 4 && result.size() < cap; pass++) {
            boolean wantSystem = pass >= 2;
            boolean wantLeanback = pass % 2 == 0;
            for (Candidate candidate : installed) {
                if (candidate == null || candidate.id == null || candidate.id.isEmpty()) continue;
                if (result.contains(candidate.id) || EXCLUDED_INITIAL_PACKAGES.contains(candidate.id) || candidate.id.startsWith("quiet:")) continue;
                if (candidate.system == wantSystem && candidate.leanback == wantLeanback) {
                    result.add(candidate.id);
                    if (result.size() >= cap) break;
                }
            }
        }
        return result;
    }
    ArrayList<String> load(){
        return load(true);
    }
    ArrayList<String> loadFast(){
        return load(false);
    }
    private ArrayList<String> load(boolean initializeIfMissing){
        if(initializeIfMissing)ensureInitialized();
        else if(!preferences.contains("packages"))return new ArrayList<>();
        try{JSONArray saved=new JSONArray(preferences.getString("packages","[]"));ArrayList<String> result=new ArrayList<>();
            for(int i=0;i<saved.length();i++)result.add(saved.getString(i));
            ArrayList<String> unified=HomeAppCatalog.unifiedSettingsEntries(result);if(!unified.equals(result))preferences.edit().putString("packages",new JSONArray(unified).toString()).apply();return unified;
        }catch(JSONException e){throw new IllegalStateException("Invalid saved Dock",e);}
    }
    // Keep raw preferences until an explicit edit; missing or hidden entries consume no slot.
    ArrayList<String> loadAvailable(){
        ArrayList<String> pinned=load();
        return HomeAppCatalog.pinnedIds(new HomeAppCatalog(context).desktop(pinned),pinned);
    }
    void save(List<String> packages){synchronized(DesktopSettingsStore.MUTATIONS){
        if(packages.size()>CAPACITY || new HashSet<>(packages).size()!=packages.size())throw new IllegalArgumentException("Dock 最多 "+CAPACITY+" 个且不能重复");
        preferences.edit().putString("packages",new JSONArray(packages).toString()).apply();DiagnosticLog.info("dock.saved","count="+packages.size());
    }}
    boolean saveOrder(List<String> packages){synchronized(DesktopSettingsStore.MUTATIONS){
        if(packages.size()>CAPACITY || new HashSet<>(packages).size()!=packages.size())throw new IllegalArgumentException("Dock 最多 "+CAPACITY+" 个且不能重复");
        String previous=preferences.getString("packages","[]");
        if(preferences.edit().putString("packages",new JSONArray(packages).toString()).commit()){DiagnosticLog.info("dock.order.saved","count="+packages.size());return true;}
        DiagnosticLog.info("dock.order.failed","preferences write failed");
        preferences.edit().putString("packages",previous).apply();return false;
    }}
    void remove(String pkg){
        synchronized(DesktopSettingsStore.MUTATIONS){
            ArrayList<String> packages=load();
            if(packages.remove(pkg))save(packages);
        }
    }
}
